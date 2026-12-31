//! The screen shared with the Wine processes. Every top-level window owns a slot: position, size,
//! stacking order and a pixel buffer inside the arena. Wine (wineandroid.drv) writes BGRA pixels,
//! the compositor draws the windows. The layout is that of youri_fb.h in youri-winedroid and
//! must stay identical to it.
use core::ffi::c_void;
use core::sync::atomic::{AtomicU32, Ordering};

pub const MAGIC: u32 = 0x3242_4659; // "YFB2"
pub const MAX_WINDOWS: usize = 128;
pub const ARENA_OFFSET: usize = 65536; // pixel buffers start here
pub const ARENA_BYTES: usize = 256 << 20; // address space only: pages exist once a window writes them

pub const WIN_FREE: u32 = 0;
pub const WIN_VISIBLE: u32 = 2;

#[repr(C)]
#[derive(Clone, Copy)]
pub struct Window {
    pub state: u32, // WIN_*, guarded by the header lock
    pub seq: u32,   // odd while a writer is copying pixels, even otherwise
    pub gen: u32,   // changes when the slot gets a new buffer
    pub w: u32,     // buffer size in pixels, stride = w * 4, BGRA, top-down
    pub h: u32,
    pub x: i32, // screen position
    pub y: i32,
    pub vw: u32, // visible size: the buffer is padded to multiples of 128
    pub vh: u32,
    pub off: u32, // buffer offset inside the arena, in bytes
    pub dy0: i32, // changed rows (empty when dy1 <= dy0), guarded by the lock
    pub dy1: i32,
    pub z: i64, // stacking order, higher is in front
    pub hwnd: u64,
}

impl Window {
    pub const NONE: Window = Window {
        state: 0, seq: 0, gen: 0, w: 0, h: 0, x: 0, y: 0, vw: 0, vh: 0, off: 0, dy0: 0, dy1: 0, z: 0, hwnd: 0,
    };

    /// The part of the buffer that is the window, without the padding.
    pub fn visible_size(&self) -> (u32, u32) {
        (self.vw.min(self.w), self.vh.min(self.h))
    }

    /// The slot has a buffer and all of it lies inside the arena.
    pub fn has_buffer(&self) -> bool {
        self.state != WIN_FREE
            && self.w != 0
            && self.h != 0
            && u64::from(self.off).saturating_add((u64::from(self.w) * u64::from(self.h)).saturating_mul(4))
                <= ARENA_BYTES as u64
    }
}

#[repr(C)]
pub struct Header {
    pub magic: u32,
    pub width: u32, // the Wine screen
    pub height: u32,
    pub lock: u32, // spinlock for everything marked "guarded"
    pub arena_size: u32,
    pub changes: u32, // grows with every change the compositor must draw
    pub zcounter: i64,
    pub win: [Window; MAX_WINDOWS],
    pub kbd: u32,    // 1 while a text caret exists
    pub cursor: u32, // shape of the mouse pointer
}

const _: () = assert!(core::mem::size_of::<Window>() == 64);
const _: () = assert!(core::mem::offset_of!(Window, z) == 48);
const _: () = assert!(core::mem::offset_of!(Header, win) == 32);
const _: () = assert!(core::mem::offset_of!(Header, kbd) == 8224);
const _: () = assert!(core::mem::size_of::<Header>() == 8232);

extern "C" {
    fn usleep(us: u32) -> i32;
}

/// The mapping and its pixel arena. All access goes through raw pointers: other processes write it.
#[derive(Clone, Copy)]
pub struct Shared {
    pub header: *mut Header,
    pub arena: *mut u8,
}

unsafe fn atomic<'a>(p: *mut u32) -> &'a AtomicU32 {
    &*(p as *const c_void as *const AtomicU32)
}

impl Shared {
    pub const NONE: Shared = Shared { header: core::ptr::null_mut(), arena: core::ptr::null_mut() };

    pub fn is_none(&self) -> bool {
        self.header.is_null()
    }

    unsafe fn lock(&self) {
        while atomic(core::ptr::addr_of_mut!((*self.header).lock)).swap(1, Ordering::Acquire) != 0 {
            usleep(50);
        }
    }

    unsafe fn unlock(&self) {
        atomic(core::ptr::addr_of_mut!((*self.header).lock)).store(0, Ordering::Release);
    }

    unsafe fn window(&self, i: usize) -> *mut Window {
        core::ptr::addr_of_mut!((*self.header).win).cast::<Window>().add(i)
    }

    /// Wine's screen size, never zero.
    pub unsafe fn screen(&self) -> (f32, f32) {
        let w = core::ptr::read_volatile(core::ptr::addr_of!((*self.header).width));
        let h = core::ptr::read_volatile(core::ptr::addr_of!((*self.header).height));
        (w.max(1) as f32, h.max(1) as f32)
    }

    pub unsafe fn changes(&self) -> u32 {
        atomic(core::ptr::addr_of_mut!((*self.header).changes)).load(Ordering::Acquire)
    }

    pub unsafe fn changed(&self) {
        atomic(core::ptr::addr_of_mut!((*self.header).changes)).fetch_add(1, Ordering::Release);
    }

    pub unsafe fn cursor(&self) -> u32 {
        atomic(core::ptr::addr_of_mut!((*self.header).cursor)).load(Ordering::Acquire)
    }

    pub unsafe fn kbd(&self) -> u32 {
        atomic(core::ptr::addr_of_mut!((*self.header).kbd)).load(Ordering::Acquire)
    }

    pub unsafe fn seq(&self, i: usize) -> u32 {
        atomic(core::ptr::addr_of_mut!((*self.window(i)).seq)).load(Ordering::Acquire)
    }

    /// A copy of every slot; the changed rows are taken over by the caller.
    pub unsafe fn take(&self, snap: &mut [Window; MAX_WINDOWS]) {
        self.lock();
        for (i, s) in snap.iter_mut().enumerate() {
            let w = self.window(i);
            *s = core::ptr::read_volatile(w);
            (*w).dy0 = 0;
            (*w).dy1 = 0;
        }
        self.unlock();
    }

    /// A window changed while we looked: ask for its rows again.
    pub unsafe fn redirty(&self, i: usize, y0: i32, y1: i32) {
        let w = self.window(i);
        self.lock();
        if (*w).dy1 <= (*w).dy0 {
            (*w).dy0 = y0;
            (*w).dy1 = y1;
        } else {
            (*w).dy0 = (*w).dy0.min(y0);
            (*w).dy1 = (*w).dy1.max(y1);
        }
        self.unlock();
    }

    /// The pixels of a window that has a buffer (see [`Window::has_buffer`]).
    pub unsafe fn pixels(&self, w: &Window) -> *const u8 {
        self.arena.add(w.off as usize)
    }
}
