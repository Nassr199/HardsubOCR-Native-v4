use crate::ai_consensus::AiConsensus;
use crate::arabic_text::ArabicText;
use crate::sequence_matcher::SequenceMatcher;
use std::collections::HashMap;

#[derive(Debug, Clone, Copy)]
pub struct BackLink {
    pub n: usize,
    pub twin: bool,
}

#[derive(Debug, Clone)]
pub struct ChainPiece {
    pub start_us: i64,
    pub end_us: i64,
    pub text: Option<String>,
    pub linked: bool,
    pub twin: bool,
    pub back: Vec<BackLink>,
}

#[derive(Debug, Clone)]
pub struct ChainLine {
    pub from: usize,
    pub to: usize,
    pub text: String,
    pub readings: Vec<String>,
}

pub struct LineChains;

impl LineChains {
    const LOOK_US: i64 = 2_000_000;

    pub fn lines(pieces: &[ChainPiece]) -> Vec<ChainLine> {
        let mut out = Vec::new();
        let mut k = 0usize;
        let mut free = 0usize;

        while k < pieces.len() {
            if pieces[k].text.as_deref().map(str::trim).unwrap_or("").is_empty() {
                k += 1;
                continue;
            }
            let mut members = vec![k];
            let mut last = k;
            let mut reach = k;
            let mut j = k + 1;

            while j < pieces.len() && pieces[j].start_us - pieces[reach].end_us <= Self::LOOK_US {
                if let Some(twin) = Self::link_into(pieces, j, k, reach) {
                    let t = pieces[j].text.as_deref().unwrap_or("");
                    if t.trim().is_empty() {
                        reach = j;
                    } else if members.iter().any(|&m| {
                        Self::alike(pieces[m].text.as_deref().unwrap_or(""), t, twin)
                    }) {
                        members.push(j);
                        last = j;
                        reach = j;
                    }
                }
                j += 1;
            }

            let mut first = k;
            while first > free
                && pieces[first].twin
                && pieces[first - 1].text.as_deref().map(str::trim).unwrap_or("").is_empty()
            {
                first -= 1;
            }
            while last + 1 < pieces.len()
                && pieces[last + 1].twin
                && pieces[last + 1].text.as_deref().map(str::trim).unwrap_or("").is_empty()
            {
                last += 1;
            }

            if last > first {
                let text = Self::agreed(pieces, &members);
                let readings = members
                    .iter()
                    .filter_map(|&m| pieces[m].text.clone())
                    .collect();
                out.push(ChainLine { from: first, to: last, text, readings });
            }
            k = last + 1;
            free = k;
        }
        out
    }

    fn link_into(pieces: &[ChainPiece], j: usize, lo: usize, hi: usize) -> Option<bool> {
        let p = &pieces[j];
        if p.linked && j > 0 && (lo..=hi).contains(&(j - 1)) {
            return Some(p.twin);
        }
        p.back
            .iter()
            .filter(|b| j >= b.n && (lo..=hi).contains(&(j - b.n)))
            .min_by_key(|b| b.n)
            .map(|b| b.twin)
    }

    pub fn alike(a: &str, b: &str, twin: bool) -> bool {
        let la = a.trim().lines().filter(|l| !l.trim().is_empty()).count();
        let lb = b.trim().lines().filter(|l| !l.trim().is_empty()).count();
        if la != lb {
            return false;
        }
        let ka = ArabicText::canonical_key(a);
        let kb = ArabicText::canonical_key(b);
        if ka.is_empty() || kb.is_empty() {
            return false;
        }
        if ka == kb {
            return true;
        }
        let ca = ka.chars().count();
        let cb = kb.chars().count();
        if ca.min(cb) <= 6 {
            if ca.abs_diff(cb) == 1 {
                return AiConsensus::distance(&ka, &kb) == 1;
            }
            return twin && ca == cb && AiConsensus::distance(&ka, &kb) == 1;
        }
        SequenceMatcher::ratio(&ka, &kb) >= 0.8
    }

    fn agreed(pieces: &[ChainPiece], members: &[usize]) -> String {
        let mut time: HashMap<String, i64> = HashMap::new();
        for &m in members {
            let txt = pieces[m].text.as_deref().unwrap_or("");
            let key = ArabicText::canonical_key(txt);
            let dur = (pieces[m].end_us - pieces[m].start_us).max(1);
            *time.entry(key).or_insert(0) += dur;
        }
        let best_key = time
            .into_iter()
            .max_by_key(|&(_, v)| v)
            .map(|(k, _)| k)
            .unwrap_or_default();

        members
            .iter()
            .copied()
            .filter(|&m| ArabicText::canonical_key(pieces[m].text.as_deref().unwrap_or("")) == best_key)
            .max_by_key(|&m| pieces[m].end_us - pieces[m].start_us)
            .and_then(|m| pieces[m].text.clone())
            .unwrap_or_default()
    }
}
