#pragma once

#include <cstdint>
#include <string>

#if defined(__ANDROID__)
#include <android/hardware_buffer.h>
#include <media/NdkImage.h>
#include <media/NdkImageReader.h>
#include <media/NdkMediaCodec.h>
#include <media/NdkMediaExtractor.h>
#endif

namespace hardsub {

struct DecodedVideoInfo {
    int64_t duration_us = 0;
    int32_t width = 0;
    int32_t height = 0;
    int32_t rotation = 0;
    float frame_rate = 0.0f;
    bool hardware_codec = false;
    std::string mime;
};

class AcquiredFrame {
public:
    AcquiredFrame() = default;
    ~AcquiredFrame();

    AcquiredFrame(const AcquiredFrame&) = delete;
    AcquiredFrame& operator=(const AcquiredFrame&) = delete;
    AcquiredFrame(AcquiredFrame&& other) noexcept;
    AcquiredFrame& operator=(AcquiredFrame&& other) noexcept;

#if defined(__ANDROID__)
    void reset(AImage* img, AHardwareBuffer* ahb, int fence_fd, int64_t pts_us);
    AHardwareBuffer* hardware_buffer() const noexcept { return ahb_; }
#endif
    int take_acquire_fence_fd() noexcept;
    int64_t pts_us() const noexcept { return pts_us_; }
    bool valid() const noexcept { return valid_; }
    void release() noexcept;

private:
#if defined(__ANDROID__)
    AImage* image_ = nullptr;
    AHardwareBuffer* ahb_ = nullptr;
#endif
    int fence_fd_ = -1;
    int64_t pts_us_ = -1;
    bool valid_ = false;
};

class MediaDecoder {
public:
    MediaDecoder() = default;
    ~MediaDecoder();

    MediaDecoder(const MediaDecoder&) = delete;
    MediaDecoder& operator=(const MediaDecoder&) = delete;

    bool open_fd(int fd, int64_t offset, int64_t length, int64_t start_us, DecodedVideoInfo& out_info);
    bool decode_next_frame(AcquiredFrame& out_frame, bool& out_eos);
    void close();

    const std::string& last_error() const noexcept { return last_error_; }
    const DecodedVideoInfo& info() const noexcept { return info_; }

private:
    bool configure_codec(bool force_software);

#if defined(__ANDROID__)
    AMediaExtractor* extractor_ = nullptr;
    AMediaCodec* codec_ = nullptr;
    AImageReader* reader_ = nullptr;
    ANativeWindow* window_ = nullptr;
    AMediaFormat* track_format_ = nullptr;
#endif
    DecodedVideoInfo info_{};
    bool input_eos_ = false;
    bool output_eos_ = false;
    int idle_spins_ = 0;
    std::string last_error_;
};

} // namespace hardsub
