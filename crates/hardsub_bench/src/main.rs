use hardsub_core::{
    AiConsensus, ChainPiece, LumaGrid, Merge, Rtl, RtlMode, ScanMask, ScanParams, Srt, SrtRead,
    SubEntry, SubLang, SubStyle,
};
use serde::Deserialize;
use std::fs;
use std::path::Path;
use std::time::Instant;

#[derive(Debug, Deserialize)]
struct TruthItem {
    file: String,
    truth: String,
    #[serde(default)]
    note: String,
    #[serde(default)]
    box_rect: Option<[i32; 4]>,
}

fn verify_truth_json(path: &Path) -> (usize, usize) {
    let raw = fs::read_to_string(path).expect("Failed to read bench/images/truth.json");
    let items: Vec<TruthItem> = serde_json::from_str(&raw).expect("Invalid truth.json schema");
    let mut passed = 0usize;

    for item in &items {
        // 1. RTL Reverse round-trip invariance (doing Reverse twice must return exact text)
        let rev1 = Rtl::reverse_start_end(&item.truth);
        let rev2 = Rtl::reverse_start_end(&rev1);
        assert_eq!(
            item.truth.trim(),
            rev2.trim(),
            "RTL reverse round-trip mismatch on {}",
            item.file
        );

        // 2. SRT serialize -> parse round-trip invariance
        let entry = SubEntry {
            start_ms: 1_000,
            end_ms: 3_500,
            text: item.truth.clone(),
        };
        let srt = Srt::build(&[entry.clone()], true, false, RtlMode::None);
        let parsed = SrtRead::parse(&srt);
        assert_eq!(parsed.len(), 1);
        assert_eq!(parsed[0].text, item.truth, "SRT round-trip mismatch on {}", item.file);

        // 3. Consensus stability on identical + noisy views
        let picked = AiConsensus::pick(&[
            item.truth.clone(),
            item.truth.clone(),
            format!("{} ", item.truth),
        ]);
        assert_eq!(AiConsensus::key(&picked), AiConsensus::key(&item.truth));
        passed += 1;
    }
    (passed, items.len())
}

fn benchmark_scan_mask_cpu() {
    let (w, h) = (1280usize, 200usize);
    let mut data = vec![80u8; w * h];
    for y in 60..140 {
        for x in 200..1080 {
            if (x % 12) < 4 {
                data[y * w + x] = 240;
            } else if (x % 12) == 4 || (x % 12) == 11 {
                data[y * w + x] = 15;
            }
        }
    }
    let grid = LumaGrid { width: w, height: h, data };
    let params = ScanParams::preset(SubLang::Arabic, SubStyle::Light);

    let runs = 50;
    let t0 = Instant::now();
    let mut last_count = 0usize;
    for _ in 0..runs {
        let cls = ScanMask::classify(&grid, &params);
        let mask = ScanMask::from_classes(&cls, w, h);
        last_count = mask.count;
    }
    let ms_per_frame = t0.elapsed().as_secs_f64() * 1000.0 / runs as f64;
    println!(
        "[BENCH] ScanMask (1280x200, rayon multi-core): {:.2} ms/frame (active pixels: {})",
        ms_per_frame, last_count
    );
}

fn verify_line_chains_and_merge() {
    let pieces = vec![
        ChainPiece {
            start_us: 1_000_000,
            end_us: 2_000_000,
            text: Some("لماذا ملابسك وسخه جدا؟".into()),
            linked: false,
            twin: false,
            back: vec![],
        },
        ChainPiece {
            start_us: 2_000_000,
            end_us: 2_400_000,
            text: Some("لماذا ملابسك وسخه جدان".into()),
            linked: true,
            twin: true,
            back: vec![],
        },
        ChainPiece {
            start_us: 2_400_000,
            end_us: 3_600_000,
            text: Some("لماذا ملابسك وسخه جدا؟".into()),
            linked: true,
            twin: true,
            back: vec![],
        },
    ];
    let lines = hardsub_core::LineChains::lines(&pieces);
    assert_eq!(lines.len(), 1);
    assert_eq!(lines[0].text, "لماذا ملابسك وسخه جدا؟");

    let split_entries = vec![
        SubEntry { start_ms: 1000, end_ms: 1500, text: "حبيبي، هل أنت بخير؟".into() },
        SubEntry { start_ms: 1501, end_ms: 3500, text: "حبيبي، هل أنت بخير؟".into() },
    ];
    let merged = Merge::merge_splits(&split_entries, 10, 0.92);
    assert_eq!(merged.len(), 1);
    assert_eq!(merged[0].start_ms, 1000);
    assert_eq!(merged[0].end_ms, 3500);
}

fn main() {
    let truth_path = Path::new("bench/images/truth.json");
    let (passed, total) = verify_truth_json(truth_path);
    println!("[PASS] Ground-truth acceptance suite (truth.json): {passed}/{total} cases passed");

    verify_line_chains_and_merge();
    println!("[PASS] LineChains & Merge split-frame invariants passed");

    benchmark_scan_mask_cpu();
}
