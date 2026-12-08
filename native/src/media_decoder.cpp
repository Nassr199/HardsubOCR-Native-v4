#include "media_decoder.hpp"

#include <cstring>
#include <utility>

#if defined(__ANDROID__)
#include <unistd.h>
#endif

namespace hardsub {

AcquiredFrame::~AcquiredFrame() { release(); }

AcquiredFrame::AcquiredFrame(AcquiredFrame&& other) noexcept {
    *this = std::move(other);
}

AcquiredFrame& AcquiredFrame::operator=(AcquiredFrame&& other) noexcept {
    if (this != &other) {
        release();
#if defined(__ANDROID__)
        image_ = std::exchange(other.image_, nullptr);
        ahb_ = std::exchange(other.ahb_, nullptr);
#endif
        fence_fd_ = std::exchange(other.fence_fd_, -1);
        pts_us_ = std::exchange(other.pts_us_, -1);
        valid_ = std::exchange(other.valid_, false);
    }
    return *this;
}

#if defined(__ANDROID__)
void AcquiredFrame::reset(AImage* img, AHardwareBuffer* ahb, int fence_fd, int64_t pts_us) {
    release();
    image_ = img;
    ahb_ = ahb;
    fence_fd_ = fence_fd;
    pts_us_ = pts_us;
    valid_ = (img != nullptr && ahb != nullptr);
}
#endif

int AcquiredFrame::take_acquire_fence_fd() noexcept {
    return std::exchange(fence_fd_, -1);
}

void AcquiredFrame::release() noexcept {
#if defined(__ANDROID__)
    if (fence_fd_ >= 0) {
        close(fence_fd_);
        fence_fd_ = -1;
    }
    if (image_) {
        AImage_delete(image_);
        image_ = nullptr;
    }
    ahb_ = nullptr;
#endif
    pts_us_ = -1;
    valid_ = false;
}

MediaDecoder::~MediaDecoder() { close(); }

bool MediaDecoder::open_fd(int fd, int64_t offset, int64_t length, int64_t start_us, DecodedVideoInfo& out_info) {
    close();
    last_error_.clear();

#if !defined(__ANDROID__)
    (void)fd; (void)offset; (void)length; (void)start_us; (void)out_info;
    last_error_ = "MediaDecoder requires Android NDK";
    return false;
#else
    extractor_ = AMediaExtractor_new();
    if (!extractor_) { last_error_ = "AMediaExtractor_new failed"; return false; }

    media_status_t st = AMediaExtractor_setDataSourceFd(extractor_, fd, offset, length);
    if (st != AMEDIA_OK) {
        last_error_ = "AMediaExtractor_setDataSourceFd failed";
        close();
        return false;
    }

    const size_t track_count = AMediaExtractor_getTrackCount(extractor_);
    int video_track = -1;
    for (size_t i = 0; i < track_count; ++i) {
        AMediaFormat* fmt = AMediaExtractor_getTrackFormat(extractor_, i);
        const char* mime = nullptr;
        if (fmt && AMediaFormat_getString(fmt, AMEDIAFORMAT_KEY_MIME, &mime) && mime &&
            std::strncmp(mime, "video/", 6) == 0) {
            video_track = static_cast<int>(i);
            track_format_ = fmt;
            info_.mime = mime;
            break;
        }
        if (fmt) AMediaFormat_delete(fmt);
    }

    if (video_track < 0 || !track_format_) {
        last_error_ = "No video track found";
        close();
        return false;
    }

    AMediaExtractor_selectTrack(extractor_, static_cast<size_t>(video_track));
    AMediaFormat_getInt32(track_format_, AMEDIAFORMAT_KEY_WIDTH, &info_.width);
    AMediaFormat_getInt32(track_format_, AMEDIAFORMAT_KEY_HEIGHT, &info_.height);
    AMediaFormat_getInt64(track_format_, AMEDIAFORMAT_KEY_DURATION, &info_.duration_us);
    AMediaFormat_getInt32(track_format_, "rotation-degrees", &info_.rotation);

    int32_t fps_i = 0;
    float fps_f = 0.0f;
    if (AMediaFormat_getFloat(track_format_, AMEDIAFORMAT_KEY_FRAME_RATE, &fps_f) && fps_f > 0.0f) {
        info_.frame_rate = fps_f;
    } else if (AMediaFormat_getInt32(track_format_, AMEDIAFORMAT_KEY_FRAME_RATE, &fps_i) && fps_i > 0) {
        info_.frame_rate = static_cast<float>(fps_i);
    }

    if (start_us > 0) {
        AMediaExtractor_seekTo(extractor_, start_us, AMEDIAEXTRACTOR_SEEK_PREVIOUS_SYNC);
    }

    st = AImageReader_newWithUsage(
        info_.width,
        info_.height,
        AIMAGE_FORMAT_PRIVATE,
        AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE,
        4,
        &reader_
    );
    if (st != AMEDIA_OK || !reader_) {
        last_error_ = "AImageReader_newWithUsage failed";
        close();
        return false;
    }

    st = AImageReader_getWindow(reader_, &window_);
    if (st != AMEDIA_OK || !window_) {
        last_error_ = "AImageReader_getWindow failed";
        close();
        return false;
    }

    if (!configure_codec(false) && !configure_codec(true)) {
        close();
        return false;
    }

    out_info = info_;
    return true;
#endif
}

bool MediaDecoder::configure_codec(bool force_software) {
#if !defined(__ANDROID__)
    (void)force_software;
    return false;
#else
    if (codec_) {
        AMediaCodec_stop(codec_);
        AMediaCodec_delete(codec_);
        codec_ = nullptr;
    }

    if (force_software) {
        const char* sw_name = nullptr;
        if (info_.mime == "video/avc") sw_name = "c2.android.avc.decoder";
        else if (info_.mime == "video/hevc") sw_name = "c2.android.hevc.decoder";
        else if (info_.mime == "video/x-vnd.on2.vp9") sw_name = "c2.android.vp9.decoder";
        else if (info_.mime == "video/av01") sw_name = "c2.android.av1.decoder";
        codec_ = sw_name ? AMediaCodec_createCodecByName(sw_name)
                         : AMediaCodec_createDecoderByType(info_.mime.c_str());
        info_.hardware_codec = false;
    } else {
        codec_ = AMediaCodec_createDecoderByType(info_.mime.c_str());
        info_.hardware_codec = true;
    }

    if (!codec_) { last_error_ = "AMediaCodec creation failed"; return false; }
    if (AMediaCodec_configure(codec_, track_format_, window_, nullptr, 0) != AMEDIA_OK) {
        last_error_ = "AMediaCodec_configure(ANativeWindow) failed";
        return false;
    }
    if (AMediaCodec_start(codec_) != AMEDIA_OK) {
        last_error_ = "AMediaCodec_start failed";
        return false;
    }

    input_eos_ = false;
    output_eos_ = false;
    idle_spins_ = 0;
    return true;
#endif
}

bool MediaDecoder::decode_next_frame(AcquiredFrame& out_frame, bool& out_eos) {
    out_frame.release();
    out_eos = false;

#if !defined(__ANDROID__)
    return false;
#else
    if (!codec_ || !extractor_ || !reader_) return false;

    while (!output_eos_) {
        if (idle_spins_ > 3000) {
            last_error_ = "MediaCodec timed out";
            return false;
        }

        if (!input_eos_) {
            for (int guard = 0; guard < 4; ++guard) {
                ssize_t in_idx = AMediaCodec_dequeueInputBuffer(codec_, guard == 0 ? 5000 : 0);
                if (in_idx < 0) break;
                size_t buf_size = 0;
                uint8_t* buf = AMediaCodec_getInputBuffer(codec_, static_cast<size_t>(in_idx), &buf_size);
                if (!buf) break;

                ssize_t sample_size = AMediaExtractor_readSampleData(extractor_, buf, buf_size);
                if (sample_size < 0) {
                    AMediaCodec_queueInputBuffer(codec_, static_cast<size_t>(in_idx), 0, 0, 0, AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM);
                    input_eos_ = true;
                    break;
                } else {
                    int64_t pts = AMediaExtractor_getSampleTime(extractor_);
                    AMediaCodec_queueInputBuffer(codec_, static_cast<size_t>(in_idx), 0, static_cast<size_t>(sample_size), pts, 0);
                    AMediaExtractor_advance(extractor_);
                }
            }
        }

        AMediaCodecBufferInfo bi{};
        ssize_t out_idx = AMediaCodec_dequeueOutputBuffer(codec_, &bi, 5000);
        if (out_idx == AMEDIACODEC_INFO_TRY_AGAIN_LATER) { ++idle_spins_; continue; }
        if (out_idx < 0) continue;

        idle_spins_ = 0;
        const bool is_eos = (bi.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM) != 0;
        const bool has_frame = (bi.size > 0) || !is_eos;

        AMediaCodec_releaseOutputBuffer(codec_, static_cast<size_t>(out_idx), has_frame);

        if (is_eos) { output_eos_ = true; out_eos = true; }

        if (has_frame) {
            AImage* image = nullptr;
            int fence_fd = -1;
            media_status_t st = AMEDIA_IMGREADER_NO_BUFFER_AVAILABLE;
            for (int tries = 0; tries < 50; ++tries) {
                st = AImageReader_acquireNextImageAsync(reader_, &image, &fence_fd);
                if (st == AMEDIA_OK && image) break;
                usleep(1000);
            }
            if (st == AMEDIA_OK && image) {
                AHardwareBuffer* ahb = nullptr;
                if (AImage_getHardwareBuffer(image, &ahb) == AMEDIA_OK && ahb) {
                    out_frame.reset(image, ahb, fence_fd, bi.presentationTimeUs);
                    return true;
                }
                if (fence_fd >= 0) ::close(fence_fd);
                AImage_delete(image);
            }
        }
    }

    out_eos = true;
    return false;
#endif
}

void MediaDecoder::close() {
#if defined(__ANDROID__)
    if (codec_) { AMediaCodec_stop(codec_); AMediaCodec_delete(codec_); codec_ = nullptr; }
    if (reader_) { AImageReader_delete(reader_); reader_ = nullptr; window_ = nullptr; }
    if (track_format_) { AMediaFormat_delete(track_format_); track_format_ = nullptr; }
    if (extractor_) { AMediaExtractor_delete(extractor_); extractor_ = nullptr; }
#endif
    input_eos_ = false;
    output_eos_ = false;
}

} // namespace hardsub
