#pragma once

#include <cstdint>
#include <string>

#if defined(__ANDROID__)
#include <jni.h>
#endif

namespace hardsub::android_bridge {

#if defined(__ANDROID__)
void init_jvm(JavaVM* vm, jobject activity_global_ref);
void shutdown_jvm();
#endif

bool request_open_video_document();
int32_t poll_opened_fd();
bool start_foreground_service(const char* title, const char* text);
void update_foreground_progress(const char* title, const char* text, int32_t percent, bool indeterminate);
void stop_foreground_service(const char* done_title, const char* done_text);

} // namespace hardsub::android_bridge
