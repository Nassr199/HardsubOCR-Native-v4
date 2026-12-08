use crate::sequence_matcher::SequenceMatcher;

pub struct ArabicText;

impl ArabicText {
    const PUNCT_NO_SPACE_BEFORE: &'static str = "،؛,.!?؟:";

    #[inline]
    pub fn is_tashkeel(c: char) -> bool {
        let u = c as u32;
        (0x064B..=0x065F).contains(&u) || u == 0x0670
    }

    #[inline]
    pub fn is_arabic_letter(c: char) -> bool {
        let u = c as u32;
        if u == 0x0640 {
            return false; // tatweel
        }
        (0x0621..=0x064A).contains(&u)
            || u == 0x0671
            || (0x066E..=0x06D3).contains(&u)
            || (0x06FA..=0x06FF).contains(&u)
            || (0x0750..=0x077F).contains(&u)
            || (((0xFB50..=0xFDFF).contains(&u) || (0xFE70..=0xFEFC).contains(&u)) && c.is_alphabetic())
    }

    #[inline]
    pub fn arabic_letter_count(s: &str) -> usize {
        s.chars().filter(|&c| Self::is_arabic_letter(c)).count()
    }

    /// Strips tashkeel + tatweel, collapses whitespace and BiDi marks, removes space before punctuation.
    pub fn norm_text(src: &str) -> String {
        let mut collapsed = String::with_capacity(src.len());
        let mut in_ws = false;
        for c in src.chars() {
            if Self::is_tashkeel(c) || c == 'ـ' {
                continue;
            }
            if c.is_whitespace() || c == '\u{200F}' || c == '\u{200E}' {
                if !in_ws {
                    collapsed.push(' ');
                    in_ws = true;
                }
            } else {
                collapsed.push(c);
                in_ws = false;
            }
        }
        let trimmed = collapsed.trim();
        let chars: Vec<char> = trimmed.chars().collect();
        let mut out = String::with_capacity(trimmed.len());
        let mut i = 0;
        while i < chars.len() {
            if chars[i].is_whitespace() {
                let mut j = i;
                while j < chars.len() && chars[j].is_whitespace() {
                    j += 1;
                }
                if j < chars.len() && Self::PUNCT_NO_SPACE_BEFORE.contains(chars[j]) {
                    i = j;
                    continue;
                }
                out.push(' ');
                i = j;
                continue;
            }
            out.push(chars[i]);
            i += 1;
        }
        out.trim().to_string()
    }

    pub fn similarity_pro(a: &str, b: &str) -> f64 {
        let x: String = Self::norm_text(a).chars().filter(|&c| c != ' ').collect();
        let y: String = Self::norm_text(b).chars().filter(|&c| c != ' ').collect();
        if x.is_empty() || y.is_empty() {
            return 0.0;
        }
        SequenceMatcher::ratio(&x, &y)
    }

    pub fn similarity_strict(a: &str, b: &str) -> f64 {
        let x: String = a.chars().filter(|c| !c.is_whitespace()).collect();
        let y: String = b.chars().filter(|c| !c.is_whitespace()).collect();
        if x.is_empty() || y.is_empty() {
            return 0.0;
        }
        SequenceMatcher::ratio(&x, &y)
    }

    /// Unified comparison key for Arabic voting & deduplication.
    pub fn canonical_key(t: &str) -> String {
        let mut out = String::with_capacity(t.len());
        for c in t.chars() {
            if Self::is_tashkeel(c) || c == 'ـ' {
                continue;
            }
            if !c.is_alphanumeric() {
                continue;
            }
            let mapped = match c {
                'أ' | 'إ' | 'آ' | 'ٱ' => 'ا',
                'ى' | 'ئ' => 'ي',
                'ة' => 'ه',
                'ؤ' => 'و',
                other => other.to_lowercase().next().unwrap_or(other),
            };
            out.push(mapped);
        }
        out
    }
}
