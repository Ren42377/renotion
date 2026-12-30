// Android C ABI for EffectCraft's dependency-free expression utilities.
mod noise;
mod rewrite;

#[unsafe(no_mangle)]
pub unsafe extern "C" fn am_rewrite(src: *const u8, size: usize, dst: *mut u8, capacity: usize) -> usize {
    let Ok(text) = std::str::from_utf8(unsafe { std::slice::from_raw_parts(src, size) }) else { return 0 };
    if text.len() > 16384 || rewrite::check_nesting(text).is_err() { return 0 }
    let result = rewrite::rewrite(text);
    if result.len() > capacity || result.is_empty() { return 0 }
    unsafe { std::ptr::copy_nonoverlapping(result.as_ptr(), dst, result.len()) };
    result.len()
}

#[unsafe(no_mangle)]
pub unsafe extern "C" fn am_signal(op: i32, values: *const f64, out: *mut f64) -> usize {
    let a = unsafe { std::slice::from_raw_parts(values, 8) };
    let out = unsafe { std::slice::from_raw_parts_mut(out, 16) };
    if op == 0 {
        out[0] = noise::noise3(a[0],a[1],a[2]);
    } else if op == 1 {
        let time = if a[3] == 0.0 { a[4] } else { 0.0 };
        out[0] = noise::unit(noise::mix(&[a[0].to_bits(),a[1].to_bits(),a[2].to_bits(),time.to_bits(),a[5].to_bits()]));
    } else {
        let seed = noise::mix(&[a[0].to_bits(),a[1].to_bits()]);
        let offsets = noise::wiggle(seed,(a[2] as usize).clamp(1,16),a[3],a[4],a[5],a[6],a[7]);
        out[..offsets.len()].copy_from_slice(&offsets);
        return offsets.len()
    }
    1
}
