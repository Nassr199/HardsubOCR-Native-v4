use crate::arabic_text::ArabicText;
use crate::rtl::{Rtl, RtlMode};
use crate::sequence_matcher::SequenceMatcher;
use crate::timestamps::Timestamps;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SubEntry {
    pub start_ms: i64,
    pub end_ms: i64,
    pub text: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum MergeMode {
    Pro,
    Strict,
    None,
}

pub struct Merge;

impl Merge {
    pub fn merge_pro(items: &[SubEntry], gap_ms: i64, normalize: bool) -> Vec<SubEntry> {
        let mut sorted = items.to_vec();
        sorted.sort_by_key(|e| e.start_ms);
        let mut out: Vec<SubEntry> = Vec::with_capacity(sorted.len());
        for it in sorted {
            let t = if normalize {
                ArabicText::norm_text(&it.text)
            } else {
                it.text.trim().to_string()
            };
            if t.is_empty() {
                continue;
            }
            if let Some(last) = out.last_mut() {
                if it.start_ms - last.end_ms <= gap_ms
                    && ArabicText::similarity_pro(&last.text, &t) >= 0.90
                {
                    last.end_ms = last.end_ms.max(it.end_ms);
                    continue;
                }
            }
            out.push(SubEntry {
                start_ms: it.start_ms,
                end_ms: it.end_ms,
                text: t,
            });
        }
        out
    }

    pub fn merge_splits(items: &[SubEntry], max_gap_ms: i64, same_threshold: f64) -> Vec<SubEntry> {
        let mut sorted: Vec<SubEntry> = items
            .iter()
            .filter(|e| !e.text.trim().is_empty())
            .cloned()
            .collect();
        sorted.sort_by_key(|e| e.start_ms);

        let mut out: Vec<SubEntry> = Vec::with_capacity(sorted.len());
        let mut keys: Vec<String> = Vec::with_capacity(sorted.len());
        let mut longest: Vec<i64> = Vec::with_capacity(sorted.len());

        for cur in sorted {
            let key = Self::match_key(&cur.text);
            if let (Some(last), Some(last_key), Some(last_dur)) =
                (out.last_mut(), keys.last_mut(), longest.last_mut())
            {
                let gap = cur.start_ms - last.end_ms;
                if gap >= -max_gap_ms
                    && gap <= max_gap_ms
                    && !key.is_empty()
                    && (key == *last_key || SequenceMatcher::ratio(last_key, &key) >= same_threshold)
                {
                    let dur = cur.end_ms - cur.start_ms;
                    let keep_cur = dur > *last_dur;
                    last.end_ms = last.end_ms.max(cur.end_ms);
                    if keep_cur {
                        last.text = cur.text;
                        *last_key = key;
                        *last_dur = dur;
                    }
                    continue;
                }
            }
            let dur = cur.end_ms - cur.start_ms;
            out.push(cur);
            keys.push(key);
            longest.push(dur);
        }
        out
    }

    pub fn no_merge(items: &[SubEntry]) -> Vec<SubEntry> {
        let mut out: Vec<SubEntry> = items
            .iter()
            .filter(|e| !e.text.trim().is_empty())
            .cloned()
            .collect();
        out.sort_by_key(|e| e.start_ms);
        out
    }

    pub fn match_key(text: &str) -> String {
        let mut out = String::with_capacity(text.len());
        for c in text.chars() {
            if ArabicText::is_tashkeel(c) || c == 'ـ' {
                continue;
            }
            if c.is_alphanumeric() {
                for lc in c.to_lowercase() {
                    out.push(lc);
                }
            }
        }
        out
    }
}

pub struct Srt;

impl Srt {
    pub const BOM: &'static str = "\u{FEFF}";

    pub fn build(entries: &[SubEntry], bom: bool, crlf: bool, rtl: RtlMode) -> String {
        let nl = if crlf { "\r\n" } else { "\n" };
        let raw_texts: Vec<String> = entries.iter().map(|e| e.text.clone()).collect();
        let texts = Rtl::for_subtitle(&raw_texts, rtl);
        let mut out = String::with_capacity(entries.len() * 64);
        if bom {
            out.push_str(Self::BOM);
        }
        for (i, e) in entries.iter().enumerate() {
            out.push_str(&(i + 1).to_string());
            out.push_str(nl);
            out.push_str(&Timestamps::srt(e.start_ms));
            out.push_str(" --> ");
            out.push_str(&Timestamps::srt(e.end_ms));
            out.push_str(nl);
            if crlf {
                out.push_str(&texts[i].replace('\n', "\r\n"));
            } else {
                out.push_str(&texts[i]);
            }
            out.push_str(nl);
            out.push_str(nl);
        }
        out
    }
}

pub struct SrtRead;

impl SrtRead {
    pub fn parse(text: &str) -> Vec<SubEntry> {
        let stripped = text.strip_prefix('\u{FEFF}').unwrap_or(text);
        let lines: Vec<&str> = stripped.split('\n').map(|l| l.trim_end_matches('\r')).collect();
        let mut out = Vec::new();
        let mut i = 0;
        while i < lines.len() {
            let Some((start, end)) = Self::parse_time_line(lines[i]) else {
                i += 1;
                continue;
            };
            i += 1;
            let mut body = Vec::new();
            while i < lines.len() && !lines[i].trim().is_empty() {
                if i + 1 < lines.len()
                    && lines[i].trim().chars().all(|c| c.is_ascii_digit())
                    && Self::parse_time_line(lines[i + 1]).is_some()
                {
                    break;
                }
                body.push(lines[i].trim_end());
                i += 1;
            }
            out.push(SubEntry {
                start_ms: start,
                end_ms: end.max(start),
                text: body.join("\n"),
            });
        }
        out
    }

    fn parse_time_line(line: &str) -> Option<(i64, i64)> {
        let (a, b) = line.split_once("-->")?;
        let start = Self::parse_ts(a.trim())?;
        let end_tok = b.trim().split_whitespace().next()?;
        let end = Self::parse_ts(end_tok)?;
        Some((start, end))
    }

    fn parse_ts(tok: &str) -> Option<i64> {
        let mut parts = tok.split(':');
        let h: i64 = parts.next()?.parse().ok()?;
        let m: i64 = parts.next()?.parse().ok()?;
        let sec_ms = parts.next()?;
        let (s_str, f_str) = sec_ms.split_once(',').or_else(|| sec_ms.split_once('.'))?;
        let s: i64 = s_str.parse().ok()?;
        let frac: i64 = match f_str.len() {
            1 => f_str.parse::<i64>().ok()? * 100,
            2 => f_str.parse::<i64>().ok()? * 10,
            _ => f_str[..3].parse::<i64>().ok()?,
        };
        Some(((h * 60 + m) * 60 + s) * 1000 + frac)
    }
}
