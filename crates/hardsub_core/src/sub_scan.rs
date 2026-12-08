use rayon::prelude::*;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SubLang {
    Arabic,
    English,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SubStyle {
    Light,
    Dark,
}

#[derive(Debug, Clone)]
pub struct ScanParams {
    pub lang: SubLang,
    pub style: SubStyle,
    pub bright_high: i32,
    pub contrast_high: i32,
    pub bright_low: i32,
    pub contrast_low: i32,
    pub radius: i32,
    pub ridge_radius: i32,
    pub stroke_component: usize,
    pub attach_radius: i32,
    pub min_text_pixels: usize,
    pub min_text_fraction: f64,
    pub min_span_fraction: f64,
    pub change_both: f64,
    pub change_extreme: f64,
    pub confirm_frames: usize,
    pub min_duration_ms: i64,
    pub bridge_ms: i64,
}

impl ScanParams {
    pub fn preset(lang: SubLang, style: SubStyle) -> Self {
        match lang {
            SubLang::Arabic => Self {
                lang,
                style,
                bright_high: 150,
                contrast_high: 60,
                bright_low: 110,
                contrast_low: 38,
                radius: 1,
                ridge_radius: 4,
                stroke_component: 16,
                attach_radius: 5,
                min_text_pixels: 24,
                min_text_fraction: 0.0006,
                min_span_fraction: 0.010,
                change_both: 0.25,
                change_extreme: 0.85,
                confirm_frames: 3,
                min_duration_ms: 160,
                bridge_ms: 440,
            },
            SubLang::English => Self {
                lang,
                style,
                bright_high: 150,
                contrast_high: 60,
                bright_low: 110,
                contrast_low: 38,
                radius: 1,
                ridge_radius: 4,
                stroke_component: 16,
                attach_radius: 5,
                min_text_pixels: 24,
                min_text_fraction: 0.0006,
                min_span_fraction: 0.010,
                change_both: 0.22,
                change_extreme: 0.85,
                confirm_frames: 2,
                min_duration_ms: 160,
                bridge_ms: 360,
            },
        }
    }
}

#[derive(Debug, Clone)]
pub struct LumaGrid {
    pub width: usize,
    pub height: usize,
    pub data: Vec<u8>,
}

#[derive(Debug, Clone)]
pub struct TextMask {
    pub width: usize,
    pub height: usize,
    pub bits: Vec<u8>,
    pub count: usize,
}

#[derive(Debug, Clone)]
pub struct ScanSegment {
    pub id: usize,
    pub start_us: i64,
    pub end_us: i64,
    pub frame_count: usize,
}

pub struct ScanMask;

impl ScanMask {
    /// Bit-identical CPU reference to `native/classify.comp` (parallelized across rows via `rayon`).
    pub fn classify(grid: &LumaGrid, p: &ScanParams) -> Vec<u8> {
        let w = grid.width;
        let h = grid.height;
        let n = w * h;
        let mut out = vec![0u8; n];
        if w < 3 || h < 3 {
            return out;
        }
        let invert = p.style == SubStyle::Dark;
        let mr = p.radius.max(1) as isize;
        let rr = p.ridge_radius as isize;

        let px = |x: isize, y: isize| -> i32 {
            let v = grid.data[(y as usize) * w + (x as usize)] as i32;
            if invert { 255 - v } else { v }
        };

        out.par_chunks_mut(w).enumerate().for_each(|(y_u, row)| {
            let y = y_u as isize;
            for x_u in 0..w {
                let x = x_u as isize;
                let c = px(x, y);
                if c < p.bright_low {
                    continue;
                }
                let y0 = (y - mr).max(0);
                let y1 = (y + mr).min(h as isize - 1);
                let x0 = (x - mr).max(0);
                let x1 = (x + mr).min(w as isize - 1);
                let mut m = 255;
                for yy in y0..=y1 {
                    for xx in x0..=x1 {
                        let v = px(xx, yy);
                        if v < m {
                            m = v;
                        }
                    }
                }
                let d = c - m;
                if c >= p.bright_high && d >= p.contrast_high {
                    let limit = c - p.contrast_high;
                    let mut a = false;
                    let mut b = false;
                    let mut is_ridge = false;
                    for k in 1..=rr {
                        if !a && x - k >= 0 && px(x - k, y) <= limit { a = true; }
                        if !b && x + k < w as isize && px(x + k, y) <= limit { b = true; }
                        if a && b { is_ridge = true; break; }
                    }
                    if !is_ridge {
                        a = false;
                        b = false;
                        for k in 1..=rr {
                            if !a && y - k >= 0 && px(x, y - k) <= limit { a = true; }
                            if !b && y + k < h as isize && px(x, y + k) <= limit { b = true; }
                            if a && b { is_ridge = true; break; }
                        }
                    }
                    if is_ridge {
                        row[x_u] = 2;
                        continue;
                    }
                }
                if d >= p.contrast_low {
                    row[x_u] = 1;
                }
            }
        });
        out
    }

    /// 8-connected hysteresis reconstruction from `classify.comp` output classes (0/1/2).
    pub fn from_classes(classes: &[u8], w: usize, h: usize) -> TextMask {
        let n = w * h;
        let mut bits = vec![0u8; n];
        let mut queue: Vec<usize> = Vec::with_capacity(n / 8);

        for (i, &c) in classes.iter().enumerate() {
            if c == 2 {
                bits[i] = 1;
                queue.push(i);
            }
        }

        let mut head = 0usize;
        while head < queue.len() {
            let idx = queue[head];
            head += 1;
            let x = (idx % w) as isize;
            let y = (idx / w) as isize;
            for dy in -1..=1 {
                let ny = y + dy;
                if ny < 0 || ny >= h as isize { continue; }
                for dx in -1..=1 {
                    if dx == 0 && dy == 0 { continue; }
                    let nx = x + dx;
                    if nx < 0 || nx >= w as isize { continue; }
                    let ni = (ny as usize) * w + (nx as usize);
                    if bits[ni] == 0 && classes[ni] == 1 {
                        bits[ni] = 1;
                        queue.push(ni);
                    }
                }
            }
        }

        let count = Self::count_nonzero(&bits);
        TextMask { width: w, height: h, bits, count }
    }

    /// ARM NEON SIMD-accelerated non-zero mask pixel counter (with portable fallback).
    pub fn count_nonzero(bits: &[u8]) -> usize {
        #[cfg(target_arch = "aarch64")]
        unsafe {
            use std::arch::aarch64::*;
            let mut sum = 0usize;
            let mut chunks = bits.chunks_exact(16);
            for chunk in &mut chunks {
                let v = vld1q_u8(chunk.as_ptr());
                sum += vaddlvq_u8(v) as usize;
            }
            sum + chunks.remainder().iter().map(|&b| b as usize).sum::<usize>()
        }
        #[cfg(not(target_arch = "aarch64"))]
        {
            bits.iter().map(|&b| b as usize).sum()
        }
    }
}

pub struct SubtitleTracker {
    params: ScanParams,
    active: Option<(usize, i64, i64, Vec<u8>, usize)>,
    pending_change: usize,
    next_id: usize,
    segments: Vec<ScanSegment>,
}

impl SubtitleTracker {
    pub fn new(params: ScanParams) -> Self {
        Self {
            params,
            active: None,
            pending_change: 0,
            next_id: 1,
            segments: Vec::new(),
        }
    }

    pub fn feed(&mut self, pts_us: i64, mask: &TextMask) {
        let min_px = self.params.min_text_pixels
            .max(((mask.width * mask.height) as f64 * self.params.min_text_fraction) as usize);
        let has_text = mask.count >= min_px;

        match &mut self.active {
            None => {
                if has_text {
                    let id = self.next_id;
                    self.next_id += 1;
                    self.active = Some((id, pts_us, pts_us, mask.bits.clone(), 1));
                    self.pending_change = 0;
                }
            }
            Some((id, start_us, end_us, ref_bits, frames)) => {
                if !has_text {
                    self.pending_change += 1;
                    if self.pending_change >= self.params.confirm_frames {
                        let seg = ScanSegment {
                            id: *id,
                            start_us: *start_us,
                            end_us: *end_us,
                            frame_count: *frames,
                        };
                        if (seg.end_us - seg.start_us) / 1000 >= self.params.min_duration_ms {
                            self.segments.push(seg);
                        }
                        self.active = None;
                        self.pending_change = 0;
                    }
                    return;
                }

                let (lost, added) = Self::diff_ratio(ref_bits, &mask.bits);
                let two_sided = lost >= self.params.change_both && added >= self.params.change_both;
                let extreme = lost >= self.params.change_extreme || added >= self.params.change_extreme;

                if two_sided || extreme {
                    self.pending_change += 1;
                    if self.pending_change >= self.params.confirm_frames {
                        let seg = ScanSegment {
                            id: *id,
                            start_us: *start_us,
                            end_us: *end_us,
                            frame_count: *frames,
                        };
                        if (seg.end_us - seg.start_us) / 1000 >= self.params.min_duration_ms {
                            self.segments.push(seg);
                        }
                        let new_id = self.next_id;
                        self.next_id += 1;
                        self.active = Some((new_id, pts_us, pts_us, mask.bits.clone(), 1));
                        self.pending_change = 0;
                    }
                } else {
                    self.pending_change = 0;
                    *end_us = pts_us;
                    *frames += 1;
                }
            }
        }
    }

    pub fn finish(mut self) -> Vec<ScanSegment> {
        if let Some((id, start_us, end_us, _, frames)) = self.active.take() {
            if (end_us - start_us) / 1000 >= self.params.min_duration_ms {
                self.segments.push(ScanSegment { id, start_us, end_us, frame_count: frames });
            }
        }
        self.segments
    }

    fn diff_ratio(a: &[u8], b: &[u8]) -> (f64, f64) {
        let mut a_cnt = 0usize;
        let mut b_cnt = 0usize;
        let mut lost = 0usize;
        let mut added = 0usize;
        for (&x, &y) in a.iter().zip(b.iter()) {
            if x != 0 {
                a_cnt += 1;
                if y == 0 { lost += 1; }
            }
            if y != 0 {
                b_cnt += 1;
                if x == 0 { added += 1; }
            }
        }
        let lr = if a_cnt > 0 { lost as f64 / a_cnt as f64 } else { 0.0 };
        let ar = if b_cnt > 0 { added as f64 / b_cnt as f64 } else { 0.0 };
        (lr, ar)
    }
}
