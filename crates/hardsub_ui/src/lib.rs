use hardsub_core::ffi::ffi as native_ffi;
use hardsub_core::{
    LumaGrid, RtlMode, ScanMask, ScanParams, Srt, SubEdit, SubEntry, SubLang, SubStyle, Timestamps,
};
use slint::{ModelRc, SharedString, VecModel};
use std::cell::RefCell;
use std::rc::Rc;

slint::include_modules!();

fn sync_editor_model(ui: &MainWindow, cues: &[SubEntry]) {
    let items: Vec<SubtitleItem> = cues
        .iter()
        .enumerate()
        .map(|(i, e)| {
            let flags = SubEdit::flags(cues, i, true);
            let flag_label = flags
                .first()
                .map(|f| f.label_ar())
                .unwrap_or("");
            SubtitleItem {
                index: i as i32,
                start_str: SharedString::from(Timestamps::srt(e.start_ms)),
                end_str: SharedString::from(Timestamps::srt(e.end_ms)),
                text: SharedString::from(e.text.as_str()),
                flag_label: SharedString::from(flag_label),
            }
        })
        .collect();
    ui.set_subtitles(ModelRc::new(VecModel::from(items)));
}

pub fn run_app() -> Result<(), slint::PlatformError> {
    let ui = MainWindow::new()?;
    let pipeline = Rc::new(RefCell::new(native_ffi::create_pipeline()));
    let cues = Rc::new(RefCell::new(Vec::<SubEntry>::new()));

    {
        let p = pipeline.borrow();
        let dev = p.device_info();
        if !dev.is_empty() {
            let first_line = dev.lines().next().unwrap_or("Vulkan Zero-Copy");
            ui.set_gpu_summary(SharedString::from(first_line));
        }
    }

    // SAF Video Picker
    ui.on_pick_video(|| {
        let _ = native_ffi::android_request_open_video_document();
    });

    // GPU Self-Test (Bit-Exact CPU vs Vulkan Parity on 1280x200 frame)
    {
        let ui_weak = ui.as_weak();
        let pipe = Rc::clone(&pipeline);
        ui.on_run_gpu_self_test(move || {
            let Some(ui) = ui_weak.upgrade() else { return };
            let (w, h) = (1280usize, 200usize);
            let mut luma = vec![0u8; w * h];
            let mut r: u64 = 12345;
            for px in &mut luma {
                r = r.wrapping_mul(1103515245).wrapping_add(12345) & 0xFFFF_FFFF;
                *px = (40 + ((r >> 8) % 120)) as u8;
            }
            let grid = LumaGrid { width: w, height: h, data: luma };
            let params = ScanParams::preset(SubLang::Arabic, SubStyle::Light);
            let cpu = ScanMask::classify(&grid, &params);
            let c_prm = native_ffi::ClassifyParams {
                ridge_radius: params.ridge_radius,
                bright_high: params.bright_high,
                contrast_high: params.contrast_high,
                bright_low: params.bright_low,
                contrast_low: params.contrast_low,
                invert: 0,
                min_radius: params.radius,
            };
            let mut p = pipe.borrow_mut();
            let gpu = p.pin_mut().classify_host_luma(&grid.data, w as i32, h as i32, c_prm);
            let msg = if gpu.len() == cpu.len() && gpu == cpu {
                format!("✔ Vulkan مطابق للمعالج المركزي بكسلًا بكسل ({} بكسل)\n{}", w * h, p.device_info())
            } else {
                format!("✖ تعذر مطابقة Vulkan: {}", p.last_error())
            };
            ui.set_gpu_selftest_log(SharedString::from(msg));
        });
    }

    // Subtitle Editor Operations
    {
        let ui_weak = ui.as_weak();
        let cues_ref = Rc::clone(&cues);
        ui.on_update_cue_text(move |idx, text| {
            if idx < 0 { return; }
            let mut list = cues_ref.borrow_mut();
            *list = SubEdit::retext(&list, idx as usize, text.to_string());
            if let Some(ui) = ui_weak.upgrade() { sync_editor_model(&ui, &list); }
        });
    }
    {
        let ui_weak = ui.as_weak();
        let cues_ref = Rc::clone(&cues);
        ui.on_merge_next_cue(move |idx| {
            if idx < 0 { return; }
            let mut list = cues_ref.borrow_mut();
            *list = SubEdit::merge_next(&list, idx as usize);
            if let Some(ui) = ui_weak.upgrade() { sync_editor_model(&ui, &list); }
        });
    }
    {
        let ui_weak = ui.as_weak();
        let cues_ref = Rc::clone(&cues);
        ui.on_split_cue(move |idx| {
            if idx < 0 { return; }
            let mut list = cues_ref.borrow_mut();
            *list = SubEdit::split(&list, idx as usize, None);
            if let Some(ui) = ui_weak.upgrade() { sync_editor_model(&ui, &list); }
        });
    }
    {
        let ui_weak = ui.as_weak();
        let cues_ref = Rc::clone(&cues);
        ui.on_delete_cue(move |idx| {
            if idx < 0 { return; }
            let mut list = cues_ref.borrow_mut();
            *list = SubEdit::delete(&list, idx as usize);
            if let Some(ui) = ui_weak.upgrade() { sync_editor_model(&ui, &list); }
        });
    }
    {
        let ui_weak = ui.as_weak();
        let cues_ref = Rc::clone(&cues);
        ui.on_export_srt(move || {
            let Some(ui) = ui_weak.upgrade() else { return };
            let rtl = if ui.get_rtl_unicode_embed() { RtlMode::Unicode } else { RtlMode::None };
            let srt_content = Srt::build(&cues_ref.borrow(), true, false, rtl);
            log::info!("Exported SRT ({} bytes)", srt_content.len());
        });
    }

    ui.run()
}

#[cfg(target_os = "android")]
#[no_mangle]
fn android_main(app: android_activity::AndroidApp) {
    android_logger::init_once(
        android_logger::Config::default().with_max_level(log::LevelFilter::Info),
    );
    slint::android::init(app).expect("Failed to initialize Slint Android backend");
    let _ = run_app();
}
