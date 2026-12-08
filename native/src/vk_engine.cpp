#include "vk_engine.hpp"

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstring>

#if defined(__ANDROID__)
#include <unistd.h>
#endif

namespace hardsub {

namespace {

static const uint32_t kSpvClassify[] = {
#include "classify.spv.inc"
};

static const uint32_t kSpvLetters[] = {
#include "letters.spv.inc"
};

static const uint32_t kSpvExtract[] = {
#include "ahb_roi_extract.spv.inc"
};

const char* vendor_name(uint32_t id) {
    switch (id) {
        case 0x5143: return "Qualcomm";
        case 0x13B5: return "ARM";
        case 0x1010: return "Imagination";
        case 0x144D: return "Samsung";
        case 0x10DE: return "NVIDIA";
        case 0x1002: return "AMD";
        case 0x8086: return "Intel";
        case 0x1AE0: return "Google";
        case 0x10005: return "Mesa";
        default: return "Unknown";
    }
}

int type_score(VkPhysicalDeviceType t) {
    switch (t) {
        case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU: return 4;
        case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU: return 3;
        case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU: return 2;
        case VK_PHYSICAL_DEVICE_TYPE_CPU: return 1;
        default: return 0;
    }
}

bool has_device_ext(VkPhysicalDevice pd, const char* name) {
    uint32_t n = 0;
    if (vkEnumerateDeviceExtensionProperties(pd, nullptr, &n, nullptr) != VK_SUCCESS || n == 0) return false;
    std::vector<VkExtensionProperties> exts(n);
    if (vkEnumerateDeviceExtensionProperties(pd, nullptr, &n, exts.data()) != VK_SUCCESS) return false;
    for (const auto& e : exts) {
        if (std::strcmp(e.extensionName, name) == 0) return true;
    }
    return false;
}

} // namespace

VkEngine::~VkEngine() { destroy(); }

void VkEngine::set_error(const char* what, VkResult r) {
    char buf[256];
    std::snprintf(buf, sizeof(buf), "%s (VkResult %d)", what, static_cast<int>(r));
    last_error_ = buf;
}

int32_t VkEngine::find_memory_type(uint32_t bits, VkMemoryPropertyFlags want) const {
    for (uint32_t i = 0; i < mem_props_.memoryTypeCount; ++i) {
        if ((bits & (1u << i)) && (mem_props_.memoryTypes[i].propertyFlags & want) == want) {
            return static_cast<int32_t>(i);
        }
    }
    return -1;
}

bool VkEngine::init() {
    last_error_.clear();

    uint32_t api_ver = VK_API_VERSION_1_1;
    auto enum_ver = reinterpret_cast<PFN_vkEnumerateInstanceVersion>(
        vkGetInstanceProcAddr(VK_NULL_HANDLE, "vkEnumerateInstanceVersion"));
    if (enum_ver) {
        uint32_t supported = VK_API_VERSION_1_0;
        if (enum_ver(&supported) == VK_SUCCESS && supported >= VK_API_VERSION_1_1) {
            api_ver = VK_API_VERSION_1_1;
        }
    }

    VkApplicationInfo app{};
    app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app.pApplicationName = "HardSubOCR";
    app.applicationVersion = VK_MAKE_VERSION(4, 0, 0);
    app.pEngineName = "HardSubZeroCopy";
    app.engineVersion = VK_MAKE_VERSION(4, 0, 0);
    app.apiVersion = api_ver;

    VkInstanceCreateInfo ici{};
    ici.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    ici.pApplicationInfo = &app;

    VkResult r = vkCreateInstance(&ici, nullptr, &instance_);
    if (r != VK_SUCCESS) { set_error("vkCreateInstance", r); return false; }

    uint32_t dev_count = 0;
    r = vkEnumeratePhysicalDevices(instance_, &dev_count, nullptr);
    if (r != VK_SUCCESS || dev_count == 0) { set_error("no Vulkan physical device", r); return false; }
    std::vector<VkPhysicalDevice> devs(dev_count);
    vkEnumeratePhysicalDevices(instance_, &dev_count, devs.data());

    int best_score = -1;
    VkPhysicalDeviceProperties best_props{};
    for (auto pd : devs) {
        VkPhysicalDeviceProperties p{};
        vkGetPhysicalDeviceProperties(pd, &p);
        uint32_t qn = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(pd, &qn, nullptr);
        std::vector<VkQueueFamilyProperties> qprops(qn);
        vkGetPhysicalDeviceQueueFamilyProperties(pd, &qn, qprops.data());
        for (uint32_t f = 0; f < qn; ++f) {
            if (!(qprops[f].queueFlags & VK_QUEUE_COMPUTE_BIT)) continue;
            int sc = type_score(p.deviceType);
            if (sc > best_score) {
                best_score = sc;
                phys_ = pd;
                queue_family_ = f;
                best_props = p;
            }
            break;
        }
    }

    if (best_score < 0) { set_error("no Vulkan compute queue", VK_ERROR_FEATURE_NOT_PRESENT); return false; }
    is_software_ = (best_props.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU);
    vkGetPhysicalDeviceMemoryProperties(phys_, &mem_props_);

    std::vector<const char*> dev_exts;
#if defined(__ANDROID__)
    if (has_device_ext(phys_, VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME)) {
        dev_exts.push_back(VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME);
        has_ahb_ext_ = true;
    }
    if (has_device_ext(phys_, VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME)) {
        dev_exts.push_back(VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME);
        has_foreign_queue_ext_ = true;
    }
    if (has_device_ext(phys_, VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME)) {
        dev_exts.push_back(VK_KHR_EXTERNAL_SEMAPHORE_FD_EXTENSION_NAME);
        has_sync_fd_ext_ = true;
    }
#endif

    VkPhysicalDeviceSamplerYcbcrConversionFeatures ycbcr_feat{};
    ycbcr_feat.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SAMPLER_YCBCR_CONVERSION_FEATURES;
    ycbcr_feat.samplerYcbcrConversion = VK_TRUE;

    float prio = 1.0f;
    VkDeviceQueueCreateInfo qci{};
    qci.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
    qci.queueFamilyIndex = queue_family_;
    qci.queueCount = 1;
    qci.pQueuePriorities = &prio;

    VkDeviceCreateInfo dci{};
    dci.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    dci.pNext = has_ahb_ext_ ? &ycbcr_feat : nullptr;
    dci.queueCreateInfoCount = 1;
    dci.pQueueCreateInfos = &qci;
    dci.enabledExtensionCount = static_cast<uint32_t>(dev_exts.size());
    dci.ppEnabledExtensionNames = dev_exts.empty() ? nullptr : dev_exts.data();

    r = vkCreateDevice(phys_, &dci, nullptr, &device_);
    if (r != VK_SUCCESS) { set_error("vkCreateDevice", r); return false; }
    vkGetDeviceQueue(device_, queue_family_, 0, &queue_);

#if defined(__ANDROID__)
    if (has_ahb_ext_) {
        pfn_get_ahb_props_ = reinterpret_cast<PFN_vkGetAndroidHardwareBufferPropertiesANDROID>(
            vkGetDeviceProcAddr(device_, "vkGetAndroidHardwareBufferPropertiesANDROID"));
    }
    if (has_sync_fd_ext_) {
        pfn_import_sem_fd_ = reinterpret_cast<PFN_vkImportSemaphoreFdKHR>(
            vkGetDeviceProcAddr(device_, "vkImportSemaphoreFdKHR"));
        VkSemaphoreCreateInfo sci{};
        sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
        vkCreateSemaphore(device_, &sci, nullptr, &acquire_sem_);
    }
#endif

    char info_buf[512];
    std::snprintf(
        info_buf, sizeof(info_buf),
        "device=%s\nvendor=%s (0x%04X)\nvulkan=%u.%u.%u\nahbZeroCopy=%s\nsyncFd=%s",
        best_props.deviceName, vendor_name(best_props.vendorID), best_props.vendorID,
        VK_VERSION_MAJOR(best_props.apiVersion), VK_VERSION_MINOR(best_props.apiVersion),
        VK_VERSION_PATCH(best_props.apiVersion),
        has_ahb_ext_ ? "true" : "false", has_sync_fd_ext_ ? "true" : "false"
    );
    info_ = info_buf;

    VkCommandPoolCreateInfo cpi{};
    cpi.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    cpi.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    cpi.queueFamilyIndex = queue_family_;
    r = vkCreateCommandPool(device_, &cpi, nullptr, &cmd_pool_);
    if (r != VK_SUCCESS) { set_error("vkCreateCommandPool", r); return false; }

    VkCommandBufferAllocateInfo cbai{};
    cbai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
    cbai.commandPool = cmd_pool_;
    cbai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    cbai.commandBufferCount = 1;
    r = vkAllocateCommandBuffers(device_, &cbai, &cmd_);
    if (r != VK_SUCCESS) { set_error("vkAllocateCommandBuffers", r); return false; }

    VkFenceCreateInfo fci{};
    fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
    r = vkCreateFence(device_, &fci, nullptr, &fence_);
    if (r != VK_SUCCESS) { set_error("vkCreateFence", r); return false; }

    VkShaderModuleCreateInfo esm{};
    esm.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    esm.codeSize = sizeof(kSpvExtract);
    esm.pCode = kSpvExtract;
    r = vkCreateShaderModule(device_, &esm, nullptr, &extract_shader_);
    if (r != VK_SUCCESS) { set_error("extract vkCreateShaderModule", r); return false; }

    return init_classify_pipeline() && init_letters_pipeline();
}

bool VkEngine::init_classify_pipeline() {
    VkShaderModuleCreateInfo smci{};
    smci.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    smci.codeSize = sizeof(kSpvClassify);
    smci.pCode = kSpvClassify;
    VkResult r = vkCreateShaderModule(device_, &smci, nullptr, &classify_.shader);
    if (r != VK_SUCCESS) { set_error("classify shader", r); return false; }

    VkDescriptorSetLayoutBinding b[2]{};
    for (uint32_t i = 0; i < 2; ++i) {
        b[i].binding = i;
        b[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        b[i].descriptorCount = 1;
        b[i].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    }
    VkDescriptorSetLayoutCreateInfo dslci{};
    dslci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    dslci.bindingCount = 2;
    dslci.pBindings = b;
    r = vkCreateDescriptorSetLayout(device_, &dslci, nullptr, &classify_.dsl);
    if (r != VK_SUCCESS) { set_error("classify dsl", r); return false; }

    VkPushConstantRange pcr{VK_SHADER_STAGE_COMPUTE_BIT, 0, 12 * sizeof(int32_t)};
    VkPipelineLayoutCreateInfo plci{};
    plci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    plci.setLayoutCount = 1;
    plci.pSetLayouts = &classify_.dsl;
    plci.pushConstantRangeCount = 1;
    plci.pPushConstantRanges = &pcr;
    r = vkCreatePipelineLayout(device_, &plci, nullptr, &classify_.layout);
    if (r != VK_SUCCESS) { set_error("classify layout", r); return false; }

    VkComputePipelineCreateInfo cpci{};
    cpci.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
    cpci.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    cpci.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
    cpci.stage.module = classify_.shader;
    cpci.stage.pName = "main";
    cpci.layout = classify_.layout;
    r = vkCreateComputePipelines(device_, VK_NULL_HANDLE, 1, &cpci, nullptr, &classify_.pipeline);
    if (r != VK_SUCCESS) { set_error("classify pipeline", r); return false; }

    VkDescriptorPoolSize ps{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 2};
    VkDescriptorPoolCreateInfo dpci{};
    dpci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
    dpci.maxSets = 1;
    dpci.poolSizeCount = 1;
    dpci.pPoolSizes = &ps;
    r = vkCreateDescriptorPool(device_, &dpci, nullptr, &classify_.dpool);
    if (r != VK_SUCCESS) { set_error("classify dpool", r); return false; }

    VkDescriptorSetAllocateInfo dsai{};
    dsai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
    dsai.descriptorPool = classify_.dpool;
    dsai.descriptorSetCount = 1;
    dsai.pSetLayouts = &classify_.dsl;
    r = vkAllocateDescriptorSets(device_, &dsai, &classify_.dset);
    if (r != VK_SUCCESS) { set_error("classify dset", r); return false; }

    return true;
}

bool VkEngine::init_letters_pipeline() {
    VkShaderModuleCreateInfo smci{};
    smci.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    smci.codeSize = sizeof(kSpvLetters);
    smci.pCode = kSpvLetters;
    VkResult r = vkCreateShaderModule(device_, &smci, nullptr, &letters_.shader);
    if (r != VK_SUCCESS) { set_error("letters shader", r); return false; }

    VkDescriptorSetLayoutBinding b[4]{};
    for (uint32_t i = 0; i < 4; ++i) {
        b[i].binding = i;
        b[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        b[i].descriptorCount = 1;
        b[i].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    }
    VkDescriptorSetLayoutCreateInfo dslci{};
    dslci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    dslci.bindingCount = 4;
    dslci.pBindings = b;
    r = vkCreateDescriptorSetLayout(device_, &dslci, nullptr, &letters_.dsl);
    if (r != VK_SUCCESS) { set_error("letters dsl", r); return false; }

    VkPushConstantRange pcr{VK_SHADER_STAGE_COMPUTE_BIT, 0, 16 * sizeof(int32_t)};
    VkPipelineLayoutCreateInfo plci{};
    plci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    plci.setLayoutCount = 1;
    plci.pSetLayouts = &letters_.dsl;
    plci.pushConstantRangeCount = 1;
    plci.pPushConstantRanges = &pcr;
    r = vkCreatePipelineLayout(device_, &plci, nullptr, &letters_.layout);
    if (r != VK_SUCCESS) { set_error("letters layout", r); return false; }

    VkComputePipelineCreateInfo cpci{};
    cpci.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
    cpci.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    cpci.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
    cpci.stage.module = letters_.shader;
    cpci.stage.pName = "main";
    cpci.layout = letters_.layout;
    r = vkCreateComputePipelines(device_, VK_NULL_HANDLE, 1, &cpci, nullptr, &letters_.pipeline);
    if (r != VK_SUCCESS) { set_error("letters pipeline", r); return false; }

    VkDescriptorPoolSize ps{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 4};
    VkDescriptorPoolCreateInfo dpci{};
    dpci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
    dpci.maxSets = 1;
    dpci.poolSizeCount = 1;
    dpci.pPoolSizes = &ps;
    r = vkCreateDescriptorPool(device_, &dpci, nullptr, &letters_.dpool);
    if (r != VK_SUCCESS) { set_error("letters dpool", r); return false; }

    VkDescriptorSetAllocateInfo dsai{};
    dsai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
    dsai.descriptorPool = letters_.dpool;
    dsai.descriptorSetCount = 1;
    dsai.pSetLayouts = &letters_.dsl;
    r = vkAllocateDescriptorSets(device_, &dsai, &letters_.dset);
    if (r != VK_SUCCESS) { set_error("letters dset", r); return false; }

    return true;
}

bool VkEngine::create_buffer(
    VkDeviceSize size, VkBufferUsageFlags usage, bool host_visible, bool host_cached, GpuBuffer& out
) {
    VkBufferCreateInfo bi{};
    bi.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
    bi.size = size;
    bi.usage = usage;
    bi.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    VkResult r = vkCreateBuffer(device_, &bi, nullptr, &out.buffer);
    if (r != VK_SUCCESS) { set_error("vkCreateBuffer", r); return false; }

    VkMemoryRequirements req{};
    vkGetBufferMemoryRequirements(device_, out.buffer, &req);

    int32_t mt = -1;
    out.coherent = true;
    if (!host_visible) {
        mt = find_memory_type(req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    }
    if (mt < 0 && host_cached) {
        mt = find_memory_type(
            req.memoryTypeBits,
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT | VK_MEMORY_PROPERTY_HOST_CACHED_BIT
        );
        if (mt < 0) {
            mt = find_memory_type(
                req.memoryTypeBits,
                VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_CACHED_BIT
            );
            if (mt >= 0) out.coherent = false;
        }
    }
    if (mt < 0) {
        mt = find_memory_type(
            req.memoryTypeBits,
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT
        );
    }
    if (mt < 0) { set_error("no suitable Vulkan memory type", VK_ERROR_FEATURE_NOT_PRESENT); return false; }

    VkMemoryAllocateInfo ai{};
    ai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    ai.allocationSize = req.size;
    ai.memoryTypeIndex = static_cast<uint32_t>(mt);
    r = vkAllocateMemory(device_, &ai, nullptr, &out.memory);
    if (r != VK_SUCCESS) { set_error("vkAllocateMemory", r); return false; }

    r = vkBindBufferMemory(device_, out.buffer, out.memory, 0);
    if (r != VK_SUCCESS) { set_error("vkBindBufferMemory", r); return false; }

    if (host_visible) {
        r = vkMapMemory(device_, out.memory, 0, VK_WHOLE_SIZE, 0, &out.mapped);
        if (r != VK_SUCCESS) { set_error("vkMapMemory", r); return false; }
    }
    out.size = size;
    return true;
}

void VkEngine::destroy_buffer(GpuBuffer& b) {
    if (b.mapped) vkUnmapMemory(device_, b.memory);
    if (b.buffer) vkDestroyBuffer(device_, b.buffer, nullptr);
    if (b.memory) vkFreeMemory(device_, b.memory, nullptr);
    b = {};
}

bool VkEngine::ensure_working_buffers(int32_t roi_w, int32_t roi_h, bool need_letters) {
    const int32_t n = roi_w * roi_h;
    if (n <= cap_pixels_ && (!need_letters || letters_buffers_ready_)) {
        return true;
    }

    vkDeviceWaitIdle(device_);
    destroy_buffer(buf_lum_);
    destroy_buffer(buf_cls_);
    destroy_buffer(buf_yuv_);
    destroy_buffer(buf_argb_);
    destroy_buffer(buf_lab_);
    destroy_buffer(buf_st_);

    const int32_t cap = std::max(n, cap_pixels_) + 16384;
    const VkDeviceSize lum_bytes = static_cast<VkDeviceSize>(((cap + 3) / 4) * 4);
    const VkDeviceSize yuv_bytes = static_cast<VkDeviceSize>(((cap + 3) / 4) * 4 + ((cap / 4 + 3) / 4) * 8 + 64);

    if (!create_buffer(lum_bytes, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, true, false, buf_lum_)) return false;
    if (!create_buffer(lum_bytes, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, true, true, buf_cls_)) return false;

    if (!create_buffer(yuv_bytes, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, false, false, buf_yuv_)) return false;
    if (!create_buffer(static_cast<VkDeviceSize>(cap) * 4, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, false, false, buf_argb_)) return false;
    if (!create_buffer(static_cast<VkDeviceSize>(cap) * 4, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, true, true, buf_lab_)) return false;
    if (!create_buffer(static_cast<VkDeviceSize>(cap) * 7 * 4, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, true, true, buf_st_)) return false;

    cap_pixels_ = cap;
    letters_buffers_ready_ = true;
    update_compute_descriptors();
    return true;
}

void VkEngine::update_compute_descriptors() {
    VkDescriptorBufferInfo c_in{buf_lum_.buffer, 0, VK_WHOLE_SIZE};
    VkDescriptorBufferInfo c_out{buf_cls_.buffer, 0, VK_WHOLE_SIZE};
    VkWriteDescriptorSet cw[2]{};
    for (uint32_t i = 0; i < 2; ++i) {
        cw[i].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        cw[i].dstSet = classify_.dset;
        cw[i].dstBinding = i;
        cw[i].descriptorCount = 1;
        cw[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        cw[i].pBufferInfo = (i == 0) ? &c_in : &c_out;
    }
    vkUpdateDescriptorSets(device_, 2, cw, 0, nullptr);

    VkDescriptorBufferInfo l_bi[4] = {
        {buf_yuv_.buffer, 0, VK_WHOLE_SIZE},
        {buf_argb_.buffer, 0, VK_WHOLE_SIZE},
        {buf_lab_.buffer, 0, VK_WHOLE_SIZE},
        {buf_st_.buffer, 0, VK_WHOLE_SIZE},
    };
    VkWriteDescriptorSet lw[4]{};
    for (uint32_t i = 0; i < 4; ++i) {
        lw[i].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        lw[i].dstSet = letters_.dset;
        lw[i].dstBinding = i;
        lw[i].descriptorCount = 1;
        lw[i].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        lw[i].pBufferInfo = &l_bi[i];
    }
    vkUpdateDescriptorSets(device_, 4, lw, 0, nullptr);

#if defined(__ANDROID__)
    for (auto& [ahb, entry] : ahb_cache_) {
        VkDescriptorBufferInfo e_lum{buf_lum_.buffer, 0, VK_WHOLE_SIZE};
        VkDescriptorBufferInfo e_yuv{buf_yuv_.buffer, 0, VK_WHOLE_SIZE};
        VkWriteDescriptorSet ew[2]{};
        ew[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        ew[0].dstSet = entry.dset;
        ew[0].dstBinding = 1;
        ew[0].descriptorCount = 1;
        ew[0].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        ew[0].pBufferInfo = &e_lum;

        ew[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        ew[1].dstSet = entry.dset;
        ew[1].dstBinding = 2;
        ew[1].descriptorCount = 1;
        ew[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        ew[1].pBufferInfo = &e_yuv;
        vkUpdateDescriptorSets(device_, 2, ew, 0, nullptr);
    }
#endif
}

#if defined(__ANDROID__)
void VkEngine::destroy_imported_ahb(ImportedAhb& e) {
    if (e.dpool) vkDestroyDescriptorPool(device_, e.dpool, nullptr);
    if (e.pipeline) vkDestroyPipeline(device_, e.pipeline, nullptr);
    if (e.layout) vkDestroyPipelineLayout(device_, e.layout, nullptr);
    if (e.dsl) vkDestroyDescriptorSetLayout(device_, e.dsl, nullptr);
    if (e.view) vkDestroyImageView(device_, e.view, nullptr);
    if (e.sampler) vkDestroySampler(device_, e.sampler, nullptr);
    if (e.ycbcr) vkDestroySamplerYcbcrConversion(device_, e.ycbcr, nullptr);
    if (e.image) vkDestroyImage(device_, e.image, nullptr);
    if (e.memory) vkFreeMemory(device_, e.memory, nullptr);
    if (e.ahb) AHardwareBuffer_release(e.ahb);
    e = {};
}

void VkEngine::evict_ahb_cache_if_needed() {
    if (ahb_cache_.size() < kMaxAhbCache) return;
    vkDeviceWaitIdle(device_);
    auto oldest = ahb_cache_.begin();
    for (auto it = ahb_cache_.begin(); it != ahb_cache_.end(); ++it) {
        if (it->second.last_used_tick < oldest->second.last_used_tick) oldest = it;
    }
    destroy_imported_ahb(oldest->second);
    ahb_cache_.erase(oldest);
}

VkEngine::ImportedAhb* VkEngine::get_or_import_ahb(AHardwareBuffer* ahb) {
    if (!has_ahb_ext_ || !pfn_get_ahb_props_ || !ahb) {
        set_error("AHB external memory extension unavailable", VK_ERROR_EXTENSION_NOT_PRESENT);
        return nullptr;
    }

    auto it = ahb_cache_.find(ahb);
    if (it != ahb_cache_.end()) {
        it->second.last_used_tick = ++tick_;
        return &it->second;
    }

    evict_ahb_cache_if_needed();

    AHardwareBuffer_Desc ahb_desc{};
    AHardwareBuffer_describe(ahb, &ahb_desc);

    VkAndroidHardwareBufferFormatPropertiesANDROID fmt_props{};
    fmt_props.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID;

    VkAndroidHardwareBufferPropertiesANDROID ahb_props{};
    ahb_props.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID;
    ahb_props.pNext = &fmt_props;

    VkResult r = pfn_get_ahb_props_(device_, ahb, &ahb_props);
    if (r != VK_SUCCESS) { set_error("vkGetAndroidHardwareBufferPropertiesANDROID", r); return nullptr; }

    ImportedAhb entry{};
    entry.ahb = ahb;
    AHardwareBuffer_acquire(ahb);
    entry.external_format = fmt_props.externalFormat;
    entry.last_used_tick = ++tick_;

    VkExternalFormatANDROID ext_fmt{};
    ext_fmt.sType = VK_STRUCTURE_TYPE_EXTERNAL_FORMAT_ANDROID;
    ext_fmt.externalFormat = (fmt_props.format == VK_FORMAT_UNDEFINED) ? fmt_props.externalFormat : 0;

    VkExternalMemoryImageCreateInfo ext_img{};
    ext_img.sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO;
    ext_img.pNext = &ext_fmt;
    ext_img.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;

    VkImageCreateInfo ici{};
    ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    ici.pNext = &ext_img;
    ici.imageType = VK_IMAGE_TYPE_2D;
    ici.format = fmt_props.format;
    ici.extent = {ahb_desc.width, ahb_desc.height, 1};
    ici.mipLevels = 1;
    ici.arrayLayers = 1;
    ici.samples = VK_SAMPLE_COUNT_1_BIT;
    ici.tiling = VK_IMAGE_TILING_OPTIMAL;
    ici.usage = VK_IMAGE_USAGE_SAMPLED_BIT;
    ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;

    r = vkCreateImage(device_, &ici, nullptr, &entry.image);
    if (r != VK_SUCCESS) { set_error("AHB vkCreateImage", r); destroy_imported_ahb(entry); return nullptr; }

    int32_t mt = find_memory_type(ahb_props.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    if (mt < 0) mt = find_memory_type(ahb_props.memoryTypeBits, 0);
    if (mt < 0) { set_error("AHB memory type not found", VK_ERROR_FEATURE_NOT_PRESENT); destroy_imported_ahb(entry); return nullptr; }

    VkImportAndroidHardwareBufferInfoANDROID import_info{};
    import_info.sType = VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID;
    import_info.buffer = ahb;

    VkMemoryDedicatedAllocateInfo ded_info{};
    ded_info.sType = VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO;
    ded_info.pNext = &import_info;
    ded_info.image = entry.image;

    VkMemoryAllocateInfo mai{};
    mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    mai.pNext = &ded_info;
    mai.allocationSize = ahb_props.allocationSize;
    mai.memoryTypeIndex = static_cast<uint32_t>(mt);

    r = vkAllocateMemory(device_, &mai, nullptr, &entry.memory);
    if (r != VK_SUCCESS) { set_error("AHB vkAllocateMemory", r); destroy_imported_ahb(entry); return nullptr; }

    r = vkBindImageMemory(device_, entry.image, entry.memory, 0);
    if (r != VK_SUCCESS) { set_error("AHB vkBindImageMemory", r); destroy_imported_ahb(entry); return nullptr; }

    VkSamplerYcbcrConversionCreateInfo ycbcr_ci{};
    ycbcr_ci.sType = VK_STRUCTURE_TYPE_SAMPLER_YCBCR_CONVERSION_CREATE_INFO;
    ycbcr_ci.pNext = (fmt_props.format == VK_FORMAT_UNDEFINED) ? &ext_fmt : nullptr;
    ycbcr_ci.format = fmt_props.format;
    ycbcr_ci.ycbcrModel = fmt_props.suggestedYcbcrModel;
    ycbcr_ci.ycbcrRange = fmt_props.suggestedYcbcrRange;
    ycbcr_ci.components = fmt_props.samplerYcbcrConversionComponents;
    ycbcr_ci.xChromaOffset = fmt_props.suggestedXChromaOffset;
    ycbcr_ci.yChromaOffset = fmt_props.suggestedYChromaOffset;
    ycbcr_ci.chromaFilter = VK_FILTER_NEAREST;
    ycbcr_ci.forceExplicitReconstruction = VK_FALSE;

    r = vkCreateSamplerYcbcrConversion(device_, &ycbcr_ci, nullptr, &entry.ycbcr);
    if (r != VK_SUCCESS) { set_error("vkCreateSamplerYcbcrConversion", r); destroy_imported_ahb(entry); return nullptr; }

    VkSamplerYcbcrConversionInfo ycbcr_info{};
    ycbcr_info.sType = VK_STRUCTURE_TYPE_SAMPLER_YCBCR_CONVERSION_INFO;
    ycbcr_info.conversion = entry.ycbcr;

    VkSamplerCreateInfo sci{};
    sci.sType = VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO;
    sci.pNext = &ycbcr_info;
    sci.magFilter = VK_FILTER_NEAREST;
    sci.minFilter = VK_FILTER_NEAREST;
    sci.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
    sci.addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    sci.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    sci.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    sci.unnormalizedCoordinates = VK_FALSE;

    r = vkCreateSampler(device_, &sci, nullptr, &entry.sampler);
    if (r != VK_SUCCESS) { set_error("AHB vkCreateSampler", r); destroy_imported_ahb(entry); return nullptr; }

    VkImageViewCreateInfo ivci{};
    ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
    ivci.pNext = &ycbcr_info;
    ivci.image = entry.image;
    ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
    ivci.format = fmt_props.format;
    ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};

    r = vkCreateImageView(device_, &ivci, nullptr, &entry.view);
    if (r != VK_SUCCESS) { set_error("AHB vkCreateImageView", r); destroy_imported_ahb(entry); return nullptr; }

    VkDescriptorSetLayoutBinding b[3]{};
    b[0].binding = 0;
    b[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    b[0].descriptorCount = 1;
    b[0].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;
    b[0].pImmutableSamplers = &entry.sampler;

    b[1].binding = 1;
    b[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    b[1].descriptorCount = 1;
    b[1].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;

    b[2].binding = 2;
    b[2].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    b[2].descriptorCount = 1;
    b[2].stageFlags = VK_SHADER_STAGE_COMPUTE_BIT;

    VkDescriptorSetLayoutCreateInfo dslci{};
    dslci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    dslci.bindingCount = 3;
    dslci.pBindings = b;
    r = vkCreateDescriptorSetLayout(device_, &dslci, nullptr, &entry.dsl);
    if (r != VK_SUCCESS) { set_error("AHB dsl", r); destroy_imported_ahb(entry); return nullptr; }

    VkPushConstantRange pcr{VK_SHADER_STAGE_COMPUTE_BIT, 0, 16 * sizeof(int32_t)};
    VkPipelineLayoutCreateInfo plci{};
    plci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    plci.setLayoutCount = 1;
    plci.pSetLayouts = &entry.dsl;
    plci.pushConstantRangeCount = 1;
    plci.pPushConstantRanges = &pcr;
    r = vkCreatePipelineLayout(device_, &plci, nullptr, &entry.layout);
    if (r != VK_SUCCESS) { set_error("AHB pipeline layout", r); destroy_imported_ahb(entry); return nullptr; }

    VkComputePipelineCreateInfo cpci{};
    cpci.sType = VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO;
    cpci.stage.sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    cpci.stage.stage = VK_SHADER_STAGE_COMPUTE_BIT;
    cpci.stage.module = extract_shader_;
    cpci.stage.pName = "main";
    cpci.layout = entry.layout;
    r = vkCreateComputePipelines(device_, VK_NULL_HANDLE, 1, &cpci, nullptr, &entry.pipeline);
    if (r != VK_SUCCESS) { set_error("AHB compute pipeline", r); destroy_imported_ahb(entry); return nullptr; }

    VkDescriptorPoolSize sizes[2] = {
        {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 1},
        {VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 2},
    };
    VkDescriptorPoolCreateInfo dpci{};
    dpci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
    dpci.maxSets = 1;
    dpci.poolSizeCount = 2;
    dpci.pPoolSizes = sizes;
    r = vkCreateDescriptorPool(device_, &dpci, nullptr, &entry.dpool);
    if (r != VK_SUCCESS) { set_error("AHB dpool", r); destroy_imported_ahb(entry); return nullptr; }

    VkDescriptorSetAllocateInfo dsai{};
    dsai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
    dsai.descriptorPool = entry.dpool;
    dsai.descriptorSetCount = 1;
    dsai.pSetLayouts = &entry.dsl;
    r = vkAllocateDescriptorSets(device_, &dsai, &entry.dset);
    if (r != VK_SUCCESS) { set_error("AHB dset", r); destroy_imported_ahb(entry); return nullptr; }

    VkDescriptorImageInfo dii{};
    dii.imageView = entry.view;
    dii.imageLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;

    VkDescriptorBufferInfo bi_lum{buf_lum_.buffer, 0, VK_WHOLE_SIZE};
    VkDescriptorBufferInfo bi_yuv{buf_yuv_.buffer, 0, VK_WHOLE_SIZE};

    VkWriteDescriptorSet wr[3]{};
    wr[0].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    wr[0].dstSet = entry.dset;
    wr[0].dstBinding = 0;
    wr[0].descriptorCount = 1;
    wr[0].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    wr[0].pImageInfo = &dii;

    wr[1].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    wr[1].dstSet = entry.dset;
    wr[1].dstBinding = 1;
    wr[1].descriptorCount = 1;
    wr[1].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    wr[1].pBufferInfo = &bi_lum;

    wr[2].sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    wr[2].dstSet = entry.dset;
    wr[2].dstBinding = 2;
    wr[2].descriptorCount = 1;
    wr[2].descriptorType = VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
    wr[2].pBufferInfo = &bi_yuv;

    vkUpdateDescriptorSets(device_, 3, wr, 0, nullptr);

    auto [ins_it, _] = ahb_cache_.emplace(ahb, entry);
    return &ins_it->second;
}

bool VkEngine::process_ahb_frame(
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
) {
    auto t0 = std::chrono::steady_clock::now();
    if (!ensure_working_buffers(roi.w, roi.h, run_letters)) {
        if (acquire_fence_fd >= 0) close(acquire_fence_fd);
        return false;
    }

    ImportedAhb* imp = get_or_import_ahb(ahb);
    if (!imp) {
        if (acquire_fence_fd >= 0) close(acquire_fence_fd);
        return false;
    }

    const int32_t n = roi.w * roi.h;
    const int32_t words = (n + 3) / 4;
    const int32_t cw = std::max(1, roi.w / 2);
    const int32_t ch = std::max(1, roi.h / 2);
    const int32_t cn = cw * ch;
    const int32_t c_words = (cn + 3) / 4;
    const int32_t u_word_off = words;
    const int32_t v_word_off = u_word_off + c_words;
    const int32_t u_byte_off = u_word_off * 4;
    const int32_t v_byte_off = v_word_off * 4;

    VkResult r = vkResetCommandBuffer(cmd_, 0);
    if (r != VK_SUCCESS) { set_error("vkResetCommandBuffer", r); return false; }

    VkCommandBufferBeginInfo bi{};
    bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    r = vkBeginCommandBuffer(cmd_, &bi);
    if (r != VK_SUCCESS) { set_error("vkBeginCommandBuffer", r); return false; }

    VkImageMemoryBarrier imb{};
    imb.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    imb.srcAccessMask = 0;
    imb.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    imb.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    imb.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    imb.srcQueueFamilyIndex = has_foreign_queue_ext_ ? VK_QUEUE_FAMILY_FOREIGN_EXT : VK_QUEUE_FAMILY_IGNORED;
    imb.dstQueueFamilyIndex = has_foreign_queue_ext_ ? queue_family_ : VK_QUEUE_FAMILY_IGNORED;
    imb.image = imp->image;
    imb.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    vkCmdPipelineBarrier(
        cmd_, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
        0, 0, nullptr, 0, nullptr, 1, &imb
    );

    vkCmdBindPipeline(cmd_, VK_PIPELINE_BIND_POINT_COMPUTE, imp->pipeline);
    vkCmdBindDescriptorSets(cmd_, VK_PIPELINE_BIND_POINT_COMPUTE, imp->layout, 0, 1, &imp->dset, 0, nullptr);

    int32_t epc0[16] = {
        roi.x, roi.y, roi.w, roi.h,
        frame_w, frame_h, roi.step, 0,
        cw, ch, u_word_off, v_word_off,
        run_classify ? 1 : 0, run_letters ? 1 : 0, 0, 0
    };
    vkCmdPushConstants(cmd_, imp->layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(epc0), epc0);
    vkCmdDispatch(cmd_, static_cast<uint32_t>((words + 63) / 64), 1, 1);

    if (run_letters) {
        int32_t epc1[16] = {
            roi.x, roi.y, roi.w, roi.h,
            frame_w, frame_h, roi.step, 1,
            cw, ch, u_word_off, v_word_off,
            0, 1, 0, 0
        };
        vkCmdPushConstants(cmd_, imp->layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(epc1), epc1);
        vkCmdDispatch(cmd_, static_cast<uint32_t>((c_words + 63) / 64), 1, 1);
    }

    VkMemoryBarrier comp_mb{};
    comp_mb.sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER;
    comp_mb.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
    comp_mb.dstAccessMask = VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_SHADER_WRITE_BIT;
    vkCmdPipelineBarrier(
        cmd_, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
        0, 1, &comp_mb, 0, nullptr, 0, nullptr
    );

    if (run_classify) {
        vkCmdBindPipeline(cmd_, VK_PIPELINE_BIND_POINT_COMPUTE, classify_.pipeline);
        vkCmdBindDescriptorSets(cmd_, VK_PIPELINE_BIND_POINT_COMPUTE, classify_.layout, 0, 1, &classify_.dset, 0, nullptr);
        int32_t cpc[12] = {
            roi.w, roi.h, n, c_cfg.ridge_radius,
            c_cfg.bright_high, c_cfg.contrast_high, c_cfg.bright_low, c_cfg.contrast_low,
            c_cfg.invert, std::max(1, c_cfg.min_radius), 0, 0
        };
        vkCmdPushConstants(cmd_, classify_.layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(cpc), cpc);
        vkCmdDispatch(cmd_, static_cast<uint32_t>((words + 63) / 64), 1, 1);
    }

    if (run_letters) {
        vkCmdBindPipeline(cmd_, VK_PIPELINE_BIND_POINT_COMPUTE, letters_.pipeline);
        vkCmdBindDescriptorSets(cmd_, VK_PIPELINE_BIND_POINT_COMPUTE, letters_.layout, 0, 1, &letters_.dset, 0, nullptr);
        for (int32_t pass = 0; pass < 6; ++pass) {
            int32_t lpc[16] = {
                roi.w, roi.h, n, pass,
                l_cfg.outline, l_cfg.fill, l_cfg.speck, l_cfg.tallest,
                l_cfg.largest, cw, ch, u_byte_off,
                v_byte_off, l_cfg.valley, l_cfg.valley_cap, 0
            };
            vkCmdPushConstants(cmd_, letters_.layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(lpc), lpc);
            vkCmdDispatch(cmd_, static_cast<uint32_t>((n + 63) / 64), 1, 1);
            vkCmdPipelineBarrier(
                cmd_, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,
                0, 1, &comp_mb, 0, nullptr, 0, nullptr
            );
        }
    }

    VkMemoryBarrier host_mb{};
    host_mb.sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER;
    host_mb.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
    host_mb.dstAccessMask = VK_ACCESS_HOST_READ_BIT;
    vkCmdPipelineBarrier(
        cmd_, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_HOST_BIT,
        0, 1, &host_mb, 0, nullptr, 0, nullptr
    );

    r = vkEndCommandBuffer(cmd_);
    if (r != VK_SUCCESS) { set_error("vkEndCommandBuffer", r); return false; }

    bool use_wait_sem = false;
    if (acquire_fence_fd >= 0) {
        if (has_sync_fd_ext_ && pfn_import_sem_fd_ && acquire_sem_) {
            VkImportSemaphoreFdInfoKHR imp_sem{};
            imp_sem.sType = VK_STRUCTURE_TYPE_IMPORT_SEMAPHORE_FD_INFO_KHR;
            imp_sem.semaphore = acquire_sem_;
            imp_sem.flags = VK_SEMAPHORE_IMPORT_TEMPORARY_BIT;
            imp_sem.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
            imp_sem.fd = acquire_fence_fd;
            if (pfn_import_sem_fd_(device_, &imp_sem) == VK_SUCCESS) {
                use_wait_sem = true;
            } else {
                close(acquire_fence_fd);
            }
        } else {
            close(acquire_fence_fd);
        }
    }

    VkPipelineStageFlags wait_stage = VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT;
    VkSubmitInfo si{};
    si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    si.waitSemaphoreCount = use_wait_sem ? 1u : 0u;
    si.pWaitSemaphores = use_wait_sem ? &acquire_sem_ : nullptr;
    si.pWaitDstStageMask = use_wait_sem ? &wait_stage : nullptr;
    si.commandBufferCount = 1;
    si.pCommandBuffers = &cmd_;

    r = vkQueueSubmit(queue_, 1, &si, fence_);
    if (r != VK_SUCCESS) { set_error("vkQueueSubmit", r); return false; }

    r = vkWaitForFences(device_, 1, &fence_, VK_TRUE, 5'000'000'000ULL);
    vkResetFences(device_, 1, &fence_);
    if (r != VK_SUCCESS) { set_error("vkWaitForFences", r); return false; }

    out_classes.clear();
    if (run_classify) {
        if (!buf_cls_.coherent) {
            VkMappedMemoryRange rng{VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE, nullptr, buf_cls_.memory, 0, VK_WHOLE_SIZE};
            vkInvalidateMappedMemoryRanges(device_, 1, &rng);
        }
        out_classes.resize(static_cast<size_t>(n));
        std::memcpy(out_classes.data(), buf_cls_.mapped, static_cast<size_t>(n));
    }

    out_boxes.clear();
    if (run_letters) {
        for (const auto* b : {&buf_lab_, &buf_st_}) {
            if (!b->coherent) {
                VkMappedMemoryRange rng{VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE, nullptr, b->memory, 0, VK_WHOLE_SIZE};
                vkInvalidateMappedMemoryRanges(device_, 1, &rng);
            }
        }
        const auto* lab = static_cast<const int32_t*>(buf_lab_.mapped);
        const auto* st = static_cast<const int32_t*>(buf_st_.mapped);
        for (int32_t i = 0; i < n; ++i) {
            if (lab[i] == i) {
                const int32_t s = i * 7;
                out_boxes.push_back(CompactGlyphBox{
                    .root_id = i,
                    .min_x = st[s + 0],
                    .max_x = st[s + 1],
                    .min_y = st[s + 2],
                    .max_y = st[s + 3],
                    .pixel_count = st[s + 4],
                    .sum_luma = st[s + 5],
                });
            }
        }
    }

    auto t1 = std::chrono::steady_clock::now();
    out_gpu_ns = static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::nanoseconds>(t1 - t0).count());
    return true;
}
#endif

bool VkEngine::classify_host_luma(
    const uint8_t* luma, int32_t w, int32_t h, const ClassifyConfig& c_cfg, std::vector<uint8_t>& out_classes
) {
    if (!luma || w <= 0 || h <= 0) return false;
    if (!ensure_working_buffers(w, h, false)) return false;

    const int32_t n = w * h;
    const int32_t words = (n + 3) / 4;
    const VkDeviceSize bytes = static_cast<VkDeviceSize>(words) * 4;
    std::memcpy(buf_lum_.mapped, luma, static_cast<size_t>(n));
    if (bytes > static_cast<VkDeviceSize>(n)) {
        std::memset(static_cast<uint8_t*>(buf_lum_.mapped) + n, 0, static_cast<size_t>(bytes - n));
    }

    VkResult r = vkResetCommandBuffer(cmd_, 0);
    if (r != VK_SUCCESS) { set_error("vkResetCommandBuffer", r); return false; }

    VkCommandBufferBeginInfo bi{};
    bi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    if (vkBeginCommandBuffer(cmd_, &bi) != VK_SUCCESS) return false;

    vkCmdBindPipeline(cmd_, VK_PIPELINE_BIND_POINT_COMPUTE, classify_.pipeline);
    vkCmdBindDescriptorSets(cmd_, VK_PIPELINE_BIND_POINT_COMPUTE, classify_.layout, 0, 1, &classify_.dset, 0, nullptr);
    int32_t pc[12] = {
        w, h, n, c_cfg.ridge_radius,
        c_cfg.bright_high, c_cfg.contrast_high, c_cfg.bright_low, c_cfg.contrast_low,
        c_cfg.invert, std::max(1, c_cfg.min_radius), 0, 0
    };
    vkCmdPushConstants(cmd_, classify_.layout, VK_SHADER_STAGE_COMPUTE_BIT, 0, sizeof(pc), pc);
    vkCmdDispatch(cmd_, static_cast<uint32_t>((words + 63) / 64), 1, 1);

    VkMemoryBarrier mb{};
    mb.sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER;
    mb.srcAccessMask = VK_ACCESS_SHADER_WRITE_BIT;
    mb.dstAccessMask = VK_ACCESS_HOST_READ_BIT;
    vkCmdPipelineBarrier(cmd_, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_HOST_BIT, 0, 1, &mb, 0, nullptr, 0, nullptr);

    if (vkEndCommandBuffer(cmd_) != VK_SUCCESS) return false;

    VkSubmitInfo si{};
    si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    si.commandBufferCount = 1;
    si.pCommandBuffers = &cmd_;
    r = vkQueueSubmit(queue_, 1, &si, fence_);
    if (r != VK_SUCCESS) { set_error("vkQueueSubmit", r); return false; }

    r = vkWaitForFences(device_, 1, &fence_, VK_TRUE, 5'000'000'000ULL);
    vkResetFences(device_, 1, &fence_);
    if (r != VK_SUCCESS) { set_error("vkWaitForFences", r); return false; }

    if (!buf_cls_.coherent) {
        VkMappedMemoryRange rng{VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE, nullptr, buf_cls_.memory, 0, VK_WHOLE_SIZE};
        vkInvalidateMappedMemoryRanges(device_, 1, &rng);
    }

    out_classes.resize(static_cast<size_t>(n));
    std::memcpy(out_classes.data(), buf_cls_.mapped, static_cast<size_t>(n));
    return true;
}

void VkEngine::destroy() {
    if (device_) {
        vkDeviceWaitIdle(device_);
#if defined(__ANDROID__)
        for (auto& [_, e] : ahb_cache_) destroy_imported_ahb(e);
        ahb_cache_.clear();
        if (acquire_sem_) { vkDestroySemaphore(device_, acquire_sem_, nullptr); acquire_sem_ = VK_NULL_HANDLE; }
#endif
        destroy_buffer(buf_lum_);
        destroy_buffer(buf_cls_);
        destroy_buffer(buf_yuv_);
        destroy_buffer(buf_argb_);
        destroy_buffer(buf_lab_);
        destroy_buffer(buf_st_);

        auto free_unit = [this](PipelineUnit& u) {
            if (u.dpool) vkDestroyDescriptorPool(device_, u.dpool, nullptr);
            if (u.pipeline) vkDestroyPipeline(device_, u.pipeline, nullptr);
            if (u.layout) vkDestroyPipelineLayout(device_, u.layout, nullptr);
            if (u.dsl) vkDestroyDescriptorSetLayout(device_, u.dsl, nullptr);
            if (u.shader) vkDestroyShaderModule(device_, u.shader, nullptr);
            u = {};
        };
        free_unit(classify_);
        free_unit(letters_);
        if (extract_shader_) { vkDestroyShaderModule(device_, extract_shader_, nullptr); extract_shader_ = VK_NULL_HANDLE; }
        if (fence_) { vkDestroyFence(device_, fence_, nullptr); fence_ = VK_NULL_HANDLE; }
        if (cmd_pool_) { vkDestroyCommandPool(device_, cmd_pool_, nullptr); cmd_pool_ = VK_NULL_HANDLE; }
        vkDestroyDevice(device_, nullptr);
        device_ = VK_NULL_HANDLE;
    }
    if (instance_) {
        vkDestroyInstance(instance_, nullptr);
        instance_ = VK_NULL_HANDLE;
    }
}

} // namespace hardsub
