use crate::ffi::ffi::GlyphBox;
use rayon::prelude::*;

#[derive(Debug, Clone, Copy)]
pub struct TrackedGlyph {
    pub min_x: i32,
    pub max_x: i32,
    pub min_y: i32,
    pub max_y: i32,
    pub pixel_count: i32,
    pub mean_luma: u8,
}

impl From<&GlyphBox> for TrackedGlyph {
    fn from(g: &GlyphBox) -> Self {
        let mean = if g.pixel_count > 0 {
            (g.sum_luma / g.pixel_count).clamp(0, 255) as u8
        } else {
            0
        };
        Self {
            min_x: g.min_x,
            max_x: g.max_x,
            min_y: g.min_y,
            max_y: g.max_y,
            pixel_count: g.pixel_count,
            mean_luma: mean,
        }
    }
}

#[derive(Debug, Clone)]
pub struct LetterLine {
    pub start_us: i64,
    pub end_us: i64,
    pub glyph_count: usize,
    pub frames: usize,
}

pub struct GlyphTrack;

impl GlyphTrack {
    /// Computes IoU overlap score between two sets of compact GPU glyph boxes in parallel.
    pub fn overlap_score(a: &[TrackedGlyph], b: &[TrackedGlyph]) -> f64 {
        if a.is_empty() || b.is_empty() {
            return 0.0;
        }
        let matched: usize = a
            .par_iter()
            .filter(|ga| {
                b.iter().any(|gb| {
                    let ix = (ga.max_x.min(gb.max_x) - ga.min_x.max(gb.min_x) + 1).max(0);
                    let iy = (ga.max_y.min(gb.max_y) - ga.min_y.max(gb.min_y) + 1).max(0);
                    let inter = (ix * iy) as f64;
                    let area_a = ((ga.max_x - ga.min_x + 1) * (ga.max_y - ga.min_y + 1)).max(1) as f64;
                    let area_b = ((gb.max_x - gb.min_x + 1) * (gb.max_y - gb.min_y + 1)).max(1) as f64;
                    inter / (area_a + area_b - inter).max(1.0) >= 0.55
                })
            })
            .count();
        matched as f64 / a.len().max(b.len()) as f64
    }
}

pub struct LetterTrack {
    min_glyphs: usize,
    min_duration_ms: i64,
    active: Option<(i64, i64, Vec<TrackedGlyph>, usize)>,
    finished: Vec<LetterLine>,
}

impl LetterTrack {
    pub fn new(min_glyphs: usize, min_duration_ms: i64) -> Self {
        Self {
            min_glyphs,
            min_duration_ms,
            active: None,
            finished: Vec::new(),
        }
    }

    pub fn feed(&mut self, pts_us: i64, gpu_boxes: &[GlyphBox]) {
        let glyphs: Vec<TrackedGlyph> = gpu_boxes.iter().map(TrackedGlyph::from).collect();
        let has_line = glyphs.len() >= self.min_glyphs;

        match &mut self.active {
            None => {
                if has_line {
                    self.active = Some((pts_us, pts_us, glyphs, 1));
                }
            }
            Some((start_us, end_us, ref_glyphs, frames)) => {
                if !has_line {
                    self.flush_active();
                    return;
                }
                let score = GlyphTrack::overlap_score(ref_glyphs, &glyphs);
                if score >= 0.60 {
                    *end_us = pts_us;
                    *frames += 1;
                } else {
                    self.flush_active();
                    self.active = Some((pts_us, pts_us, glyphs, 1));
                }
            }
        }
    }

    fn flush_active(&mut self) {
        if let Some((s, e, g, frames)) = self.active.take() {
            if (e - s) / 1000 >= self.min_duration_ms {
                self.finished.push(LetterLine {
                    start_us: s,
                    end_us: e,
                    glyph_count: g.len(),
                    frames,
                });
            }
        }
    }

    pub fn finish(mut self) -> Vec<LetterLine> {
        self.flush_active();
        self.finished
    }
}
