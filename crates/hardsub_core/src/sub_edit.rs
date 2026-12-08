use crate::merge::SubEntry;
use crate::rtl::Rtl;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum CueFlag {
    Empty,
    NotArabic,
    Short,
    Overlap,
    Long,
}

impl CueFlag {
    pub fn label_ar(self) -> &'static str {
        match self {
            CueFlag::Empty => "بلا نص",
            CueFlag::NotArabic => "بلا حروف عربية",
            CueFlag::Short => "أقصر من ثلث ثانية",
            CueFlag::Overlap => "يتداخل مع السابق",
            CueFlag::Long => "أكثر من سطرين",
        }
    }
}

pub struct SubEdit;

impl SubEdit {
    pub fn merge_next(list: &[SubEntry], i: usize) -> Vec<SubEntry> {
        if i + 1 >= list.len() {
            return list.to_vec();
        }
        let a = &list[i];
        let b = &list[i + 1];
        let text = if a.text.trim().is_empty() {
            b.text.clone()
        } else if b.text.trim().is_empty() || a.text.trim() == b.text.trim() {
            a.text.clone()
        } else {
            format!("{}\n{}", a.text.trim_end(), b.text.trim_start())
        };
        let mut out = list.to_vec();
        out[i] = SubEntry {
            start_ms: a.start_ms,
            end_ms: a.end_ms.max(b.end_ms),
            text,
        };
        out.remove(i + 1);
        out
    }

    pub fn split(list: &[SubEntry], i: usize, at_byte: Option<usize>) -> Vec<SubEntry> {
        if i >= list.len() {
            return list.to_vec();
        }
        let e = &list[i];
        let Some(cut) = Self::split_point(&e.text, at_byte) else {
            return list.to_vec();
        };
        let first = e.text[..cut].trim().to_string();
        let second = e.text[cut..].trim().to_string();
        if first.is_empty() || second.is_empty() {
            return list.to_vec();
        }
        let dur = e.end_ms - e.start_ms;
        let f_len = first.chars().count() as i64;
        let s_len = second.chars().count() as i64;
        let mid = e.start_ms + dur * f_len / (f_len + s_len).max(1);
        let mut out = list.to_vec();
        out[i] = SubEntry { start_ms: e.start_ms, end_ms: mid, text: first };
        out.insert(i + 1, SubEntry { start_ms: mid, end_ms: e.end_ms, text: second });
        out
    }

    fn split_point(t: &str, at: Option<usize>) -> Option<usize> {
        if let Some(pos) = at {
            if pos > 0 && pos < t.len() && t.is_char_boundary(pos) {
                return Some(pos);
            }
        }
        let breaks: Vec<usize> = t.match_indices('\n').map(|(i, _)| i).collect();
        if !breaks.is_empty() {
            return Some(breaks[(breaks.len() - 1) / 2]);
        }
        let spaces: Vec<usize> = t.match_indices(' ').map(|(i, _)| i).collect();
        let mid = t.len() / 2;
        spaces.into_iter().min_by_key(|&s| s.abs_diff(mid))
    }

    pub fn insert_after(list: &[SubEntry], i: usize) -> Vec<SubEntry> {
        let mut out = list.to_vec();
        let start = list.get(i).map(|e| e.end_ms).unwrap_or(0);
        let next = list.get(i + 1).map(|e| e.start_ms);
        let end = match next {
            Some(n) if n - start >= 300 => (start + 1500).min(n),
            _ => start + 1500,
        };
        let idx = if i < list.len() { i + 1 } else { 0 };
        out.insert(idx, SubEntry { start_ms: start, end_ms: end, text: String::new() });
        out
    }

    pub fn delete(list: &[SubEntry], i: usize) -> Vec<SubEntry> {
        let mut out = list.to_vec();
        if i < out.len() {
            out.remove(i);
        }
        out
    }

    pub fn retime(list: &[SubEntry], i: usize, start_ms: i64, end_ms: i64) -> Vec<SubEntry> {
        let mut out = list.to_vec();
        if let Some(e) = out.get_mut(i) {
            e.start_ms = start_ms.max(0);
            e.end_ms = end_ms.max(e.start_ms);
        }
        out
    }

    pub fn retext(list: &[SubEntry], i: usize, text: String) -> Vec<SubEntry> {
        let mut out = list.to_vec();
        if let Some(e) = out.get_mut(i) {
            e.text = text;
        }
        out
    }

    pub fn flags(list: &[SubEntry], i: usize, arabic: bool) -> Vec<CueFlag> {
        let mut f = Vec::new();
        let Some(e) = list.get(i) else { return f };
        let t = e.text.trim();
        if t.is_empty() {
            f.push(CueFlag::Empty);
        } else if arabic && t.chars().filter(|&c| Rtl::is_rtl_letter(c)).count() < 2 {
            f.push(CueFlag::NotArabic);
        }
        if e.end_ms - e.start_ms < 334 {
            f.push(CueFlag::Short);
        }
        if i > 0 && e.start_ms < list[i - 1].end_ms {
            f.push(CueFlag::Overlap);
        }
        if t.lines().filter(|l| !l.trim().is_empty()).count() > 2 {
            f.push(CueFlag::Long);
        }
        f
    }

    pub fn best_overlap(start_ms: i64, end_ms: i64, spans: &[(i64, i64)]) -> Option<usize> {
        let mut best: Option<usize> = None;
        let mut best_len = 0i64;
        let mut lo = 0usize;
        let mut hi = spans.len();
        while lo < hi {
            let mid = (lo + hi) / 2;
            if spans[mid].1 <= start_ms {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        let mut k = lo.saturating_sub(1);
        let limit = end_ms.max(start_ms + 1);
        while k < spans.len() && spans[k].0 < limit {
            let len = end_ms.min(spans[k].1) - start_ms.max(spans[k].0);
            if len > best_len || (best.is_none() && len >= 0 && spans[k].0 == start_ms) {
                best_len = len.max(0);
                best = Some(k);
            }
            k += 1;
        }
        best
    }
}
