//! Reports what a Vulkan library offers, to find out why DXVK does not start: the instance
//! extensions, and which of the features Direct3D 10 needs the first GPU has. Written to stderr
//! (Wine's log), line by line.
use crate::elf;
use crate::sys::*;
use crate::text::Buf;

const O_RDONLY: c_int = 0;

extern "C" {
    fn fwrite(p: *const c_void, size: usize, n: usize, f: *mut File) -> usize;
    fn fflush(f: *mut File) -> c_int;
}

/// One line of the report.
unsafe fn say(parts: &[&[u8]]) {
    let line = Buf::<1024>::of(parts);
    fwrite(line.bytes().as_ptr().cast(), 1, line.bytes().len(), stderr);
    fwrite(b"\n".as_ptr().cast(), 1, 1, stderr);
}

fn number(v: u32) -> Buf<16> {
    let mut b = Buf::new();
    b.push_num(v.into());
    b
}

/// `text` filled with spaces up to `width`, as C's "%-28s".
fn column(text: &[u8], width: usize) -> Buf<64> {
    let mut b = Buf::<64>::of(&[text]);
    while b.bytes().len() < width {
        b.push(b" ");
    }
    b
}

fn has(name: &[u8], part: &[u8]) -> bool {
    name.windows(part.len()).any(|w| w == part)
}

/// The Vulkan symbols a library file exports. The file is mapped, not read into memory: drivers
/// are tens of megabytes and only their tables are looked at.
unsafe fn exports(path: *const c_char) {
    let fd = open(path, O_RDONLY);
    if fd < 0 {
        say(&[b"vkprobe: cannot read ", bytes(path)]);
        return;
    }
    let size = lseek(fd, 0, SEEK_END);
    let map = if size > 0 {
        mmap(core::ptr::null_mut(), size as usize, PROT_READ, MAP_PRIVATE, fd, 0)
    } else {
        MAP_FAILED
    };
    close(fd);
    if map == MAP_FAILED {
        return;
    }
    let (mut shown, mut total) = (0u32, 0u32);
    let file = core::slice::from_raw_parts(map as *const u8, size as usize);
    let elf = elf::exports(file, |name| {
        if !name.starts_with(b"vk") {
            return;
        }
        total += 1;
        if shown < 12 || has(name, b"InstanceProcAddr") || has(name, b"icd") || has(name, b"Negotiate") {
            say(&[b"vkprobe:   exports ", name]);
            shown += 1;
        }
    });
    if elf {
        say(&[b"vkprobe: ", number(total).bytes(), b" exported vk* symbols"]);
    }
    munmap(map, size as usize);
}

#[repr(C)]
struct Extension {
    name: [u8; 256],
    version: u32,
}

impl Extension {
    fn name(&self) -> &[u8] {
        let n = self.name.iter().position(|&c| c == 0).unwrap_or(self.name.len());
        &self.name[..n]
    }
}

#[repr(C)]
struct ApplicationInfo {
    kind: i32,
    next: *const c_void,
    app_name: *const c_char,
    app_version: u32,
    engine_name: *const c_char,
    engine_version: u32,
    api_version: u32,
}

#[repr(C)]
struct InstanceInfo {
    kind: i32,
    next: *const c_void,
    flags: u32,
    app: *const ApplicationInfo,
    layer_count: u32,
    layers: *const *const c_char,
    extension_count: u32,
    extensions: *const *const c_char,
}

/// VkPhysicalDeviceProperties (824 bytes): apiVersion at 0, driverVersion at 4, deviceName at 20.
#[repr(C, align(8))]
struct Properties([u8; 1024]);

/// VkPhysicalDeviceFeatures: 55 VkBool32 in the order of the specification.
type Features = [u32; 55];

/// The ones asked for, with their place in `Features`.
const WANTED_FEATURES: [(&[u8], usize); 21] = [
    (b"geometryShader", 4),
    (b"textureCompressionBC", 22),
    (b"multiViewport", 18),
    (b"shaderClipDistance", 37),
    (b"shaderCullDistance", 38),
    (b"depthClamp", 11),
    (b"depthBiasClamp", 12),
    (b"fillModeNonSolid", 13),
    (b"sampleRateShading", 6),
    (b"independentBlend", 3),
    (b"fullDrawIndexUint32", 1),
    (b"shaderImageGatherExtended", 28),
    (b"occlusionQueryPrecise", 23),
    (b"dualSrcBlend", 7),
    (b"imageCubeArray", 2),
    (b"drawIndirectFirstInstance", 10),
    (b"fragmentStoresAndAtomics", 26),
    (b"multiDrawIndirect", 9),
    (b"tessellationShader", 5),
    (b"shaderStorageImageWriteWithoutFormat", 32),
    (b"robustBufferAccess", 0),
];

const WANTED_EXTENSIONS: [&[u8]; 8] = [
    b"VK_EXT_transform_feedback",
    b"VK_EXT_depth_clip_enable",
    b"VK_KHR_swapchain",
    b"VK_EXT_robustness2",
    b"VK_EXT_custom_border_color",
    b"VK_KHR_timeline_semaphore",
    b"VK_EXT_host_query_reset",
    b"VK_KHR_shader_draw_parameters",
];

type Handle = *mut c_void;
type EnumerateVersion = unsafe extern "C" fn(*mut u32) -> i32;
type GetProc = unsafe extern "C" fn(Handle, *const c_char) -> *mut c_void;
type EnumerateInstance = unsafe extern "C" fn(*const c_char, *mut u32, *mut Extension) -> i32;
type CreateInstance = unsafe extern "C" fn(*const InstanceInfo, *const c_void, *mut Handle) -> i32;
type DestroyInstance = unsafe extern "C" fn(Handle, *const c_void);
type EnumerateDevices = unsafe extern "C" fn(Handle, *mut u32, *mut Handle) -> i32;
type GetProperties = unsafe extern "C" fn(Handle, *mut Properties);
type GetFeatures = unsafe extern "C" fn(Handle, *mut Features);
type EnumerateDevice = unsafe extern "C" fn(Handle, *const c_char, *mut u32, *mut Extension) -> i32;

/// The function behind `name`, None when the library has none.
unsafe fn entry<F: Copy>(gipa: GetProc, instance: Handle, name: &CStr) -> Option<F> {
    let p = gipa(instance, name.as_ptr());
    (!p.is_null()).then(|| core::mem::transmute_copy(&p))
}

/// A zeroed list of `n` extensions filled by `fill`; calls `each` for every entry.
unsafe fn list(n: u32, fill: impl FnOnce(*mut u32, *mut Extension), each: impl FnOnce(&[Extension])) {
    let mut n = n;
    let p = calloc(n.max(1) as usize, core::mem::size_of::<Extension>()) as *mut Extension;
    if p.is_null() {
        return;
    }
    let held = n;
    fill(&mut n, p);
    each(core::slice::from_raw_parts(p, n.min(held) as usize));
    free(p.cast());
}

unsafe fn gpu(gipa: GetProc, instance: Handle) {
    let epd: Option<EnumerateDevices> = entry(gipa, instance, c"vkEnumeratePhysicalDevices");
    let gpp: Option<GetProperties> = entry(gipa, instance, c"vkGetPhysicalDeviceProperties");
    let gpf: Option<GetFeatures> = entry(gipa, instance, c"vkGetPhysicalDeviceFeatures");
    let edep: Option<EnumerateDevice> = entry(gipa, instance, c"vkEnumerateDeviceExtensionProperties");
    let mut count = 0u32;
    let (Some(epd), Some(gpp), Some(gpf)) = (epd, gpp, gpf) else {
        say(&[b"vkprobe: no physical device"]);
        return;
    };
    if epd(instance, &mut count, core::ptr::null_mut()) != 0 || count == 0 {
        say(&[b"vkprobe: no physical device"]);
        return;
    }
    let mut devices: [Handle; 8] = [core::ptr::null_mut(); 8];
    count = count.min(8);
    epd(instance, &mut count, devices.as_mut_ptr());
    let device = devices[0];

    let mut pr = Properties([0; 1024]);
    gpp(device, &mut pr);
    let word = |at: usize| u32::from_ne_bytes([pr.0[at], pr.0[at + 1], pr.0[at + 2], pr.0[at + 3]]);
    let (api, driver) = (word(0), word(4));
    let name = &pr.0[20..20 + 256];
    let name = &name[..name.iter().position(|&c| c == 0).unwrap_or(name.len())];
    let mut hex = Buf::<24>::new();
    hex.push_hex(driver.into());
    say(&[
        b"vkprobe: GPU ", name, b", Vulkan ", number((api >> 22) & 0x7f).bytes(), b".",
        number((api >> 12) & 0x3ff).bytes(), b".", number(api & 0xfff).bytes(), b", driver ", hex.bytes(),
    ]);

    let mut features: Features = [0; 55];
    gpf(device, &mut features);
    say(&[b"vkprobe: features Direct3D 10 and 11 ask DXVK for:"]);
    for (name, at) in WANTED_FEATURES {
        let yes: &[u8] = if features[at] != 0 { b"yes" } else { b"NO" };
        say(&[b"vkprobe:   ", column(name, 28).bytes(), b" ", yes]);
    }

    let Some(edep) = edep else { return };
    let mut n = 0u32;
    edep(device, core::ptr::null(), &mut n, core::ptr::null_mut());
    list(
        n,
        |n, p| {
            edep(device, core::ptr::null(), n, p);
        },
        |found| {
            for want in WANTED_EXTENSIONS {
                let yes: &[u8] = if found.iter().any(|e| e.name() == want) { b"yes" } else { b"NO" };
                say(&[b"vkprobe:   device extension ", column(want, 32).bytes(), b" ", yes]);
            }
        },
    );
}

unsafe fn probe(library: *const c_char) {
    say(&[b"vkprobe: ===== ", bytes(library), b" ====="]);
    if bytes(library).contains(&b'/') {
        exports(library);
    }
    let h = dlopen(library, RTLD_NOW | RTLD_LOCAL);
    if h.is_null() {
        say(&[b"vkprobe: dlopen failed: ", bytes(dlerror())]);
        return;
    }
    let mut found = dlsym(h, c"vkGetInstanceProcAddr".as_ptr());
    if found.is_null() {
        found = dlsym(h, c"vk_icdGetInstanceProcAddr".as_ptr());
    }
    if found.is_null() {
        say(&[b"vkprobe: no vkGetInstanceProcAddr or vk_icdGetInstanceProcAddr"]);
        return;
    }
    let gipa: GetProc = core::mem::transmute(found);

    let none: Handle = core::ptr::null_mut();
    // what vkd3d-proton asks before anything else: it does not start below 1.3
    let mut version = 1u32 << 22; // 1.0, for a library without the question
    if let Some(ask) = entry::<EnumerateVersion>(gipa, none, c"vkEnumerateInstanceVersion") {
        ask(&mut version);
    }
    say(&[
        b"vkprobe: instance Vulkan ", number((version >> 22) & 0x7f).bytes(), b".",
        number((version >> 12) & 0x3ff).bytes(),
    ]);
    let eiep: Option<EnumerateInstance> = entry(gipa, none, c"vkEnumerateInstanceExtensionProperties");
    let create: Option<CreateInstance> = entry(gipa, none, c"vkCreateInstance");
    let (Some(eiep), Some(create)) = (eiep, create) else {
        say(&[b"vkprobe: missing global entry points"]);
        return;
    };

    let mut n = 0u32;
    eiep(core::ptr::null(), &mut n, core::ptr::null_mut());
    list(
        n,
        |n, p| {
            eiep(core::ptr::null(), n, p);
        },
        |found| {
            say(&[b"vkprobe: ", number(found.len() as u32).bytes(), b" instance extensions:"]);
            let mut surface: &[u8] = b"MISSING";
            for e in found {
                say(&[b"vkprobe:   ", e.name()]);
                if e.name() == b"VK_KHR_surface" {
                    surface = b"present";
                }
            }
            say(&[b"vkprobe: VK_KHR_surface ", surface]);
        },
    );

    let app = ApplicationInfo {
        kind: 0, // VK_STRUCTURE_TYPE_APPLICATION_INFO
        next: core::ptr::null(),
        app_name: core::ptr::null(),
        app_version: 0,
        engine_name: core::ptr::null(),
        engine_version: 0,
        api_version: (1 << 22) | (1 << 12), // 1.1.0
    };
    let info = InstanceInfo {
        kind: 1, // VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO
        next: core::ptr::null(),
        flags: 0,
        app: &app,
        layer_count: 0,
        layers: core::ptr::null(),
        extension_count: 0,
        extensions: core::ptr::null(),
    };
    let mut instance = none;
    let r = create(&info, core::ptr::null(), &mut instance);
    if r != 0 || instance.is_null() {
        let mut code = Buf::<16>::new();
        code.push_num(r.into());
        say(&[b"vkprobe: vkCreateInstance failed: ", code.bytes()]);
        return;
    }
    gpu(gipa, instance);
    // the report runs inside the app while the game starts: give the instance's memory back
    if let Some(destroy) = entry::<DestroyInstance>(gipa, instance, c"vkDestroyInstance") {
        destroy(instance, core::ptr::null());
    }
}

/// `Native.vkProbe(library)`.
#[no_mangle]
pub unsafe extern "C" fn Java_org_projectyouri_winehost_Native_vkProbe(env: Env, _class: Obj, library: Obj) {
    let name = JStr::new(env, library);
    if !name.bytes().is_empty() {
        probe(name.ptr());
    }
    fflush(stderr);
}
