//! Opens a Vulkan driver in a plain Android process, without a Vulkan loader in between.

#[cfg(target_os = "android")]
pub mod buffers;

use ash::vk;
use std::ffi::{c_char, c_int, c_void, CStr, CString};
use std::path::{Path, PathBuf};

/// Android's number for a Vulkan format, or None when the display cannot take it.
pub fn buffer_format(f: vk::Format) -> Option<u32> {
    Some(match f {
        vk::Format::R8G8B8A8_UNORM | vk::Format::R8G8B8A8_SRGB => 1,
        vk::Format::B8G8R8A8_UNORM | vk::Format::B8G8R8A8_SRGB => 5,
        vk::Format::R16G16B16A16_SFLOAT => 0x16,
        vk::Format::A2B10G10R10_UNORM_PACK32 => 0x2b,
        _ => return None,
    })
}

pub enum Source {
    /// The phone's own driver.
    Phone,
    /// A driver file, for example a Turnip build.
    File(PathBuf),
}

#[derive(Debug)]
pub enum OpenError {
    NotFound(PathBuf),
    Load(String),
    NotADriver(String),
}

impl std::fmt::Display for OpenError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            OpenError::NotFound(p) => write!(f, "driver file not found: {}", p.display()),
            OpenError::Load(e) => write!(f, "driver does not load: {e}"),
            OpenError::NotADriver(e) => write!(f, "not a usable Vulkan driver: {e}"),
        }
    }
}

/// Opens a driver file where Android does not let a process do so itself: inside an app.
pub static OPENER: std::sync::OnceLock<unsafe extern "C" fn(*const c_char) -> *mut c_void> = std::sync::OnceLock::new();

pub struct Driver {
    pub gipa: vk::PFN_vkGetInstanceProcAddr,
    pub how: String,
    /// Opened by us from its file, not through Android.
    pub file: bool,
}

const PHONE_VULKAN: &str = "/system/lib64/libvulkan.so";
const HARDWARE_MODULE_TAG: u32 = u32::from_be_bytes(*b"HWMT");

/// Start of Android's `hw_module_t` (hardware/hardware.h, stable since Android 1.0).
#[repr(C)]
struct HwModule {
    tag: u32,
    module_api_version: u16,
    hal_api_version: u16,
    id: *const c_char,
    name: *const c_char,
    author: *const c_char,
    methods: *const HwModuleMethods,
}

#[repr(C)]
struct HwModuleMethods {
    open: Option<unsafe extern "C" fn(*const HwModule, *const c_char, *mut *mut HwVulkanDevice) -> c_int>,
}

/// Android's `hw_device_t` followed by the three entries of `hwvulkan_device_t`.
#[repr(C)]
struct HwVulkanDevice {
    tag: u32,
    version: u32,
    module: *const HwModule,
    reserved: [u64; 12],
    close: *const c_void,
    enumerate_instance_extensions: *const c_void,
    create_instance: *const c_void,
    get_instance_proc_addr: Option<vk::PFN_vkGetInstanceProcAddr>,
}

fn dl_error() -> String {
    // SAFETY: dlerror returns null or a NUL-terminated string valid until the next dl call.
    unsafe {
        let e = libc::dlerror();
        if e.is_null() { "unknown reason".into() } else { CStr::from_ptr(e).to_string_lossy().into_owned() }
    }
}

fn load(path: &Path) -> Result<*mut c_void, OpenError> {
    let c = CString::new(path.as_os_str().as_encoded_bytes()).map_err(|_| OpenError::NotFound(path.into()))?;
    // SAFETY: `c` is a NUL-terminated path.
    let handle = unsafe { libc::dlopen(c.as_ptr(), libc::RTLD_NOW | libc::RTLD_LOCAL) };
    if handle.is_null() { Err(OpenError::Load(dl_error())) } else { Ok(handle) }
}

fn symbol(handle: *mut c_void, name: &CStr) -> *mut c_void {
    // SAFETY: `handle` came from dlopen and is never closed.
    unsafe { libc::dlsym(handle, name.as_ptr()) }
}

pub fn open(source: &Source) -> Result<Driver, OpenError> {
    match source {
        Source::Phone => {
            let handle = load(Path::new(PHONE_VULKAN))?;
            let f = symbol(handle, c"vkGetInstanceProcAddr");
            if f.is_null() {
                return Err(OpenError::NotADriver("no vkGetInstanceProcAddr".into()));
            }
            // SAFETY: the exported symbol has this signature by the Vulkan specification.
            let gipa = unsafe { std::mem::transmute::<*mut c_void, vk::PFN_vkGetInstanceProcAddr>(f) };
            Ok(Driver { gipa, how: format!("phone driver through {PHONE_VULKAN}"), file: false })
        }
        Source::File(path) => {
            if !path.is_file() {
                return Err(OpenError::NotFound(path.clone()));
            }
            open_module(path)
        }
    }
}

fn open_module(path: &Path) -> Result<Driver, OpenError> {
    let handle = match (OPENER.get(), CString::new(path.as_os_str().as_encoded_bytes())) {
        // SAFETY: `c` is a NUL-terminated path.
        (Some(open), Ok(c)) => unsafe { open(c.as_ptr()) },
        _ => std::ptr::null_mut(),
    };
    let handle = if handle.is_null() { load(path)? } else { handle };
    let module = symbol(handle, c"HMI") as *const HwModule;
    if module.is_null() {
        // A driver for Linux, as Vulkan loaders open it.
        #[cfg(not(target_os = "android"))]
        {
            let f = symbol(handle, c"vk_icdGetInstanceProcAddr");
            let agree = symbol(handle, c"vk_icdNegotiateLoaderICDInterfaceVersion");
            if !f.is_null() && !agree.is_null() {
                let mut version = 5u32;
                // SAFETY: both have these signatures by the loader's specification.
                unsafe {
                    std::mem::transmute::<*mut c_void, unsafe extern "C" fn(*mut u32) -> c_int>(agree)(&mut version);
                    return Ok(Driver { gipa: std::mem::transmute::<*mut c_void, vk::PFN_vkGetInstanceProcAddr>(f), how: format!("Linux driver {} opened directly", path.display()), file: true });
                }
            }
        }
        return Err(OpenError::NotADriver("no Android driver module inside".into()));
    }
    // SAFETY: HMI is a static hw_module_t; the tag is checked before anything else is used.
    unsafe {
        if (*module).tag != HARDWARE_MODULE_TAG {
            return Err(OpenError::NotADriver("unknown module kind".into()));
        }
        if (*module).id.is_null() || CStr::from_ptr((*module).id) != c"vulkan" {
            return Err(OpenError::NotADriver("module is not a Vulkan driver".into()));
        }
        let open = (*module).methods.as_ref().and_then(|m| m.open)
            .ok_or_else(|| OpenError::NotADriver("module cannot be opened".into()))?;
        let mut device: *mut HwVulkanDevice = std::ptr::null_mut();
        let rc = open(module, c"vk0".as_ptr(), &mut device);
        if rc != 0 || device.is_null() {
            return Err(OpenError::NotADriver(format!("module refused to open ({rc})")));
        }
        let gipa = (*device).get_instance_proc_addr
            .ok_or_else(|| OpenError::NotADriver("no entry point".into()))?;
        Ok(Driver { gipa, how: format!("driver file {} opened directly", path.display()), file: true })
    }
}

/// Mesa's drivers for chips other than Adreno do not know in which compressed form the phone lays out a
/// display buffer. They draw plain rows into it, the display unpacks them, and the picture is scrambled
/// (Mali-G57 with PanVK). The makers' own drivers know their phone's forms. DG_PLAIN = 0 or 1 decides for tests.
pub fn plain(driver: vk::DriverId) -> bool {
    match std::env::var("DG_PLAIN").as_deref() {
        Ok("0") => false,
        Ok("1") => true,
        _ => matches!(driver, vk::DriverId::MESA_PANVK | vk::DriverId::MESA_RADV),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn missing_file_is_an_error() {
        assert!(matches!(open(&Source::File("/nope.so".into())), Err(OpenError::NotFound(_))));
    }

    #[test]
    fn a_plain_library_is_not_a_driver() {
        assert!(matches!(open(&Source::File("/system/lib64/libz.so".into())), Err(OpenError::NotADriver(_))));
    }

    #[test]
    fn device_layout_matches_android() {
        assert_eq!(std::mem::offset_of!(HwVulkanDevice, close), 112);
        assert_eq!(std::mem::offset_of!(HwVulkanDevice, get_instance_proc_addr), 136);
        assert_eq!(std::mem::offset_of!(HwModule, methods), 32);
    }
}
