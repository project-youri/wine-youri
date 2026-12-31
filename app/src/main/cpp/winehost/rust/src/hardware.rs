//! AHardwareBuffer and ARect of libandroid.
use crate::sys::*;

pub type Buffer = *mut c_void; // AHardwareBuffer

pub const FORMAT_R8G8B8A8_UNORM: u32 = 1;
pub const USAGE_CPU_WRITE_OFTEN: u64 = 3 << 4;
pub const USAGE_GPU_SAMPLED_IMAGE: u64 = 1 << 8;
pub const USAGE_COMPOSER_OVERLAY: u64 = 1 << 11;

#[repr(C)]
#[derive(Clone, Copy)]
pub struct Description {
    pub width: u32,
    pub height: u32,
    pub layers: u32,
    pub format: u32,
    pub usage: u64,
    pub stride: u32,
    pub rfu0: u32,
    pub rfu1: u64,
}

impl Description {
    pub const NONE: Description =
        Description { width: 0, height: 0, layers: 0, format: 0, usage: 0, stride: 0, rfu0: 0, rfu1: 0 };
}

#[repr(C)]
#[derive(Clone, Copy)]
pub struct Rect {
    pub left: i32,
    pub top: i32,
    pub right: i32,
    pub bottom: i32,
}

impl Rect {
    /// Corners in Wine's screen pixels, scaled to the Surface and rounded.
    pub fn on_surface((x0, y0, x1, y1): (f32, f32, f32, f32), sx: f32, sy: f32) -> Rect {
        Rect {
            left: (x0 * sx + 0.5) as i32,
            top: (y0 * sy + 0.5) as i32,
            right: (x1 * sx + 0.5) as i32,
            bottom: (y1 * sy + 0.5) as i32,
        }
    }
}

extern "C" {
    pub fn AHardwareBuffer_allocate(d: *const Description, out: *mut Buffer) -> c_int;
    pub fn AHardwareBuffer_release(b: Buffer);
    pub fn AHardwareBuffer_describe(b: Buffer, out: *mut Description);
    pub fn AHardwareBuffer_lock(b: Buffer, usage: u64, fence: i32, rect: *const Rect, out: *mut *mut c_void) -> c_int;
    pub fn AHardwareBuffer_unlock(b: Buffer, fence: *mut i32) -> c_int;
    pub fn AHardwareBuffer_recvHandleFromUnixSocket(fd: c_int, out: *mut Buffer) -> c_int;
}
