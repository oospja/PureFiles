#![no_std]

use core::{ffi::c_void, mem, slice};

#[panic_handler]
fn panic(_: &core::panic::PanicInfo) -> ! {
    unsafe { core::arch::asm!("brk #0", options(noreturn)) }
}

// One private direct ByteBuffer: permutation, (directory flag, offset) pairs,
// then lowercase UTF-16 keys. Offsets count u16 units from the key area.
fn order(words: &mut [u32], count: usize) -> bool {
    if count == 0 || count > 100_000 || words.len() < 3 * count + 1 {
        return false;
    }
    let (indices, rest) = words.split_at_mut(count);
    let (meta, data) = rest.split_at(2 * count + 1);
    // SAFETY: u32 storage is aligned for u16, borrowed read-only for this call.
    let keys = unsafe { slice::from_raw_parts(data.as_ptr().cast::<u16>(), data.len() * 2) };
    let offset = |i: usize| meta[2 * i] as usize;
    for (i, index) in indices.iter_mut().enumerate() {
        if offset(i) > offset(i + 1) || offset(i + 1) > keys.len() {
            return false;
        }
        *index = i as u32;
    }
    let key = |i: usize| (meta[2 * i + 1], &keys[offset(i)..offset(i + 1)], i);
    indices.sort_unstable_by(|a, b| key(*a as usize).cmp(&key(*b as usize)));
    true
}

type Ptr = *mut c_void;

// SAFETY: called only by RustSort with a fresh, writable, unshared direct buffer.
// JNI function table indices 230 and 231 are GetDirectBufferAddress/Capacity.
#[no_mangle]
pub unsafe extern "system" fn Java_com_purefiles_explorer_RustSort_sort(
    env: *const *const Ptr,
    _: Ptr,
    buffer: Ptr,
    count: i32,
) -> u8 {
    let addr: unsafe extern "system" fn(*const *const Ptr, Ptr) -> Ptr =
        mem::transmute(*(*env).add(230));
    let capacity: unsafe extern "system" fn(*const *const Ptr, Ptr) -> i64 =
        mem::transmute(*(*env).add(231));
    let len = capacity(env, buffer);
    if !(4..=16_777_216).contains(&len) || len % 4 != 0 {
        return 0;
    }
    let ptr = addr(env, buffer).cast::<u32>();
    if ptr.is_null() || !ptr.is_aligned() {
        return 0;
    }
    order(
        slice::from_raw_parts_mut(ptr, len as usize / 4),
        count as usize,
    ) as u8
}

// Abort-only test library, no unwinding across JNI.
#[no_mangle]
pub extern "C" fn rust_eh_personality() -> ! {
    unsafe { core::arch::asm!("brk #0", options(noreturn)) }
}
