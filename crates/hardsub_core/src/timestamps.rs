pub struct Timestamps;

impl Timestamps {
    /// Parses VideoSubFinder filename format: `0_00_10_000__0_00_12_000.png`
    pub fn parse_vsf_name(name: &str) -> Option<(i64, i64)> {
        let stem = name.rsplit('/').next().unwrap_or(name);
        let stem = stem.split('.').next().unwrap_or(stem);
        let (left, right) = stem.split_once("__")?;
        let start = Self::parse_vsf_part(left)?;
        let end_part = right.split('_').take(4).collect::<Vec<_>>().join("_");
        let end = Self::parse_vsf_part(&end_part)?;
        Some((start, end))
    }

    fn parse_vsf_part(part: &str) -> Option<i64> {
        let mut it = part.split('_');
        let h: i64 = it.next()?.parse().ok()?;
        let m: i64 = it.next()?.parse().ok()?;
        let s: i64 = it.next()?.parse().ok()?;
        let ms: i64 = it.next()?.parse().ok()?;
        Some(h * 3_600_000 + m * 60_000 + s * 1_000 + ms)
    }

    /// Formats milliseconds into `HH:MM:SS,mmm`.
    pub fn srt(ms: i64) -> String {
        let t = ms.max(0);
        let h = t / 3_600_000;
        let m = (t % 3_600_000) / 60_000;
        let s = (t % 60_000) / 1_000;
        let milli = t % 1_000;
        format!("{h:02}:{m:02}:{s:02},{milli:03}")
    }

    pub fn vsf_part(ms: i64) -> String {
        let t = ms.max(0);
        let h = t / 3_600_000;
        let m = (t % 3_600_000) / 60_000;
        let s = (t % 60_000) / 1_000;
        let milli = t % 1_000;
        format!("{h}_{m:02}_{s:02}_{milli:03}")
    }

    pub fn vsf_name(start_ms: i64, end_ms: i64, ext: &str) -> String {
        format!("{}__{}.{}", Self::vsf_part(start_ms), Self::vsf_part(end_ms), ext)
    }

    pub fn human(seconds: f64) -> String {
        if !seconds.is_finite() || seconds < 0.0 {
            return "—".to_string();
        }
        if seconds < 60.0 {
            return format!("{seconds:.1} ث");
        }
        let total = seconds as i64;
        let h = total / 3600;
        let m = (total % 3600) / 60;
        let s = total % 60;
        if h > 0 {
            format!("{h} س {m:02} د")
        } else {
            format!("{m} د {s:02} ث")
        }
    }
}
