//! Android display buffers for a game's pictures: made where the game runs, or by the app for a game that
//! runs in a Linux without Android's libraries (native/fexlinux).

use std::ffi::c_void;
use std::sync::OnceLock;

#[repr(C)]
#[derive(Clone, Copy)]
pub struct BufferDesc { width: u32, height: u32, layers: u32, format: u32, usage: u64, stride: u32, rfu0: u32, rfu1: u64 }

#[link(name = "nativewindow")]
extern "C" {
    pub fn AHardwareBuffer_allocate(desc: *const BufferDesc, out: *mut *mut c_void) -> i32;
    pub fn AHardwareBuffer_release(buffer: *mut c_void);
    fn AHardwareBuffer_describe(buffer: *const c_void, out: *mut BufferDesc);
    pub fn AHardwareBuffer_sendHandleToUnixSocket(buffer: *const c_void, socket: i32) -> i32;
}

const GPU_READ: u64 = 1 << 8;
const GPU_DRAW: u64 = 1 << 9;
const DISPLAY: u64 = 1 << 11;
/// Only for saving pictures in tests.
const CPU_READ: u64 = 3;
/// Read by the processor now and then: such a buffer is laid out in plain rows.
const PLAIN: u64 = 2;

fn handle(buffer: *mut c_void) -> Option<*const i32> {
    type Handle = unsafe extern "C" fn(*const c_void) -> *const i32;
    static F: OnceLock<Option<Handle>> = OnceLock::new();
    // SAFETY: Android gives this function exactly this signature.
    unsafe {
        let f = (*F.get_or_init(|| {
            let p = libc::dlsym(libc::RTLD_DEFAULT, c"AHardwareBuffer_getNativeHandle".as_ptr());
            (!p.is_null()).then(|| std::mem::transmute(p))
        }))?;
        let h = f(buffer);
        (!h.is_null()).then_some(h)
    }
}

/// What stands in the handle of a Qualcomm phone's buffer: None on other phones, else whether it is
/// laid out compressed.
pub fn qualcomm(buffer: *mut c_void) -> Option<bool> {
    // SAFETY: a handle is its size, the number of its files, the number of its values, then both.
    unsafe {
        let h = handle(buffer)?;
        if *h.add(1) < 0 || *h.add(2) < 3 { return None; }
        let values = std::slice::from_raw_parts(h.add(3 + *h.add(1) as usize), 3);
        layout(values)
    }
}

/// The file behind a buffer, its row length in bytes, and whether it is laid out compressed: what a
/// driver outside Android needs to draw into it. Four bytes a point, or eight for the widest format.
pub fn file(buffer: *mut c_void) -> Option<(i32, u32, bool)> {
    let packed = qualcomm(buffer)?;
    // SAFETY: valid buffer; the handle has at least one file, or `qualcomm` had said None.
    unsafe {
        let h = handle(buffer)?;
        if *h.add(1) < 1 { return None; }
        let mut d: BufferDesc = std::mem::zeroed();
        AHardwareBuffer_describe(buffer, &mut d);
        Some((*h.add(3), d.stride * if d.format == 0x16 { 8 } else { 4 }, packed))
    }
}

fn layout(values: &[i32]) -> Option<bool> {
    if values[0] as u32 == u32::from_be_bytes(*b"gmsm") { return Some(values[1] as u32 & 0x0800_0000 != 0); }
    // Since the Snapdragon 8 Elite another part of Android's makes them ("snapalloc").
    (values[..2] == [0, 1]).then(|| values[2] as u32 & 0x0800_0000 != 0)
}

/// Compressed, if the phone is one with Qualcomm's buffers (elsewhere the same bit means something
/// else). Only such a picture can the display turn and enlarge by itself; any other keeps the graphics
/// chip busy at every refresh, and the game has to wait.
fn compressed() -> u64 {
    static BIT: OnceLock<u64> = OnceLock::new();
    *BIT.get_or_init(|| {
        let Some(b) = ask(64, 64, 1, 0) else { return 0 };
        let known = qualcomm(b).is_some();
        // SAFETY: the buffer was just made and is used nowhere else.
        unsafe { AHardwareBuffer_release(b) };
        if known { 1 << 28 } else { 0 }
    })
}

pub fn allocate(width: u32, height: u32, format: u32, plain: bool) -> Option<*mut c_void> {
    let more = if std::env::var_os("DG_SHOTS").is_some() { CPU_READ } else if plain { PLAIN } else { compressed() };
    ask(width, height, format, more).or_else(|| if more == 0 { None } else { ask(width, height, format, if plain { PLAIN } else { 0 }) })
}

/// Qualcomm's phones have no compressed buffers with blue first, which is what most games ask for. But
/// Turnip keeps red first in all its compressed pictures and only swaps the two when a shader reads or
/// writes them, so for the display it is a picture with red first.
pub fn red_first(turnip: bool, plain: bool, width: u32, height: u32, format: u32) -> Option<*mut c_void> {
    const BLUE_FIRST: u32 = 5;
    if format != BLUE_FIRST || !turnip || plain || compressed() == 0 { return None; }
    let b = allocate(width, height, 1, false)?;
    if qualcomm(b) == Some(true) { return Some(b); }
    // SAFETY: the buffer was just made and is used nowhere else.
    unsafe { AHardwareBuffer_release(b) };
    None
}

fn ask(width: u32, height: u32, format: u32, more: u64) -> Option<*mut c_void> {
    let desc = BufferDesc { width, height, layers: 1, format, usage: GPU_READ | GPU_DRAW | DISPLAY | more, stride: 0, rfu0: 0, rfu1: 0 };
    let mut b = std::ptr::null_mut();
    // SAFETY: valid description and place for the result.
    (unsafe { AHardwareBuffer_allocate(&desc, &mut b) } == 0 && !b.is_null()).then_some(b)
}


#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_buffer_says_how_it_is_laid_out() {
        let magic = i32::from_be_bytes(*b"gmsm");
        assert_eq!([layout(&[magic, 0x0800_0001, 0]), layout(&[magic, 1, -1]), layout(&[7, 0x0800_0000, 0])], [Some(true), Some(false), None]);
        assert_eq!([layout(&[0, 1, 0x0a00_0000]), layout(&[0, 1, 0x200])], [Some(true), Some(false)]);
    }
}
