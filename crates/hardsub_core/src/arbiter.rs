use crate::arabic_text::ArabicText;
use crate::ensemble::Ensemble;
use crate::merge::SubEntry;

#[derive(Debug, Clone)]
pub struct ArbiterSegment {
    pub start_us: i64,
    pub end_us: i64,
    pub continues_prev: bool,
    pub text: String,
}

pub struct Arbiter;

impl Arbiter {
    /// Joins unbroken segments proven to stay on screen when their OCR readings match.
    pub fn join_unbroken(segments: &[ArbiterSegment]) -> Vec<SubEntry> {
        let mut out: Vec<SubEntry> = Vec::with_capacity(segments.len());
        for seg in segments {
            let trimmed = seg.text.trim();
            if trimmed.is_empty() {
                continue;
            }
            if seg.continues_prev {
                if let Some(last) = out.last_mut() {
                    if ArabicText::canonical_key(&last.text) == ArabicText::canonical_key(trimmed) {
                        last.end_ms = last.end_ms.max(seg.end_us / 1000);
                        continue;
                    }
                }
            }
            out.push(SubEntry {
                start_ms: seg.start_us / 1000,
                end_ms: seg.end_us / 1000,
                text: trimmed.to_string(),
            });
        }
        out
    }

    /// Resolves base (2.1) segments with evidence from secondary engines (2.2, 2.0).
    pub fn resolve(base: &[ArbiterSegment], alts: &[Vec<ArbiterSegment>]) -> Vec<SubEntry> {
        let mut kept = Self::join_unbroken(base);
        for alt_list in alts {
            for a in alt_list {
                if a.text.trim().is_empty() {
                    continue;
                }
                let a_start_ms = a.start_us / 1000;
                let a_end_ms = a.end_us / 1000;
                let overlaps = kept.iter().any(|k| {
                    Ensemble::same_subtitle(k.start_ms, k.end_ms, a_start_ms, a_end_ms, 0.30)
                });
                if !overlaps {
                    kept.push(SubEntry {
                        start_ms: a_start_ms,
                        end_ms: a_end_ms,
                        text: a.text.trim().to_string(),
                    });
                }
            }
        }
        kept.sort_by_key(|e| e.start_ms);
        kept
    }
}
