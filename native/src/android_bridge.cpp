#include "android_bridge.hpp"
#include "hardsub_ffi.hpp"
#include "hardsub_core/src/ffi.rs.h"

#include <algorithm>
#include <atomic>
#include <mutex>

namespace hardsub::android_bridge {

namespace {
#if defined(__ANDROID__)
JavaVM* g_vm = nullptr;
jobject g_activity = nullptr;
std::mutex g_jni_mu;
#endif
std::atomic<int32_t> g_pending_fd{-1};

#if defined(__ANDROID__)
class ScopedJniEnv {
public:
    ScopedJniEnv() {
        if (!g_vm) return;
        jint st = g_vm->GetEnv(reinterpret_cast<void**>(&env_), JNI_VERSION_1_6);
        if (st == JNI_EDETACHED) {
            if (g_vm->AttachCurrentThread(&env_, nullptr) == JNI_OK) attached_ = true;
        }
    }
    ~ScopedJniEnv() {
        if (attached_ && g_vm) g_vm->DetachCurrentThread();
    }
    JNIEnv* get() const noexcept { return env_; }
private:
    JNIEnv* env_ = nullptr;
    bool attached_ = false;
};
#endif
} // namespace

#if defined(__ANDROID__)
void init_jvm(JavaVM* vm, jobject activity_global_ref) {
    std::lock_guard<std::mutex> lk(g_jni_mu);
    g_vm = vm;
    g_activity = activity_global_ref;
}

void shutdown_jvm() {
    std::lock_guard<std::mutex> lk(g_jni_mu);
    if (g_activity && g_vm) {
        ScopedJniEnv env;
        if (env.get()) env.get()->DeleteGlobalRef(g_activity);
    }
    g_activity = nullptr;
    g_vm = nullptr;
}
#endif

bool request_open_video_document() {
#if !defined(__ANDROID__)
    return false;
#else
    std::lock_guard<std::mutex> lk(g_jni_mu);
    ScopedJniEnv jni;
    JNIEnv* env = jni.get();
    if (!env || !g_activity) return false;

    jclass intent_cls = env->FindClass("android/content/Intent");
    jmethodID intent_ctor = env->GetMethodID(intent_cls, "<init>", "(Ljava/lang/String;)V");
    jstring action = env->NewStringUTF("android.intent.action.OPEN_DOCUMENT");
    jobject intent = env->NewObject(intent_cls, intent_ctor, action);

    jmethodID add_cat = env->GetMethodID(intent_cls, "addCategory", "(Ljava/lang/String;)Landroid/content/Intent;");
    jstring cat = env->NewStringUTF("android.intent.category.OPENABLE");
    env->CallObjectMethod(intent, add_cat, cat);

    jmethodID set_type = env->GetMethodID(intent_cls, "setType", "(Ljava/lang/String;)Landroid/content/Intent;");
    jstring mime = env->NewStringUTF("video/*");
    env->CallObjectMethod(intent, set_type, mime);

    jclass act_cls = env->GetObjectClass(g_activity);
    jmethodID start_for_res = env->GetMethodID(act_cls, "startActivityForResult", "(Landroid/content/Intent;I)V");
    env->CallVoidMethod(g_activity, start_for_res, intent, static_cast<jint>(4001));

    bool ok = !env->ExceptionCheck();
    if (!ok) env->ExceptionClear();

    env->DeleteLocalRef(mime); env->DeleteLocalRef(cat);
    env->DeleteLocalRef(action); env->DeleteLocalRef(intent);
    env->DeleteLocalRef(intent_cls); env->DeleteLocalRef(act_cls);
    return ok;
#endif
}

int32_t poll_opened_fd() {
    return g_pending_fd.exchange(-1, std::memory_order_acq_rel);
}

bool start_foreground_service(const char* title, const char* text) {
#if !defined(__ANDROID__)
    (void)title; (void)text;
    return false;
#else
    std::lock_guard<std::mutex> lk(g_jni_mu);
    ScopedJniEnv jni;
    JNIEnv* env = jni.get();
    if (!env || !g_activity) return false;

    jclass intent_cls = env->FindClass("android/content/Intent");
    jmethodID intent_ctor = env->GetMethodID(intent_cls, "<init>", "(Ljava/lang/String;)V");
    jstring action = env->NewStringUTF("com.abdulrahman.hardsubocr.START_NATIVE_FGS");
    jobject intent = env->NewObject(intent_cls, intent_ctor, action);

    jmethodID put_extra = env->GetMethodID(intent_cls, "putExtra", "(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;");
    jstring kt = env->NewStringUTF("title"), vt = env->NewStringUTF(title ? title : "");
    jstring kx = env->NewStringUTF("text"),  vx = env->NewStringUTF(text ? text : "");
    env->CallObjectMethod(intent, put_extra, kt, vt);
    env->CallObjectMethod(intent, put_extra, kx, vx);

    jclass act_cls = env->GetObjectClass(g_activity);
    jmethodID start_fgs = env->GetMethodID(act_cls, "startForegroundService", "(Landroid/content/Intent;)Landroid/content/ComponentName;");
    env->CallObjectMethod(g_activity, start_fgs, intent);

    bool ok = !env->ExceptionCheck();
    if (!ok) env->ExceptionClear();

    env->DeleteLocalRef(kt); env->DeleteLocalRef(vt);
    env->DeleteLocalRef(kx); env->DeleteLocalRef(vx);
    env->DeleteLocalRef(action); env->DeleteLocalRef(intent);
    env->DeleteLocalRef(intent_cls); env->DeleteLocalRef(act_cls);
    return ok;
#endif
}

void update_foreground_progress(const char* title, const char* text, int32_t percent, bool indeterminate) {
#if defined(__ANDROID__)
    std::lock_guard<std::mutex> lk(g_jni_mu);
    ScopedJniEnv jni;
    JNIEnv* env = jni.get();
    if (!env || !g_activity) return;

    jclass intent_cls = env->FindClass("android/content/Intent");
    jmethodID intent_ctor = env->GetMethodID(intent_cls, "<init>", "(Ljava/lang/String;)V");
    jstring action = env->NewStringUTF("com.abdulrahman.hardsubocr.UPDATE_NATIVE_FGS");
    jobject intent = env->NewObject(intent_cls, intent_ctor, action);

    jmethodID put_str = env->GetMethodID(intent_cls, "putExtra", "(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;");
    jmethodID put_int = env->GetMethodID(intent_cls, "putExtra", "(Ljava/lang/String;I)Landroid/content/Intent;");
    jmethodID put_bool = env->GetMethodID(intent_cls, "putExtra", "(Ljava/lang/String;Z)Landroid/content/Intent;");

    jstring kt = env->NewStringUTF("title"), vt = env->NewStringUTF(title ? title : "");
    jstring kx = env->NewStringUTF("text"),  vx = env->NewStringUTF(text ? text : "");
    jstring kp = env->NewStringUTF("percent"), ki = env->NewStringUTF("indeterminate");

    env->CallObjectMethod(intent, put_str, kt, vt);
    env->CallObjectMethod(intent, put_str, kx, vx);
    env->CallObjectMethod(intent, put_int, kp, static_cast<jint>(percent));
    env->CallObjectMethod(intent, put_bool, ki, static_cast<jboolean>(indeterminate));

    jclass act_cls = env->GetObjectClass(g_activity);
    jmethodID send_bc = env->GetMethodID(act_cls, "sendBroadcast", "(Landroid/content/Intent;)V");
    env->CallVoidMethod(g_activity, send_bc, intent);
    if (env->ExceptionCheck()) env->ExceptionClear();

    env->DeleteLocalRef(kt); env->DeleteLocalRef(vt);
    env->DeleteLocalRef(kx); env->DeleteLocalRef(vx);
    env->DeleteLocalRef(kp); env->DeleteLocalRef(ki);
    env->DeleteLocalRef(action); env->DeleteLocalRef(intent);
    env->DeleteLocalRef(intent_cls); env->DeleteLocalRef(act_cls);
#else
    (void)title; (void)text; (void)percent; (void)indeterminate;
#endif
}

void stop_foreground_service(const char* done_title, const char* done_text) {
#if defined(__ANDROID__)
    std::lock_guard<std::mutex> lk(g_jni_mu);
    ScopedJniEnv jni;
    JNIEnv* env = jni.get();
    if (!env || !g_activity) return;

    jclass intent_cls = env->FindClass("android/content/Intent");
    jmethodID intent_ctor = env->GetMethodID(intent_cls, "<init>", "(Ljava/lang/String;)V");
    jstring action = env->NewStringUTF("com.abdulrahman.hardsubocr.STOP_NATIVE_FGS");
    jobject intent = env->NewObject(intent_cls, intent_ctor, action);

    jmethodID put_str = env->GetMethodID(intent_cls, "putExtra", "(Ljava/lang/String;Ljava/lang/String;)Landroid/content/Intent;");
    jstring kt = env->NewStringUTF("title"), vt = env->NewStringUTF(done_title ? done_title : "");
    jstring kx = env->NewStringUTF("text"),  vx = env->NewStringUTF(done_text ? done_text : "");
    env->CallObjectMethod(intent, put_str, kt, vt);
    env->CallObjectMethod(intent, put_str, kx, vx);

    jclass act_cls = env->GetObjectClass(g_activity);
    jmethodID send_bc = env->GetMethodID(act_cls, "sendBroadcast", "(Landroid/content/Intent;)V");
    env->CallVoidMethod(g_activity, send_bc, intent);
    if (env->ExceptionCheck()) env->ExceptionClear();

    env->DeleteLocalRef(kt); env->DeleteLocalRef(vt);
    env->DeleteLocalRef(kx); env->DeleteLocalRef(vx);
    env->DeleteLocalRef(action); env->DeleteLocalRef(intent);
    env->DeleteLocalRef(intent_cls); env->DeleteLocalRef(act_cls);
#else
    (void)done_title; (void)done_text;
#endif
}

} // namespace hardsub::android_bridge

#if defined(__ANDROID__)
extern "C" JNIEXPORT void JNICALL
Java_com_abdulrahman_hardsubocr_NativeSafReceiver_onDocumentFdReady(JNIEnv*, jclass, jint detached_fd) {
    hardsub::android_bridge::g_pending_fd.store(static_cast<int32_t>(detached_fd), std::memory_order_release);
}
#endif

namespace hardsub::ffi {

ZeroCopyPipeline::ZeroCopyPipeline() = default;
ZeroCopyPipeline::~ZeroCopyPipeline() { close_video(); vk_.destroy(); }

bool ZeroCopyPipeline::init() {
    if (!vk_.init()) {
        last_error_ = vk_.last_error();
        return false;
    }
    return true;
}

rust::String ZeroCopyPipeline::device_info() const { return rust::String(vk_.info()); }
rust::String ZeroCopyPipeline::last_error() const { return rust::String(last_error_.empty() ? vk_.last_error() : last_error_); }
bool ZeroCopyPipeline::is_software_gpu() const { return vk_.is_software(); }

VideoMeta ZeroCopyPipeline::open_video_fd(int32_t fd, int64_t offset, int64_t length, int64_t start_us) {
    DecodedVideoInfo info{};
    VideoMeta meta{};
    if (!decoder_.open_fd(fd, offset, length, start_us, info)) {
        last_error_ = decoder_.last_error();
        return meta;
    }
    meta.duration_us = info.duration_us;
    meta.width = info.width;
    meta.height = info.height;
    meta.rotation = info.rotation;
    meta.frame_rate = info.frame_rate;
    meta.is_hardware_codec = info.hardware_codec;
    return meta;
}

FrameGpuOutput ZeroCopyPipeline::decode_and_process_next(
    RoiSpec roi,
    bool run_classify,
    ClassifyParams c_params,
    bool run_letters,
    LettersParams l_params
) {
    FrameGpuOutput out{};
    out.ok = false;

    AcquiredFrame frame;
    bool eos = false;
    if (!decoder_.decode_next_frame(frame, eos) || !frame.valid()) {
        if (!eos) last_error_ = decoder_.last_error();
        return out;
    }

    const auto& vinfo = decoder_.info();
    const int32_t fw = std::max(2, vinfo.width);
    const int32_t fh = std::max(2, vinfo.height);
    const int32_t step = std::max(1, roi.step);

    int32_t lx = std::clamp(static_cast<int32_t>(roi.left * fw), 0, fw - 2) & ~1;
    int32_t ty = std::clamp(static_cast<int32_t>(roi.top * fh), 0, fh - 2) & ~1;
    int32_t rx = std::clamp(static_cast<int32_t>(roi.right * fw), lx + 2, fw);
    int32_t by = std::clamp(static_cast<int32_t>(roi.bottom * fh), ty + 2, fh);

    RoiPixels rp{lx, ty, std::max(2, (rx - lx) / step), std::max(2, (by - ty) / step), step};
    ClassifyConfig c_cfg{
        c_params.ridge_radius, c_params.bright_high, c_params.contrast_high,
        c_params.bright_low, c_params.contrast_low, c_params.invert, c_params.min_radius
    };
    LettersConfig l_cfg{
        l_params.outline, l_params.fill, l_params.speck, l_params.tallest,
        l_params.largest, l_params.valley, l_params.valley_cap
    };

#if defined(__ANDROID__)
    std::vector<uint8_t> cls_vec;
    std::vector<CompactGlyphBox> box_vec;
    uint64_t gpu_ns = 0;

    if (!vk_.process_ahb_frame(
            frame.hardware_buffer(),
            frame.take_acquire_fence_fd(),
            fw, fh, rp,
            run_classify, c_cfg,
            run_letters, l_cfg,
            cls_vec, box_vec, gpu_ns)) {
        last_error_ = vk_.last_error();
        return out;
    }

    out.pts_us = frame.pts_us();
    out.roi_w = rp.w;
    out.roi_h = rp.h;
    out.gpu_time_ns = gpu_ns;
    out.classes.reserve(cls_vec.size());
    for (uint8_t b : cls_vec) out.classes.push_back(b);
    out.glyph_boxes.reserve(box_vec.size());
    for (const auto& gb : box_vec) {
        out.glyph_boxes.push_back(GlyphBox{
            gb.root_id, gb.min_x, gb.max_x, gb.min_y, gb.max_y, gb.pixel_count, gb.sum_luma
        });
    }
    out.ok = true;
#else
    (void)rp; (void)run_classify; (void)c_cfg; (void)run_letters; (void)l_cfg;
#endif
    return out;
}

rust::Vec<uint8_t> ZeroCopyPipeline::classify_host_luma(
    rust::Slice<const uint8_t> luma, int32_t w, int32_t h, ClassifyParams c_params
) {
    ClassifyConfig c_cfg{
        c_params.ridge_radius, c_params.bright_high, c_params.contrast_high,
        c_params.bright_low, c_params.contrast_low, c_params.invert, c_params.min_radius
    };
    std::vector<uint8_t> res;
    rust::Vec<uint8_t> out;
    if (vk_.classify_host_luma(luma.data(), w, h, c_cfg, res)) {
        out.reserve(res.size());
        for (uint8_t b : res) out.push_back(b);
    } else {
        last_error_ = vk_.last_error();
    }
    return out;
}

void ZeroCopyPipeline::close_video() { decoder_.close(); }

std::unique_ptr<ZeroCopyPipeline> create_pipeline() {
    auto p = std::make_unique<ZeroCopyPipeline>();
    p->init();
    return p;
}

bool android_request_open_video_document() { return android_bridge::request_open_video_document(); }
int32_t android_poll_opened_fd() { return android_bridge::poll_opened_fd(); }
bool android_start_foreground_service(rust::Str title, rust::Str text) {
    std::string t(title.data(), title.size());
    std::string x(text.data(), text.size());
    return android_bridge::start_foreground_service(t.c_str(), x.c_str());
}
void android_update_foreground_progress(rust::Str title, rust::Str text, int32_t percent, bool indeterminate) {
    std::string t(title.data(), title.size());
    std::string x(text.data(), text.size());
    android_bridge::update_foreground_progress(t.c_str(), x.c_str(), percent, indeterminate);
}
void android_stop_foreground_service(rust::Str done_title, rust::Str done_text) {
    std::string t(done_title.data(), done_title.size());
    std::string x(done_text.data(), done_text.size());
    android_bridge::stop_foreground_service(t.c_str(), x.c_str());
}

} // namespace hardsub::ffi
