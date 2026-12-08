use unicode_bidi::BidiInfo;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RtlMode {
    None,
    Unicode,
    Reverse,
}

pub struct Rtl;

impl Rtl {
    pub const RLE: char = '\u{202B}';
    pub const PDF: char = '\u{202C}';
    pub const EDGE: &'static str = "-— !?.…\"،,():;[]+~*/<>&^%$#\\|'";

    const CONTROL: [char; 12] = [
        '\u{200E}', '\u{200F}', '\u{202A}', '\u{202B}', '\u{202C}', '\u{202D}',
        '\u{202E}', '\u{2060}', '\u{2066}', '\u{2067}', '\u{2068}', '\u{2069}',
    ];

    #[inline]
    pub fn is_rtl_letter(c: char) -> bool {
        if !c.is_alphabetic() {
            return false;
        }
        let u = c as u32;
        (0x05D0..=0x05F2).contains(&u)
            || (0x0620..=0x06FF).contains(&u)
            || (0x0750..=0x077F).contains(&u)
            || (0x08A0..=0x08FF).contains(&u)
            || (0xFB1D..=0xFDFF).contains(&u)
            || (0xFE70..=0xFEFC).contains(&u)
    }

    #[inline]
    pub fn has_rtl_letter(s: &str) -> bool {
        s.chars().any(Self::is_rtl_letter)
    }

    /// Reorders visual line using `unicode-bidi` for native Slint/HarfBuzz rendering preview.
    pub fn visual_reorder_line(line: &str) -> String {
        let bidi = BidiInfo::new(line, Some(unicode_bidi::Level::rtl()));
        if bidi.paragraphs.is_empty() {
            return line.to_string();
        }
        let para = &bidi.paragraphs[0];
        bidi.reorder_line(para, para.range.clone()).into_owned()
    }

    /// Shapes Arabic text with `rustybuzz` given raw TTF/OTF font bytes (e.g. Thmanyah Sans)
    /// and returns shaped glyph count + total advance width for layout metrics.
    pub fn shape_arabic_metrics(font_data: &[u8], text: &str) -> Option<(usize, i32)> {
        let face = rustybuzz::Face::from_slice(font_data, 0)?;
        let mut buffer = rustybuzz::UnicodeBuffer::new();
        buffer.push_str(text);
        buffer.set_direction(rustybuzz::Direction::RightToLeft);
        let output = rustybuzz::shape(&face, &[], buffer);
        let count = output.len();
        let advance: i32 = output.glyph_positions().iter().map(|p| p.x_advance).sum();
        Some((count, advance))
    }

    pub fn reverse_start_end(s: &str) -> String {
        let mut out = String::with_capacity(s.len() + 8);
        for line in s.split('\n').map(|l| l.trim_end_matches('\r')) {
            let mut s2 = line;
            let mut pre_tags = String::new();
            while s2.starts_with("{\\") {
                if let Some(end) = s2.find('}') {
                    pre_tags.push_str(&s2[..=end]);
                    s2 = &s2[end + 1..];
                } else {
                    break;
                }
            }
            let mut post_tags = String::new();
            for _ in 0..10 {
                if s2.starts_with("♪ ") || s2.starts_with("♫ ") {
                    let take = s2.chars().next().unwrap().len_utf8() + 1;
                    pre_tags.push_str(&s2[..take]);
                    s2 = &s2[take..];
                }
                if s2.starts_with('♪') || s2.starts_with('♫') {
                    let take = s2.chars().next().unwrap().len_utf8();
                    pre_tags.push_str(&s2[..take]);
                    s2 = &s2[take..];
                }
                if s2.starts_with("<i>") || s2.starts_with("<b>") || s2.starts_with("<u>") {
                    pre_tags.push_str(&s2[..3]);
                    s2 = &s2[3..];
                }
                if s2.starts_with("<font ") {
                    if let Some(idx) = s2.find('>') {
                        pre_tags.push_str(&s2[..=idx]);
                        s2 = &s2[idx + 1..];
                    }
                }
                if s2.ends_with(" ♪") || s2.ends_with(" ♫") {
                    let len = s2.chars().last().unwrap().len_utf8() + 1;
                    post_tags.insert_str(0, &s2[s2.len() - len..]);
                    s2 = &s2[..s2.len() - len];
                }
                if s2.ends_with('♪') || s2.ends_with('♫') {
                    let len = s2.chars().last().unwrap().len_utf8();
                    post_tags.insert_str(0, &s2[s2.len() - len..]);
                    s2 = &s2[..s2.len() - len];
                }
                if s2.ends_with("</i>") || s2.ends_with("</b>") || s2.ends_with("</u>") {
                    post_tags.insert_str(0, &s2[s2.len() - 4..]);
                    s2 = &s2[..s2.len() - 4];
                }
                if s2.ends_with("</font>") {
                    post_tags.insert_str(0, &s2[s2.len() - 7..]);
                    s2 = &s2[..s2.len() - 7];
                }
            }

            let chars: Vec<char> = s2.chars().collect();
            let mut i = 0usize;
            while i < chars.len() && Self::EDGE.contains(chars[i]) && chars[i] != '{' {
                i += 1;
            }
            let mut j = chars.len();
            while j > i && Self::EDGE.contains(chars[j - 1]) && chars[j - 1] != '}' {
                j -= 1;
            }

            let pre: String = chars[..i].iter().rev().map(|&c| Self::mirror_bracket(c)).collect();
            let mid: String = chars[i..j].iter().collect();
            let post: String = chars[j..].iter().rev().map(|&c| Self::mirror_bracket(c)).collect();

            out.push_str(&pre_tags);
            out.push_str(&post);
            out.push_str(&mid);
            out.push_str(&pre);
            out.push_str(&post_tags);
            out.push('\n');
        }
        out.trim().to_string()
    }

    #[inline]
    fn mirror_bracket(c: char) -> char {
        match c {
            '(' => ')',
            ')' => '(',
            '[' => ']',
            ']' => '[',
            _ => c,
        }
    }

    pub fn embed(input: &str) -> String {
        if input.is_empty() {
            return String::new();
        }
        let cleaned: String = input.chars().filter(|&c| c != Self::RLE && c != Self::PDF).collect();
        let mut out = String::with_capacity(cleaned.len() + 16);
        for (k, line) in cleaned.split('\n').map(|l| l.trim_end_matches('\r')).enumerate() {
            if k > 0 {
                out.push('\n');
            }
            if Self::has_assa_drawing(line) {
                out.push_str(line);
                continue;
            }
            let start = Self::text_start_after_markup(line);
            let end = Self::text_end_before_markup(line, start);
            if end <= start {
                out.push_str(line);
                continue;
            }
            out.push_str(&line[..start]);
            out.push(Self::RLE);
            out.push_str(&line[start..end]);
            out.push(Self::PDF);
            out.push_str(&line[end..]);
        }
        out
    }

    fn has_assa_drawing(line: &str) -> bool {
        let bytes = line.as_bytes();
        let mut i = 0;
        while let Some(pos) = line[i..].find('{') {
            let start = i + pos;
            let Some(rel_close) = line[start..].find('}') else { return false };
            let close = start + rel_close;
            if close >= start + 3 {
                for k in start..close - 2 {
                    if bytes[k] == b'\\'
                        && (bytes[k + 1] == b'p' || bytes[k + 1] == b'P')
                        && (b'1'..=b'9').contains(&bytes[k + 2])
                    {
                        return true;
                    }
                }
            }
            i = close + 1;
        }
        false
    }

    fn text_start_after_markup(line: &str) -> usize {
        let mut idx = 0;
        while idx < line.len() {
            let rest = &line[idx..];
            let close = if rest.starts_with('{') {
                rest.find('}')
            } else if rest.starts_with('<') {
                rest.find('>')
            } else {
                None
            };
            match close {
                Some(c) => idx += c + 1,
                None => break,
            }
        }
        idx
    }

    fn text_end_before_markup(line: &str, start: usize) -> usize {
        let mut idx = line.len();
        while idx > start {
            let slice = &line[start..idx];
            let open = if slice.ends_with('}') {
                slice.rfind('{')
            } else if slice.ends_with('>') {
                slice.rfind('<')
            } else {
                None
            };
            match open {
                Some(o) => idx = start + o,
                None => break,
            }
        }
        idx
    }

    pub fn remove_control(input: &str) -> String {
        let mut out = String::with_capacity(input.len());
        for c in input.chars() {
            if Self::CONTROL.contains(&c) {
                continue;
            }
            if c == '\u{00A0}' {
                out.push(' ');
            } else {
                out.push(c);
            }
        }
        out
    }

    pub fn apply(text: &str, mode: RtlMode) -> String {
        match mode {
            RtlMode::None => text.to_string(),
            RtlMode::Unicode => Self::embed(text),
            RtlMode::Reverse => Self::reverse_start_end(text),
        }
    }

    pub fn for_subtitle(texts: &[String], mode: RtlMode) -> Vec<String> {
        if mode == RtlMode::None || !texts.iter().any(|t| Self::has_rtl_letter(t)) {
            return texts.to_vec();
        }
        texts.iter().map(|t| Self::apply(t, mode)).collect()
    }

    pub fn looks_reversed(texts: &[String]) -> bool {
        let mut reversed = 0usize;
        let mut plain = 0usize;
        const ENDS: &str = ".!?…";
        for t in texts {
            let cleaned = Self::remove_control(t);
            for raw in cleaned.lines() {
                let l = raw.trim();
                if l.chars().count() < 2 || !Self::has_rtl_letter(l) {
                    continue;
                }
                let first = l.chars().next().unwrap();
                let last = l.chars().last().unwrap();
                if ENDS.contains(first) && (last.is_alphanumeric() || last == '-' || last == '"') {
                    reversed += 1;
                }
                if ENDS.contains(last) && (first.is_alphanumeric() || first == '-' || first == '"') {
                    plain += 1;
                }
            }
        }
        reversed >= 3 && reversed > plain
    }
}
