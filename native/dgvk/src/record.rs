//! Writes down which shaders a game builds, so that they can be built again before a start: after a
//! new driver none of the finished ones fit any more.
//!
//! Valve's Fossilize does the writing. It is a Vulkan layer, and there is no Vulkan loader here that
//! would put it between us and the driver, so we do that ourselves for the few functions it is about.
//! DG_RECORDER names its library, FOSSILIZE_DUMP_PATH where it writes.

use crate::log;
use ash::vk::{self, Handle};
use std::ffi::{c_char, c_void, CStr, CString};
use std::sync::atomic::{AtomicUsize, Ordering::Relaxed};
use std::sync::OnceLock;

struct Recorder {
    gipa: vk::PFN_vkGetInstanceProcAddr,
    gdpa: vk::PFN_vkGetDeviceProcAddr,
}

/// Only for a driver file: the objects of the phone's own come from Android's loader, which has its
/// own use for the word that is changed in them below.
fn recorder() -> Option<&'static Recorder> {
    static RECORDER: OnceLock<Option<Recorder>> = OnceLock::new();
    RECORDER.get_or_init(|| {
        let file = std::env::var("DG_RECORDER").ok().filter(|f| !f.is_empty())?;
        if !crate::driver()?.file { return None; }
        let name = CString::new(file).ok()?;
        // SAFETY: a library of ours that stays open; both functions have these types by the layer interface.
        unsafe {
            let lib = libc::dlopen(name.as_ptr(), libc::RTLD_NOW | libc::RTLD_LOCAL);
            if lib.is_null() { log!("shaders are not written down: {name:?} does not load"); return None; }
            let (i, d) = (libc::dlsym(lib, c"vkGetInstanceProcAddr".as_ptr()), libc::dlsym(lib, c"vkGetDeviceProcAddr".as_ptr()));
            if i.is_null() || d.is_null() { log!("shaders are not written down: {name:?} is not a layer"); return None; }
            Some(Recorder { gipa: std::mem::transmute::<*mut c_void, vk::PFN_vkGetInstanceProcAddr>(i), gdpa: std::mem::transmute::<*mut c_void, vk::PFN_vkGetDeviceProcAddr>(d) })
        }
    }).as_ref()
}

/// What goes through it.
fn wanted(name: &CStr) -> bool {
    matches!(name.to_bytes(), b"vkDestroyDevice" | b"vkCreateDescriptorSetLayout" | b"vkCreatePipelineLayout" | b"vkCreateGraphicsPipelines"
        | b"vkCreateComputePipelines" | b"vkCreateRayTracingPipelinesKHR" | b"vkCreateSampler" | b"vkCreateShaderModule" | b"vkCreateRenderPass"
        | b"vkCreateRenderPass2" | b"vkCreateRenderPass2KHR" | b"vkCreateSamplerYcbcrConversion" | b"vkCreateSamplerYcbcrConversionKHR"
        | b"vkCreatePipelineBinariesKHR")
}

// The layer interface of Vulkan (vk_layer.h).
#[repr(C)]
struct Link { next: *mut Link, gipa: vk::PFN_vkGetInstanceProcAddr, other: *const c_void }
#[repr(C)]
struct Chain { s_type: i32, p_next: *const c_void, function: i32, link: *mut Link, spare: *const c_void }
const FOR_INSTANCE: i32 = 47;
const FOR_DEVICE: i32 = 48;

/// A layer tells instances and devices apart by the first word of the object, where a driver leaves the
/// same number in all of them for a loader to fill in. Its own address is different in each.
unsafe fn mark(object: u64, with: u64) { *(object as *mut u64) = with; }

static MAKE_INSTANCE: AtomicUsize = AtomicUsize::new(0);
static MAKE_DEVICE: AtomicUsize = AtomicUsize::new(0);

/// The driver, as the layer sees it.
unsafe extern "system" fn below(instance: vk::Instance, name: *const c_char) -> vk::PFN_vkVoidFunction {
    let f = (crate::driver()?.gipa)(instance, name)?;
    match CStr::from_ptr(name).to_bytes() {
        b"vkCreateInstance" => { MAKE_INSTANCE.store(f as usize, Relaxed); Some(std::mem::transmute::<vk::PFN_vkCreateInstance, unsafe extern "system" fn()>(make_instance)) }
        b"vkCreateDevice" => { MAKE_DEVICE.store(f as usize, Relaxed); Some(std::mem::transmute::<vk::PFN_vkCreateDevice, unsafe extern "system" fn()>(make_device)) }
        _ => Some(f),
    }
}

unsafe extern "system" fn make_instance(info: *const vk::InstanceCreateInfo, a: *const vk::AllocationCallbacks, out: *mut vk::Instance) -> vk::Result {
    let r = std::mem::transmute::<usize, vk::PFN_vkCreateInstance>(MAKE_INSTANCE.load(Relaxed))(info, a, out);
    if r == vk::Result::SUCCESS { mark((*out).as_raw(), (*out).as_raw()); }
    r
}

unsafe extern "system" fn make_device(gpu: vk::PhysicalDevice, info: *const vk::DeviceCreateInfo, a: *const vk::AllocationCallbacks, out: *mut vk::Device) -> vk::Result {
    let r = std::mem::transmute::<usize, vk::PFN_vkCreateDevice>(MAKE_DEVICE.load(Relaxed))(gpu, info, a, out);
    if r == vk::Result::SUCCESS { mark((*out).as_raw(), (*out).as_raw()); }
    r
}

fn pointer(f: vk::PFN_vkVoidFunction) -> *const c_void { f.map_or(std::ptr::null(), |f| f as *const c_void) }

/// An instance the recorder knows, or None where nothing is written down.
pub unsafe fn instance(info: &vk::InstanceCreateInfo) -> Option<Result<ash::Instance, vk::Result>> {
    let r = recorder()?;
    let driver = crate::driver()?.gipa;
    let make = std::mem::transmute::<unsafe extern "system" fn(), vk::PFN_vkCreateInstance>((r.gipa)(vk::Instance::null(), c"vkCreateInstance".as_ptr())?);
    let mut link = Link { next: std::ptr::null_mut(), gipa: below, other: std::ptr::null() };
    let chain = Chain { s_type: FOR_INSTANCE, p_next: info.p_next, function: 0, link: &mut link, spare: std::ptr::null() };
    let mut copy = *info;
    copy.p_next = &chain as *const Chain as *const c_void;
    let mut made = vk::Instance::null();
    let e = make(&copy, std::ptr::null(), &mut made);
    if e != vk::Result::SUCCESS { return Some(Err(e)); }
    Some(Ok(ash::Instance::load_with(|n| pointer(if n == c"vkDestroyInstance" { (r.gipa)(made, n.as_ptr()) } else { driver(made, n.as_ptr()) }), made)))
}

/// The same for a device of an instance made above.
pub unsafe fn device(of: &ash::Instance, gpu: vk::PhysicalDevice, info: &vk::DeviceCreateInfo) -> Option<Result<ash::Device, vk::Result>> {
    let r = recorder()?;
    mark(gpu.as_raw(), of.handle().as_raw());
    let make = std::mem::transmute::<unsafe extern "system" fn(), vk::PFN_vkCreateDevice>((r.gipa)(of.handle(), c"vkCreateDevice".as_ptr())?);
    #[repr(C)]
    struct DeviceLink { next: *mut DeviceLink, gipa: vk::PFN_vkGetInstanceProcAddr, gdpa: vk::PFN_vkGetDeviceProcAddr }
    let below_device = of.fp_v1_0().get_device_proc_addr;
    let mut link = DeviceLink { next: std::ptr::null_mut(), gipa: below, gdpa: below_device };
    let chain = Chain { s_type: FOR_DEVICE, p_next: info.p_next, function: 0, link: &mut link as *mut DeviceLink as *mut Link, spare: std::ptr::null() };
    let mut copy = *info;
    copy.p_next = &chain as *const Chain as *const c_void;
    let mut made = vk::Device::null();
    let e = make(gpu, &copy, std::ptr::null(), &mut made);
    if e != vk::Result::SUCCESS { return Some(Err(e)); }
    log!("shaders are written down");
    Some(Ok(ash::Device::load_with(|n| pointer(if wanted(n) { (r.gdpa)(made, n.as_ptr()) } else { below_device(made, n.as_ptr()) }), made)))
}

/// What a game gets that asks for [name] itself.
pub unsafe fn function(device: vk::Device, name: &CStr) -> vk::PFN_vkVoidFunction {
    if !wanted(name) { return None; }
    (recorder()?.gdpa)(device, name.as_ptr())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn has_the_layout_of_the_layer_interface() {
        assert_eq!(std::mem::size_of::<Link>(), 24);
        assert_eq!(std::mem::size_of::<Chain>(), 40);
        assert_eq!(std::mem::offset_of!(Chain, link), 24);
    }

    #[test]
    fn destroying_goes_through_it_and_drawing_does_not() {
        assert!(wanted(c"vkDestroyDevice") && wanted(c"vkCreateShaderModule"));
        assert!(!wanted(c"vkCmdDraw") && !wanted(c"vkCmdBindPipeline") && !wanted(c"vkDestroyShaderModule"));
    }
}
