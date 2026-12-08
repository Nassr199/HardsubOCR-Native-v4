use jni::objects::{JByteArray, JClass, JIntArray};
use jni::sys::{jboolean, jint, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

#[no_mangle]
pub extern "system" fn Java_com_abdulrahman_hardsubocr_video_RustNative_nativeInfo<'local>(
    env: JNIEnv<'local>,
    _cls: JClass<'local>,
) -> jstring {
    let arch = if cfg!(target_arch = "aarch64") {
        "ARM64 NEON"
    } else if cfg!(target_arch = "arm") {
        "ARMv7"
    } else {
        "x86_64"
    };
    let s = format!("Rust Native Engine ({arch} · zero-GC)");
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

/// Bit-identical BT.601 limited-range YUV420 -> ARGB conversion (matches RoiFrame.toArgb).
#[no_mangle]
pub extern "system" fn Java_com_abdulrahman_hardsubocr_video_RustNative_nativeYuvToArgb<'local>(
    env: JNIEnv<'local>,
    _cls: JClass<'local>,
    y_arr: JByteArray<'local>,
    u_arr: JByteArray<'local>,
    v_arr: JByteArray<'local>,
    w: jint,
    h: jint,
    step: jint,
    out_arr: JIntArray<'local>,
) -> jboolean {
    let (w, h, step) = (w as usize, h as usize, (step.max(1)) as usize);
    let ow = (w / step).max(1);
    let oh = (h / step).max(1);
    let cw = (w / 2).max(1);
    let ch = (h / 2).max(1);

    let mut y = vec![0i8; w * h];
    let mut u = vec![0i8; cw * ch];
    let mut v = vec![0i8; cw * ch];
    if env.get_byte_array_region(&y_arr, 0, &mut y).is_err()
        || env.get_byte_array_region(&u_arr, 0, &mut u).is_err()
        || env.get_byte_array_region(&v_arr, 0, &mut v).is_err()
    {
        return JNI_FALSE;
    }

    let mut argb = vec![0i32; ow * oh];
    for j in 0..oh {
        let sy = j * step;
        let cy = (sy >> 1).min(ch - 1);
        let y_row = sy * w;
        let uv_row = cy * cw;
        let o = j * ow;
        for i in 0..ow {
            let sx = i * step;
            let cx = (sx >> 1).min(cw - 1);
            let yy = (y[y_row + sx] as u8 as i32) - 16;
            let uu = (u[uv_row + cx] as u8 as i32) - 128;
            let vv = (v[uv_row + cx] as u8 as i32) - 128;
            let c = yy.max(0) * 1192;
            let rr = ((c + 1634 * vv) >> 10).clamp(0, 255);
            let gg = ((c - 833 * vv - 400 * uu) >> 10).clamp(0, 255);
            let bb = ((c + 2066 * uu) >> 10).clamp(0, 255);
            argb[o + i] = (0xFF00_0000u32 as i32) | (rr << 16) | (gg << 8) | bb;
        }
    }

    if env.set_int_array_region(&out_arr, 0, &argb).is_err() {
        return JNI_FALSE;
    }
    JNI_TRUE
}

/// Bit-identical Rust port of ClassicViews.letterRoots (outlineOf + 4-connected BFS).
#[no_mangle]
pub extern "system" fn Java_com_abdulrahman_hardsubocr_video_RustNative_nativeLetterRoots<'local>(
    env: JNIEnv<'local>,
    _cls: JClass<'local>,
    argb_arr: JIntArray<'local>,
    w: jint,
    h: jint,
    prm_arr: JIntArray<'local>,
    roots_out: JIntArray<'local>,
) -> jboolean {
    let (w, h) = (w as usize, h as usize);
    let n = w * h;
    if n == 0 {
        return JNI_FALSE;
    }
    let mut prm = [0i32; 8];
    let mut argb = vec![0i32; n];
    if env.get_int_array_region(&prm_arr, 0, &mut prm).is_err()
        || env.get_int_array_region(&argb_arr, 0, &mut argb).is_err()
    {
        return JNI_FALSE;
    }

    let outline = prm[0];
    let fill = prm[1];
    let speck = prm[2] as usize;
    let tallest = prm[3] as usize;
    let largest = prm[4] as usize;
    let valley = prm[5];
    let valley_cap = prm[6];

    let mut lum = vec![0i32; n];
    for (i, &c) in argb.iter().enumerate() {
        let r = (c >> 16) & 255;
        let g = (c >> 8) & 255;
        let b = c & 255;
        lum[i] = (299 * r + 587 * g + 114 * b) / 1000;
    }

    let lum_at = |x: isize, y: isize| -> i32 {
        let cx = x.clamp(0, (w - 1) as isize) as usize;
        let cy = y.clamp(0, (h - 1) as isize) as usize;
        lum[cy * w + cx]
    };

    let mut dark = vec![false; n];
    for y in 0..h {
        let yi = y as isize;
        let row = y * w;
        for x in 0..w {
            let v = lum[row + x];
            let mut is_dark = v <= outline;
            if !is_dark && valley > 0 && v <= valley_cap {
                let xi = x as isize;
                let need = v + valley;
                const DIRS: [(isize, isize); 4] = [(1, 0), (0, 1), (1, 1), (1, -1)];
                for &(dx, dy) in &DIRS {
                    let a = lum_at(xi + dx, yi + dy).max(lum_at(xi + 2 * dx, yi + 2 * dy));
                    if a < need {
                        continue;
                    }
                    let b = lum_at(xi - dx, yi - dy).max(lum_at(xi - 2 * dx, yi - 2 * dy));
                    if b >= need {
                        is_dark = true;
                        break;
                    }
                }
            }
            dark[row + x] = is_dark;
        }
    }

    let mut out = vec![-2i32; n];
    let mut queue = vec![0usize; n];

    for s0 in 0..n {
        if out[s0] != -2 {
            continue;
        }
        if dark[s0] {
            out[s0] = -1;
            continue;
        }
        let mut qh = 0usize;
        let mut qt = 0usize;
        let mut edge = false;
        let mut top = h;
        let mut bottom = 0usize;
        let mut min_idx = s0;
        let mut sum = 0i64;
        queue[qt] = s0;
        qt += 1;
        out[s0] = -3;

        while qh < qt {
            let i = queue[qh];
            qh += 1;
            let x = i % w;
            let y = i / w;
            sum += lum[i] as i64;
            if y < top { top = y; }
            if y > bottom { bottom = y; }
            if i < min_idx { min_idx = i; }
            if x == 0 || y == 0 || x == w - 1 || y == h - 1 { edge = true; }

            if x > 0 {
                let j = i - 1;
                if out[j] == -2 && !dark[j] { out[j] = -3; queue[qt] = j; qt += 1; }
            }
            if x + 1 < w {
                let j = i + 1;
                if out[j] == -2 && !dark[j] { out[j] = -3; queue[qt] = j; qt += 1; }
            }
            if y > 0 {
                let j = i - w;
                if out[j] == -2 && !dark[j] { out[j] = -3; queue[qt] = j; qt += 1; }
            }
            if y + 1 < h {
                let j = i + w;
                if out[j] == -2 && !dark[j] { out[j] = -3; queue[qt] = j; qt += 1; }
            }
        }

        let keep = !edge
            && qt >= speck
            && qt <= largest
            && (bottom - top + 1) <= tallest
            && (sum / (qt as i64)) >= (fill as i64);
        let val = if keep { min_idx as i32 } else { -1 };
        for &idx in &queue[..qt] {
            out[idx] = val;
        }
    }

    if env.set_int_array_region(&roots_out, 0, &out).is_err() {
        return JNI_FALSE;
    }
    JNI_TRUE
}
