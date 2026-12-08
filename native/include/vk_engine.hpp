#pragma once

#include <vulkan/vulkan.h>
#include <cstdint>
#include <string>
#include <unordered_map>
#include <vector>

#if defined(__ANDROID__)
#include <android/hardware_buffer.h>
#include <vulkan/vulkan_android.h>
#endif

namespace hardsub {

struct RoiPixels {
    int32_t x = 0;
    int32_t y = 0;
    int32_t w = 0;
    int32_t h = 0;
    int32_t step = 1;
};

struct ClassifyConfig {
    int32_t ridge_radius = 4;
    int32_t bright_high = 150;
    int32_t contrast_high = 60;
    int32_t bright_low = 110;
    int32_t contrast_low = 38;
    int32_t invert = 0;
    int32_t min_radius = 1;
};

struct LettersConfig {
    int32_t outline = 85;
    int32_t fill = 175;
    int32_t speck = 8;
    int32_t tallest = 72;
    int32_t largest = 20736;
    int32_t valley = 28;
    int32_t valley_cap = 155;
};

struct CompactGlyphBox {
    int32_t root_id;
    int32_t min_x;
    int32_t max_x;
    int32_t min_y;
    int32_t max_y;
    int32_t pixel_count;
    int32_t sum_luma;
};

struct GpuBuffer {
    VkBuffer buffer = VK_NULL_HANDLE;
    VkDeviceMemory memory = VK_NULL_HANDLE;
    void* mapped = nullptr;
    VkDeviceSize size = 0;
    bool coherent = true;
};

class VkEngine {
public:
    VkEngine() = default;
    ~VkEngine();

    VkEngine(const VkEngine&) = delete;
    VkEngine& operator=(const VkEngine&) = delete;

    bool init();
    void destroy();

    const std::string& info() const noexcept { return info_; }
    const std::string& last_error() const noexcept { return last_error_; }
    bool is_software() const noexcept { return is_software_; }

#if defined(__ANDROID__)
    bool process_ahb_frame(
        AHardwareBuffer* ahb,
        int acquire_fence_fd,
        int32_t frame_w,
        int32_t frame_h,
        const RoiPixels& roi,
        bool run_classify,
        const ClassifyConfig& c_cfg,
        bool run_letters,
        const LettersConfig& l_cfg,
        std::vector<uint8_t>& out_classes,
        std::vector<CompactGlyphBox>& out_boxes,
        uint64_t& out_gpu_ns
    );
#endif

    bool classify_host_luma(
        const uint8_t* luma,
        int32_t w,
        int32_t h,
        const ClassifyConfig& c_cfg,
        std::vector<uint8_t>& out_classes
    );

private:
    struct PipelineUnit {
        VkShaderModule shader = VK_NULL_HANDLE;
        VkDescriptorSetLayout dsl = VK_NULL_HANDLE;
        VkPipelineLayout layout = VK_NULL_HANDLE;
        VkPipeline pipeline = VK_NULL_HANDLE;
        VkDescriptorPool dpool = VK_NULL_HANDLE;
        VkDescriptorSet dset = VK_NULL_HANDLE;
    };

#if defined(__ANDROID__)
    struct ImportedAhb {
        AHardwareBuffer* ahb = nullptr;
        VkImage image = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
        VkSamplerYcbcrConversion ycbcr = VK_NULL_HANDLE;
        VkSampler sampler = VK_NULL_HANDLE;
        VkImageView view = VK_NULL_HANDLE;
        VkDescriptorSetLayout dsl = VK_NULL_HANDLE;
        VkPipelineLayout layout = VK_NULL_HANDLE;
        VkPipeline pipeline = VK_NULL_HANDLE;
        VkDescriptorPool dpool = VK_NULL_HANDLE;
        VkDescriptorSet dset = VK_NULL_HANDLE;
        uint64_t external_format = 0;
        uint64_t last_used_tick = 0;
    };

    ImportedAhb* get_or_import_ahb(AHardwareBuffer* ahb);
    void destroy_imported_ahb(ImportedAhb& entry);
    void evict_ahb_cache_if_needed();
#endif

    void set_error(const char* what, VkResult r);
    int32_t find_memory_type(uint32_t bits, VkMemoryPropertyFlags want) const;
    bool create_buffer(VkDeviceSize size, VkBufferUsageFlags usage, bool host_visible, bool host_cached, GpuBuffer& out);
    void destroy_buffer(GpuBuffer& b);
    bool ensure_working_buffers(int32_t roi_w, int32_t roi_h, bool need_letters);
    bool init_classify_pipeline();
    bool init_letters_pipeline();
    void update_compute_descriptors();

    VkInstance instance_ = VK_NULL_HANDLE;
    VkPhysicalDevice phys_ = VK_NULL_HANDLE;
    VkDevice device_ = VK_NULL_HANDLE;
    VkQueue queue_ = VK_NULL_HANDLE;
    uint32_t queue_family_ = 0;
    VkPhysicalDeviceMemoryProperties mem_props_{};

    VkCommandPool cmd_pool_ = VK_NULL_HANDLE;
    VkCommandBuffer cmd_ = VK_NULL_HANDLE;
    VkFence fence_ = VK_NULL_HANDLE;

    PipelineUnit classify_{};
    PipelineUnit letters_{};
    VkShaderModule extract_shader_ = VK_NULL_HANDLE;

    GpuBuffer buf_lum_{};
    GpuBuffer buf_cls_{};
    GpuBuffer buf_yuv_{};
    GpuBuffer buf_argb_{};
    GpuBuffer buf_lab_{};
    GpuBuffer buf_st_{};

    int32_t cap_pixels_ = 0;
    bool letters_buffers_ready_ = false;
    bool has_ahb_ext_ = false;
    bool has_foreign_queue_ext_ = false;
    bool has_sync_fd_ext_ = false;
    bool is_software_ = false;

    std::string info_;
    std::string last_error_;

#if defined(__ANDROID__)
    PFN_vkGetAndroidHardwareBufferPropertiesANDROID pfn_get_ahb_props_ = nullptr;
    PFN_vkImportSemaphoreFdKHR pfn_import_sem_fd_ = nullptr;
    VkSemaphore acquire_sem_ = VK_NULL_HANDLE;
    std::unordered_map<AHardwareBuffer*, ImportedAhb> ahb_cache_;
    uint64_t tick_ = 0;
    static constexpr size_t kMaxAhbCache = 8;
#endif
};

} // namespace hardsub
