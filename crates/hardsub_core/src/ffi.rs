#[cxx::bridge(namespace = "hardsub::ffi")]
pub mod ffi {
    #[derive(Debug, Clone, Copy)]
    pub struct VideoMeta {
        pub duration_us: i64,
        pub width: i32,
        pub height: i32,
        pub rotation: i32,
        pub frame_rate: f32,
        pub is_hardware_codec: bool,
    }

    #[derive(Debug, Clone, Copy)]
    pub struct RoiSpec {
        pub left: f32,
        pub top: f32,
        pub right: f32,
        pub bottom: f32,
        pub step: i32,
    }

    #[derive(Debug, Clone, Copy)]
    pub struct ClassifyParams {
        pub ridge_radius: i32,
        pub bright_high: i32,
        pub contrast_high: i32,
        pub bright_low: i32,
        pub contrast_low: i32,
        pub invert: i32,
        pub min_radius: i32,
    }

    #[derive(Debug, Clone, Copy)]
    pub struct LettersParams {
        pub outline: i32,
        pub fill: i32,
        pub speck: i32,
        pub tallest: i32,
        pub largest: i32,
        pub valley: i32,
        pub valley_cap: i32,
    }

    #[derive(Debug, Clone, Copy)]
    pub struct GlyphBox {
        pub root_id: i32,
        pub min_x: i32,
        pub max_x: i32,
        pub min_y: i32,
        pub max_y: i32,
        pub pixel_count: i32,
        pub sum_luma: i32,
    }

    #[derive(Debug, Clone)]
    pub struct FrameGpuOutput {
        pub pts_us: i64,
        pub roi_w: i32,
        pub roi_h: i32,
        pub gpu_time_ns: u64,
        pub classes: Vec<u8>,
        pub glyph_boxes: Vec<GlyphBox>,
        pub ok: bool,
    }

    unsafe extern "C++" {
        include!("hardsub_ffi.hpp");

        type ZeroCopyPipeline;

        fn create_pipeline() -> UniquePtr<ZeroCopyPipeline>;
        fn device_info(self: &ZeroCopyPipeline) -> String;
        fn last_error(self: &ZeroCopyPipeline) -> String;
        fn is_software_gpu(self: &ZeroCopyPipeline) -> bool;

        fn open_video_fd(
            self: Pin<&mut ZeroCopyPipeline>,
            fd: i32,
            offset: i64,
            length: i64,
            start_us: i64,
        ) -> VideoMeta;

        fn decode_and_process_next(
            self: Pin<&mut ZeroCopyPipeline>,
            roi: RoiSpec,
            run_classify: bool,
            c_params: ClassifyParams,
            run_letters: bool,
            l_params: LettersParams,
        ) -> FrameGpuOutput;

        fn classify_host_luma(
            self: Pin<&mut ZeroCopyPipeline>,
            luma: &[u8],
            w: i32,
            h: i32,
            c_params: ClassifyParams,
        ) -> Vec<u8>;

        fn close_video(self: Pin<&mut ZeroCopyPipeline>);

        fn android_request_open_video_document() -> bool;
        fn android_poll_opened_fd() -> i32;
        fn android_start_foreground_service(title: &str, text: &str) -> bool;
        fn android_update_foreground_progress(title: &str, text: &str, percent: i32, indeterminate: bool);
        fn android_stop_foreground_service(done_title: &str, done_text: &str);
    }
}
