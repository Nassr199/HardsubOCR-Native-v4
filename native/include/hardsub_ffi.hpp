#pragma once

#include "media_decoder.hpp"
#include "vk_engine.hpp"
#include "android_bridge.hpp"
#include "rust/cxx.h"

#include <memory>

namespace hardsub::ffi {

struct VideoMeta;
struct RoiSpec;
struct ClassifyParams;
struct LettersParams;
struct GlyphBox;
struct FrameGpuOutput;

class ZeroCopyPipeline {
public:
    ZeroCopyPipeline();
    ~ZeroCopyPipeline();

    bool init();

    rust::String device_info() const;
    rust::String last_error() const;
    bool is_software_gpu() const;

    VideoMeta open_video_fd(int32_t fd, int64_t offset, int64_t length, int64_t start_us);

    FrameGpuOutput decode_and_process_next(
        RoiSpec roi,
        bool run_classify,
        ClassifyParams c_params,
        bool run_letters,
        LettersParams l_params
    );

    rust::Vec<uint8_t> classify_host_luma(
        rust::Slice<const uint8_t> luma,
        int32_t w,
        int32_t h,
        ClassifyParams c_params
    );

    void close_video();

private:
    VkEngine vk_;
    MediaDecoder decoder_;
    std::string last_error_;
};

std::unique_ptr<ZeroCopyPipeline> create_pipeline();

bool android_request_open_video_document();
int32_t android_poll_opened_fd();
bool android_start_foreground_service(rust::Str title, rust::Str text);
void android_update_foreground_progress(rust::Str title, rust::Str text, int32_t percent, bool indeterminate);
void android_stop_foreground_service(rust::Str done_title, rust::Str done_text);

} // namespace hardsub::ffi
