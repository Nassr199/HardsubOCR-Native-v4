use crate::arabic_text::ArabicText;
use rayon::prelude::*;

#[derive(Debug, Clone)]
pub struct ConsensusOutcome {
    pub text: String,
    pub readings: usize,
    pub agreed: bool,
    pub texts: Vec<String>,
}

pub struct AiConsensus;

impl AiConsensus {
    pub fn key(text: &str) -> String {
        text.lines()
            .map(|line| {
                let cleaned: String = line
                    .chars()
                    .filter(|&c| !ArabicText::is_tashkeel(c) && c != 'ـ')
                    .collect();
                cleaned.split_whitespace().collect::<Vec<_>>().join(" ")
            })
            .filter(|l| !l.is_empty())
            .collect::<Vec<_>>()
            .join("\n")
    }

    pub fn distance(a: &str, b: &str) -> usize {
        if a == b {
            return 0;
        }
        let ca: Vec<char> = a.chars().collect();
        let cb: Vec<char> = b.chars().collect();
        let mut prev: Vec<usize> = (0..=cb.len()).collect();
        let mut cur = vec![0usize; cb.len() + 1];
        for (i, &ac) in ca.iter().enumerate() {
            cur[0] = i + 1;
            for (j, &bc) in cb.iter().enumerate() {
                let cost = usize::from(ac != bc);
                cur[j + 1] = (prev[j + 1] + 1).min(cur[j] + 1).min(prev[j] + cost);
            }
            std::mem::swap(&mut prev, &mut cur);
        }
        prev[cb.len()]
    }

    pub fn pick(texts: &[String]) -> String {
        if texts.is_empty() {
            return String::new();
        }
        if texts.len() == 1 {
            return texts[0].clone();
        }
        let keys: Vec<String> = texts.iter().map(|t| Self::key(t)).collect();
        for i in 0..texts.len() {
            for j in (i + 1)..texts.len() {
                if keys[i] == keys[j] {
                    return texts[i].clone();
                }
            }
        }
        let best_idx = (0..texts.len())
            .min_by_key(|&i| {
                (0..texts.len())
                    .filter(|&j| j != i)
                    .map(|j| Self::distance(&keys[i], &keys[j]))
                    .sum::<usize>()
            })
            .unwrap_or(0);
        texts[best_idx].clone()
    }

    /// Parallel multi-view consensus across CPU cores using `rayon`.
    pub fn resolve_parallel<T, F>(views: &[T], read_fn: F) -> Option<ConsensusOutcome>
    where
        T: Sync,
        F: Fn(&T) -> Result<String, String> + Sync,
    {
        if views.is_empty() {
            return None;
        }
        if views.len() == 1 {
            let text = read_fn(&views[0]).ok()?;
            return Some(ConsensusOutcome {
                text,
                readings: 1,
                agreed: true,
                texts: Vec::new(),
            });
        }
        let first_two: Vec<Result<String, String>> = views[..2].par_iter().map(&read_fn).collect();
        let mut ok: Vec<String> = first_two.into_iter().filter_map(Result::ok).collect();
        if ok.len() == 2 && Self::key(&ok[0]) == Self::key(&ok[1]) {
            return Some(ConsensusOutcome {
                text: ok[0].clone(),
                readings: 2,
                agreed: true,
                texts: ok,
            });
        }
        if views.len() >= 3 {
            if let Ok(t3) = read_fn(&views[2]) {
                ok.push(t3);
            }
        }
        if ok.is_empty() {
            return None;
        }
        Some(ConsensusOutcome {
            text: Self::pick(&ok),
            readings: views.len().min(3),
            agreed: false,
            texts: ok,
        })
    }
}
