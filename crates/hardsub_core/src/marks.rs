use crate::arabic_text::ArabicText;
use std::collections::{HashMap, HashSet};

#[derive(Debug, Clone)]
pub struct WordBox {
    pub text: String,
    pub x0: i32,
    pub y0: i32,
    pub x1: i32,
    pub y1: i32,
}

impl WordBox {
    #[inline]
    pub fn h(&self) -> i32 { (self.y1 - self.y0).max(1) }
    #[inline]
    pub fn cy(&self) -> i32 { (self.y0 + self.y1) / 2 }
}

#[derive(Debug, Clone)]
pub struct FoundMark {
    pub mark: String,
    pub x0: i32,
    pub x1: i32,
    pub cy: i32,
}

#[derive(Debug, Clone)]
struct Row {
    words: Vec<WordBox>,
    y0: i32,
    y1: i32,
    h: i32,
    cy: i32,
}

pub struct Marks;

impl Marks {
    const MARK_CHARS: &'static str = ".…!؟?،,:؛\"«»“”'–—-";

    pub fn mark_only(t: &str) -> bool {
        !t.trim().is_empty() && t.chars().all(|c| Self::MARK_CHARS.contains(c) || c == ' ')
    }

    /// Identifies `!` (bar + dot below) or `.` / `..` / `...` (dots at baseline) from uncovered glyph boxes.
    pub fn classify_ink_shape(group: &[[i32; 4]], row_y0: i32, row_h: i32) -> Option<String> {
        let h = row_h.max(1);
        let is_dot = |b: &[i32; 4]| -> bool {
            let w = b[2] - b[0];
            let ht = b[3] - b[1];
            w >= h / 16 && w <= h * 3 / 10 && ht >= h / 16 && ht <= h * 3 / 10 && w * 5 >= ht * 2 && ht * 5 >= w * 2
        };
        let is_bar = |b: &[i32; 4]| -> bool {
            let w = b[2] - b[0];
            let ht = b[3] - b[1];
            ht >= h * 45 / 100 && w <= h * 3 / 10 && ht >= w * 5 / 2
        };

        if group.len() == 2 {
            if let Some((bi, bar)) = group.iter().enumerate().find(|(_, b)| is_bar(b)) {
                let other = &group[1 - bi];
                if is_dot(other)
                    && other[1] >= bar[3] - h / 10
                    && other[0] < bar[2] + h / 10
                    && other[2] > bar[0] - h / 10
                {
                    return Some("!".to_string());
                }
            }
        }
        if (1..=3).contains(&group.len())
            && group.iter().all(|b| is_dot(b) && (b[1] + b[3]) / 2 >= row_y0 + h / 2)
        {
            return Some(".".repeat(group.len()));
        }
        None
    }

    pub fn insert(text: &str, letters: &[WordBox], found: &[FoundMark]) -> String {
        if found.is_empty() {
            return text.to_string();
        }
        let arabic_words: Vec<WordBox> = letters
            .iter()
            .filter(|w| ArabicText::arabic_letter_count(&w.text) > 0)
            .cloned()
            .collect();
        let rows = Self::group_rows(&arabic_words);
        let mut lines: Vec<String> = text.split('\n').map(|s| s.to_string()).collect();
        if lines.len() != rows.len() {
            return text.to_string();
        }

        for (li, row) in rows.iter().enumerate() {
            let mut marks: Vec<&FoundMark> = found
                .iter()
                .filter(|f| f.cy >= row.y0 - row.h && f.cy <= row.y1 + row.h)
                .collect();
            if marks.is_empty() {
                continue;
            }
            marks.sort_by(|a, b| b.x0.cmp(&a.x0));

            let tokens: Vec<&str> = lines[li].split(' ').filter(|s| !s.is_empty()).collect();
            let word_tok: Vec<usize> = tokens
                .iter()
                .enumerate()
                .filter(|(_, t)| ArabicText::arabic_letter_count(t) > 0)
                .map(|(i, _)| i)
                .collect();

            let mut ws = row.words.clone();
            ws.sort_by(|a, b| b.x1.cmp(&a.x1));
            if word_tok.len() != ws.len() {
                continue;
            }

            let mut before: HashMap<usize, String> = HashMap::new();
            let mut after: HashMap<isize, String> = HashMap::new();
            let mut alone: HashMap<isize, String> = HashMap::new();

            for m in marks {
                let k = ws.iter().filter(|w| w.x0 >= m.x1 - row.h / 10).count();
                let right = if k > 0 { ws.get(k - 1) } else { None };
                let left = ws.get(k);
                let gap_right = right.map(|w| w.x0 - m.x1).unwrap_or(i32::MAX);
                let gap_left = left.map(|w| m.x0 - w.x1).unwrap_or(i32::MAX);
                let near = gap_right.min(gap_left);
                let far = gap_right.max(gap_left);
                let spaced = near > row.h / 5 && (far == i32::MAX || near * 5 > far * 3);

                if spaced {
                    alone.entry(k as isize - 1).or_default().push_str(&m.mark);
                } else if gap_left < gap_right {
                    before.entry(k).or_default().push_str(&m.mark);
                } else {
                    after.entry(k as isize - 1).or_default().push_str(&m.mark);
                }
            }

            let mut out: Vec<String> = Vec::with_capacity(tokens.len() + 4);
            for (ti, &tok) in tokens.iter().enumerate() {
                let Some(wi) = word_tok.iter().position(|&idx| idx == ti) else {
                    out.push(tok.to_string());
                    continue;
                };
                if wi == 0 {
                    if let Some(m) = alone.get(&-1) {
                        if !tok.starts_with(m.as_str()) {
                            out.push(m.clone());
                        }
                    }
                }
                let mut word = tok.to_string();
                if let Some(m) = before.get(&wi) {
                    if !word.starts_with(m.as_str()) {
                        word = format!("{m}{word}");
                    }
                }
                if let Some(m) = after.get(&(wi as isize)) {
                    if !word.ends_with(m.as_str()) {
                        word.push_str(m);
                    }
                }
                out.push(word);
                if let Some(m) = alone.get(&(wi as isize)) {
                    let next = tokens.get(ti + 1);
                    if next.map(|n| !n.starts_with(m.as_str())).unwrap_or(true) {
                        out.push(m.clone());
                    }
                }
            }
            lines[li] = out.join(" ");
        }
        lines.join("\n")
    }

    pub fn glue_split_alef(text: &str, letters: &[WordBox]) -> String {
        let arabic_words: Vec<WordBox> = letters
            .iter()
            .filter(|w| ArabicText::arabic_letter_count(&w.text) > 0)
            .cloned()
            .collect();
        let rows = Self::group_rows(&arabic_words);
        let mut lines: Vec<String> = text.split('\n').map(|s| s.to_string()).collect();
        if lines.len() != rows.len() {
            return text.to_string();
        }
        for (li, row) in rows.iter().enumerate() {
            let mut ws = row.words.clone();
            ws.sort_by(|a, b| b.x1.cmp(&a.x1));
            if ws.len() < 3 {
                continue;
            }
            let gaps: Vec<i32> = (0..ws.len() - 1).map(|i| ws[i].x0 - ws[i + 1].x1).collect();
            let mut sorted_gaps = gaps.clone();
            sorted_gaps.sort_unstable();
            let typical = sorted_gaps[sorted_gaps.len() / 2];

            let tokens: Vec<&str> = lines[li].split(' ').filter(|s| !s.is_empty()).collect();
            let word_tok: Vec<usize> = tokens
                .iter()
                .enumerate()
                .filter(|(_, t)| ArabicText::arabic_letter_count(t) > 0)
                .map(|(i, _)| i)
                .collect();
            if word_tok.len() != ws.len() {
                continue;
            }

            let mut join_after = HashSet::new();
            for i in 0..ws.len() - 1 {
                let t = tokens[word_tok[i]];
                let mut chs = t.chars();
                if let (Some(first), None) = (chs.next(), chs.next()) {
                    if "اأإآ".contains(first)
                        && word_tok[i + 1] == word_tok[i] + 1
                        && gaps[i] * 2 < typical
                        && gaps[i] < row.h / 6
                    {
                        join_after.insert(word_tok[i]);
                    }
                }
            }
            if join_after.is_empty() {
                continue;
            }
            let mut sb = String::new();
            for (ti, &t) in tokens.iter().enumerate() {
                if ti > 0 && !join_after.contains(&(ti - 1)) {
                    sb.push(' ');
                }
                sb.push_str(t);
            }
            lines[li] = sb;
        }
        lines.join("\n")
    }

    fn group_rows(words: &[WordBox]) -> Vec<Row> {
        let mut sorted = words.to_vec();
        sorted.sort_by_key(|w| w.cy());
        let mut groups: Vec<Vec<WordBox>> = Vec::new();
        for w in sorted {
            if let Some(last) = groups.last_mut() {
                let y0 = last.iter().map(|x| x.y0).min().unwrap();
                let y1 = last.iter().map(|x| x.y1).max().unwrap();
                if w.cy() >= y0 && w.cy() <= y1 {
                    last.push(w);
                    continue;
                }
            }
            groups.push(vec![w]);
        }
        groups
            .into_iter()
            .map(|g| {
                let y0 = g.iter().map(|x| x.y0).min().unwrap_or(0);
                let y1 = g.iter().map(|x| x.y1).max().unwrap_or(0);
                let mut hs: Vec<i32> = g.iter().map(|x| x.h()).collect();
                hs.sort_unstable();
                let h = hs[hs.len() / 2].max(1);
                Row { words: g, y0, y1, h, cy: (y0 + y1) / 2 }
            })
            .collect()
    }
}
