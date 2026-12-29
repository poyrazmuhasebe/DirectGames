// Engines that draw with Vulkan. They get an instance and a device; each finished picture is copied into one of a few
// buffers OpenGL can read, too, so that everything that happens to a picture afterwards is the same as for the others.
#pragma once
#define VK_NO_PROTOTYPES
#define VK_USE_PLATFORM_ANDROID_KHR
#include <vulkan/vulkan.h>
#include "include/libretro.h"
#include "include/libretro_vulkan.h"
#include "gl.h"
#include <dlfcn.h>
#include <media/NdkImageReader.h>
#include <mutex>
#include <set>

#define DG_INSTANCE(X) X(vkDestroyInstance) X(vkEnumeratePhysicalDevices) X(vkGetPhysicalDeviceProperties) X(vkGetPhysicalDeviceFeatures) X(vkGetPhysicalDeviceQueueFamilyProperties) X(vkGetPhysicalDeviceMemoryProperties) X(vkEnumerateDeviceExtensionProperties) X(vkCreateDevice) X(vkGetDeviceProcAddr)
#define DG_DEVICE(X) X(vkDestroyDevice) X(vkGetDeviceQueue) X(vkDeviceWaitIdle) X(vkQueueSubmit) X(vkCreateCommandPool) X(vkDestroyCommandPool) X(vkAllocateCommandBuffers) X(vkBeginCommandBuffer) X(vkEndCommandBuffer) X(vkResetCommandBuffer) \
    X(vkCmdPipelineBarrier) X(vkCmdBlitImage) X(vkCreateFence) X(vkDestroyFence) X(vkWaitForFences) X(vkResetFences) X(vkCreateSemaphore) X(vkDestroySemaphore) X(vkGetSemaphoreFdKHR) \
    X(vkCreateImage) X(vkDestroyImage) X(vkAllocateMemory) X(vkFreeMemory) X(vkBindImageMemory) X(vkGetAndroidHardwareBufferPropertiesANDROID)

class Vk {
    static constexpr unsigned N = 3;
    static constexpr unsigned BUFFERS = 4;
    Gl& gl;
    PFN_vkGetInstanceProcAddr gipa = nullptr;
#define X(f) PFN_##f f = nullptr;
    DG_INSTANCE(X) DG_DEVICE(X)
#undef X
    VkInstance instance = VK_NULL_HANDLE;
    retro_vulkan_context c{};
    const retro_hw_render_context_negotiation_interface_vulkan* deal = nullptr;
    std::recursive_mutex queue;
    VkCommandPool pool = VK_NULL_HANDLE;
    VkCommandBuffer copy[N]{};
    VkFence fence[N]{};
    bool waits[N]{};
    unsigned turn = 0;
    struct Target { AHardwareBuffer* buffer = nullptr; VkImage image = VK_NULL_HANDLE; VkDeviceMemory memory = VK_NULL_HANDLE; VkSemaphore done = VK_NULL_HANDLE; Gl::Shared gl; } targets[BUFFERS];
    int width = 0, height = 0;
    unsigned next = 0;
    // What the engine has handed over for this picture.
    retro_vulkan_image image{}; bool given = false;
    std::vector<VkSemaphore> before;
    std::vector<VkCommandBuffer> commands;
    VkSemaphore signal = VK_NULL_HANDLE;
    uint32_t family = 0;
    void* library = nullptr;

    struct Module { uint32_t tag; uint16_t a, b; const char *id, *name, *author; struct { int (*open)(const Module*, const char*, void**); }* methods; };
    struct Hardware { uint32_t tag, version; const void* module; uint64_t reserved[12]; const void* close; const void* extensions; const void* create; PFN_vkGetInstanceProcAddr get; };

    static const std::vector<const char*>& wanted() {
        static const std::vector<const char*> v = {"VK_KHR_external_memory", "VK_KHR_external_semaphore", "VK_KHR_external_semaphore_fd", "VK_ANDROID_external_memory_android_hardware_buffer", "VK_EXT_queue_family_foreign", "VK_KHR_sampler_ycbcr_conversion", "VK_KHR_dedicated_allocation", "VK_KHR_get_memory_requirements2", "VK_KHR_bind_memory2", "VK_KHR_maintenance1", "VK_KHR_swapchain"};
        return v;
    }
    std::vector<std::string> has;
    void look(VkPhysicalDevice g) { uint32_t n = 0; vkEnumerateDeviceExtensionProperties(g, nullptr, &n, nullptr); std::vector<VkExtensionProperties> e(n); vkEnumerateDeviceExtensionProperties(g, nullptr, &n, e.data()); has.clear(); for (auto& x : e) has.emplace_back(x.extensionName); }
    std::vector<const char*> usable() { std::vector<const char*> v; for (auto w : wanted()) for (auto& h : has) if (h == w) v.push_back(w); return v; }

    // Engines that make their device themselves hand us what they want; ours comes on top.
    static VkInstance wrapInstance(void* me, const VkInstanceCreateInfo* i) {
        auto& v = *static_cast<Vk*>(me);
        VkInstanceCreateInfo info = *i; std::vector<const char*> e;
        // The window part belongs to us, and a driver opened as a file does not know it.
        for (uint32_t k = 0; k < i->enabledExtensionCount; k++) if (!strstr(i->ppEnabledExtensionNames[k], "surface") || v.library == nullptr) e.push_back(i->ppEnabledExtensionNames[k]);
        if (!v.library) for (auto w : {"VK_KHR_surface", "VK_KHR_android_surface"}) { bool there = false; for (auto x : e) there |= !strcmp(x, w); if (!there) e.push_back(w); }
        info.ppEnabledExtensionNames = e.data(); info.enabledExtensionCount = static_cast<uint32_t>(e.size());
        VkInstance out = VK_NULL_HANDLE;
        auto make = reinterpret_cast<PFN_vkCreateInstance>(v.gipa(VK_NULL_HANDLE, "vkCreateInstance"));
        const VkResult r = make(&info, nullptr, &out);
        if (r != VK_SUCCESS) say("vulkan: no instance, %d", r);
        return r == VK_SUCCESS ? out : VK_NULL_HANDLE;
    }
    static VkDevice wrapDevice(VkPhysicalDevice g, void* me, const VkDeviceCreateInfo* i) {
        auto& v = *static_cast<Vk*>(me);
        v.look(g);
        VkDeviceCreateInfo info = *i; std::vector<const char*> e(i->ppEnabledExtensionNames, i->ppEnabledExtensionNames + i->enabledExtensionCount);
        for (auto w : v.usable()) { bool there = false; for (auto x : e) there |= !strcmp(x, w); if (!there) e.push_back(w); }
        info.ppEnabledExtensionNames = e.data(); info.enabledExtensionCount = static_cast<uint32_t>(e.size());
        VkDevice out = VK_NULL_HANDLE; const VkResult r = v.vkCreateDevice(g, &info, nullptr, &out);
        if (r != VK_SUCCESS) say("vulkan: no device, %d", r);
        return r == VK_SUCCESS ? out : VK_NULL_HANDLE;
    }

    // Some engines do not start without a surface, although they never draw into it: a small one nobody sees.
    AImageReader* unseen = nullptr; VkSurfaceKHR surface = VK_NULL_HANDLE;
    void unseenSurface() {
        auto make = library ? nullptr : reinterpret_cast<PFN_vkCreateAndroidSurfaceKHR>(gipa(instance, "vkCreateAndroidSurfaceKHR")); ANativeWindow* w = nullptr;
        if (!make || AImageReader_newWithUsage(16, 16, AIMAGE_FORMAT_PRIVATE, AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE, 3, &unseen) != AMEDIA_OK || AImageReader_getWindow(unseen, &w) != AMEDIA_OK) return;
        VkAndroidSurfaceCreateInfoKHR i{VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR}; i.window = w;
        if (make(instance, &i, nullptr, &surface) != VK_SUCCESS) surface = VK_NULL_HANDLE;
    }

    bool drop(const char* why) { say("vulkan: %s", why); return false; }

    bool make(Target& t, int w, int h) {
        AHardwareBuffer_Desc d{}; d.width = w; d.height = h; d.layers = 1; d.format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM; d.usage = AHARDWAREBUFFER_USAGE_GPU_FRAMEBUFFER | AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE;
        if (AHardwareBuffer_allocate(&d, &t.buffer)) return false;
        VkAndroidHardwareBufferPropertiesANDROID p{VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID};
        if (vkGetAndroidHardwareBufferPropertiesANDROID(c.device, t.buffer, &p)) return false;
        VkExternalMemoryImageCreateInfo ext{VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO}; ext.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
        VkImageCreateInfo i{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO, &ext}; i.imageType = VK_IMAGE_TYPE_2D; i.format = VK_FORMAT_R8G8B8A8_UNORM; i.extent = {uint32_t(w), uint32_t(h), 1}; i.mipLevels = i.arrayLayers = 1; i.samples = VK_SAMPLE_COUNT_1_BIT;
        i.tiling = VK_IMAGE_TILING_OPTIMAL; i.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
        if (vkCreateImage(c.device, &i, nullptr, &t.image)) return false;
        VkImportAndroidHardwareBufferInfoANDROID in{VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID}; in.buffer = t.buffer;
        VkMemoryDedicatedAllocateInfo only{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO, &in}; only.image = t.image;
        VkPhysicalDeviceMemoryProperties m; vkGetPhysicalDeviceMemoryProperties(c.gpu, &m); uint32_t type = 0;
        for (uint32_t k = 0; k < m.memoryTypeCount; k++) if (p.memoryTypeBits & 1u << k) { type = k; if (m.memoryTypes[k].propertyFlags & VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT) break; }
        VkMemoryAllocateInfo a{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO, &only}; a.allocationSize = p.allocationSize; a.memoryTypeIndex = type;
        if (vkAllocateMemory(c.device, &a, nullptr, &t.memory) || vkBindImageMemory(c.device, t.image, t.memory, 0)) return false;
        VkExportSemaphoreCreateInfo ex{VK_STRUCTURE_TYPE_EXPORT_SEMAPHORE_CREATE_INFO}; ex.handleTypes = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT;
        VkSemaphoreCreateInfo s{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO, &ex};
        if (vkCreateSemaphore(c.device, &s, nullptr, &t.done)) return false;
        t.gl = gl.import(t.buffer);
        return true;
    }
    void clear() {
        if (!c.device) return;
        { std::lock_guard l(queue); vkDeviceWaitIdle(c.device); }
        for (auto& t : targets) { gl.drop(t.gl); if (t.done) vkDestroySemaphore(c.device, t.done, nullptr); if (t.image) vkDestroyImage(c.device, t.image, nullptr); if (t.memory) vkFreeMemory(c.device, t.memory, nullptr); if (t.buffer) AHardwareBuffer_release(t.buffer); t = {}; }
        width = height = 0;
    }

public:
    retro_hw_render_interface_vulkan face{};
    explicit Vk(Gl& g) : gl(g) {}
    std::string name;

    void agree(const retro_hw_render_context_negotiation_interface_vulkan* d) { deal = d; }

    /** [driver]: a file, or empty for the phone's own. */
    bool start(const std::string& driver, void* (*open)(const char*)) {
        if (!driver.empty()) {
            void* l = open ? open(driver.c_str()) : nullptr;
            if (!l) l = dlopen(driver.c_str(), RTLD_NOW | RTLD_LOCAL);
            auto m = l ? static_cast<const Module*>(dlsym(l, "HMI")) : nullptr; Hardware* hw = nullptr;
            if (m && m->methods && m->methods->open(m, "vk0", reinterpret_cast<void**>(&hw)) == 0 && hw) { gipa = hw->get; library = l; }
            else say("vulkan: the chosen driver does not open (%s), the phone's own instead", dlerror());
        }
        if (!gipa) { void* l = dlopen("libvulkan.so", RTLD_NOW); if (l) gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(l, "vkGetInstanceProcAddr")); }
        if (!gipa) return drop("not there");
        const VkApplicationInfo* app = deal && deal->get_application_info ? deal->get_application_info() : nullptr;
        VkApplicationInfo mine{VK_STRUCTURE_TYPE_APPLICATION_INFO}; mine.pApplicationName = "DirectGames"; mine.apiVersion = VK_API_VERSION_1_1;
        if (!app) app = &mine;
        const bool second = deal && deal->interface_version >= 2;
        if (second && deal->create_instance) instance = deal->create_instance(gipa, app, wrapInstance, this);
        if (!instance) { VkInstanceCreateInfo i{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO}; VkApplicationInfo a = *app; if (a.apiVersion < VK_API_VERSION_1_1) a.apiVersion = VK_API_VERSION_1_1; i.pApplicationInfo = &a; instance = wrapInstance(this, &i); }
        if (!instance) return false;
#define X(f) f = reinterpret_cast<PFN_##f>(gipa(instance, #f));
        DG_INSTANCE(X)
#undef X
        uint32_t n = 0; vkEnumeratePhysicalDevices(instance, &n, nullptr); std::vector<VkPhysicalDevice> g(n); vkEnumeratePhysicalDevices(instance, &n, g.data());
        if (!n) return drop("no graphics chip");
        look(g[0]); unseenSurface();
        auto need = usable(); VkPhysicalDeviceFeatures none{};
        bool made = false;
        if (second && deal->create_device2) made = deal->create_device2(&c, instance, g[0], surface, gipa, wrapDevice, this);
        if (!made && deal && deal->create_device) { c = {}; made = deal->create_device(&c, instance, g[0], surface, gipa, need.data(), unsigned(need.size()), nullptr, 0, &none); }
        if (!made) {
            c = {}; c.gpu = g[0]; uint32_t q = 0; vkGetPhysicalDeviceQueueFamilyProperties(c.gpu, &q, nullptr); std::vector<VkQueueFamilyProperties> f(q); vkGetPhysicalDeviceQueueFamilyProperties(c.gpu, &q, f.data());
            for (uint32_t k = 0; k < q; k++) if ((f[k].queueFlags & (VK_QUEUE_GRAPHICS_BIT | VK_QUEUE_COMPUTE_BIT)) == (VK_QUEUE_GRAPHICS_BIT | VK_QUEUE_COMPUTE_BIT)) { c.queue_family_index = k; break; }
            const float one = 1; VkDeviceQueueCreateInfo qi{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO}; qi.queueFamilyIndex = c.queue_family_index; qi.queueCount = 1; qi.pQueuePriorities = &one;
            VkPhysicalDeviceFeatures all; vkGetPhysicalDeviceFeatures(c.gpu, &all); all.robustBufferAccess = VK_FALSE;
            VkDeviceCreateInfo d{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO}; d.queueCreateInfoCount = 1; d.pQueueCreateInfos = &qi; d.pEnabledFeatures = &all;
            c.device = wrapDevice(c.gpu, this, &d); if (!c.device) return false;
            reinterpret_cast<PFN_vkGetDeviceQueue>(vkGetDeviceProcAddr(c.device, "vkGetDeviceQueue"))(c.device, c.queue_family_index, 0, &c.queue);
        }
#define X(f) f = reinterpret_cast<PFN_##f>(vkGetDeviceProcAddr(c.device, #f)); if (!f) return drop("lacks " #f);
        DG_DEVICE(X)
#undef X
        VkPhysicalDeviceProperties p; vkGetPhysicalDeviceProperties(c.gpu, &p); name = p.deviceName;
        say("vulkan: %s, %u.%u, driver %x", p.deviceName, VK_API_VERSION_MAJOR(p.apiVersion), VK_API_VERSION_MINOR(p.apiVersion), p.driverVersion);
        VkCommandPoolCreateInfo pi{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO}; pi.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT; pi.queueFamilyIndex = c.queue_family_index; vkCreateCommandPool(c.device, &pi, nullptr, &pool);
        VkCommandBufferAllocateInfo ai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO}; ai.commandPool = pool; ai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY; ai.commandBufferCount = N; vkAllocateCommandBuffers(c.device, &ai, copy);
        VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO}; for (auto& f : fence) vkCreateFence(c.device, &fi, nullptr, &f);

        face.interface_type = RETRO_HW_RENDER_INTERFACE_VULKAN; face.interface_version = RETRO_HW_RENDER_INTERFACE_VULKAN_VERSION; face.handle = this;
        face.instance = instance; face.gpu = c.gpu; face.device = c.device; face.get_device_proc_addr = vkGetDeviceProcAddr; face.get_instance_proc_addr = gipa; face.queue = c.queue; face.queue_index = c.queue_family_index;
        face.set_image = [](void* h, const retro_vulkan_image* i, uint32_t n, const VkSemaphore* s, uint32_t f) { auto& v = *static_cast<Vk*>(h); v.given = i != nullptr; if (i) v.image = *i; v.before.assign(s, s + n); v.family = f; };
        face.get_sync_index = [](void* h) { return static_cast<Vk*>(h)->turn; };
        face.get_sync_index_mask = [](void*) { return (1u << N) - 1; };
        face.set_command_buffers = [](void* h, uint32_t n, const VkCommandBuffer* b) { static_cast<Vk*>(h)->commands.assign(b, b + n); };
        face.wait_sync_index = [](void* h) { static_cast<Vk*>(h)->wait(); };
        face.lock_queue = [](void* h) { static_cast<Vk*>(h)->queue.lock(); };
        face.unlock_queue = [](void* h) { static_cast<Vk*>(h)->queue.unlock(); };
        face.set_signal_semaphore = [](void* h, VkSemaphore s) { static_cast<Vk*>(h)->signal = s; };
        return true;
    }

    void wait() { if (waits[turn]) { vkWaitForFences(c.device, 1, &fence[turn], VK_TRUE, UINT64_MAX); } }

    /** The engine's picture as a texture; 0 when it gave none. */
    GLuint take(int w, int h) {
        if (!given) return 0;
        // An engine that reports a picture larger than its image would make us read beside it.
        if (w != width || h != height) {
            clear();
            for (auto& t : targets) if (!make(t, w, h)) { say("vulkan: no buffer of %dx%d", w, h); clear(); return 0; }
            width = w; height = h;
        }
        Target& t = targets[next]; next = (next + 1) % BUFFERS;
        if (t.gl.used) { glClientWaitSync(t.gl.used, GL_SYNC_FLUSH_COMMANDS_BIT, 1'000'000'000); glDeleteSync(t.gl.used); t.gl.used = nullptr; }
        wait();
        VkCommandBuffer b = copy[turn];
        VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO}; bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT; vkResetCommandBuffer(b, 0); vkBeginCommandBuffer(b, &bi);
        const auto& r = image.create_info.subresourceRange;
        const VkImageSubresourceRange whole{VK_IMAGE_ASPECT_COLOR_BIT, r.baseMipLevel, 1, r.baseArrayLayer, 1}, all{VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        const bool foreign = family != VK_QUEUE_FAMILY_IGNORED && family != c.queue_family_index;
        VkImageMemoryBarrier in[2]{{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER}, {VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER}};
        in[0].srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT; in[0].dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT; in[0].oldLayout = image.image_layout; in[0].newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL; in[0].srcQueueFamilyIndex = foreign ? family : VK_QUEUE_FAMILY_IGNORED; in[0].dstQueueFamilyIndex = foreign ? c.queue_family_index : VK_QUEUE_FAMILY_IGNORED; in[0].image = image.create_info.image; in[0].subresourceRange = whole;
        in[1].dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT; in[1].oldLayout = VK_IMAGE_LAYOUT_UNDEFINED; in[1].newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL; in[1].srcQueueFamilyIndex = in[1].dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED; in[1].image = t.image; in[1].subresourceRange = all;
        vkCmdPipelineBarrier(b, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, nullptr, 0, nullptr, 2, in);
        VkImageBlit k{}; k.srcSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, r.baseMipLevel, r.baseArrayLayer, 1}; k.dstSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1}; k.srcOffsets[1] = k.dstOffsets[1] = {w, h, 1};
        vkCmdBlitImage(b, image.create_info.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, t.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &k, VK_FILTER_NEAREST);
        std::swap(in[0].oldLayout, in[0].newLayout); std::swap(in[0].srcQueueFamilyIndex, in[0].dstQueueFamilyIndex); in[0].srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT; in[0].dstAccessMask = VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT;
        in[1].srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT; in[1].dstAccessMask = 0; in[1].oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL; in[1].newLayout = VK_IMAGE_LAYOUT_GENERAL; in[1].srcQueueFamilyIndex = c.queue_family_index; in[1].dstQueueFamilyIndex = VK_QUEUE_FAMILY_FOREIGN_EXT;
        vkCmdPipelineBarrier(b, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, 0, nullptr, 0, nullptr, 2, in);
        vkEndCommandBuffer(b);
        commands.push_back(b);
        std::vector<VkPipelineStageFlags> at(before.size(), VK_PIPELINE_STAGE_ALL_COMMANDS_BIT); std::vector<VkSemaphore> after{t.done}; if (signal) after.push_back(signal);
        VkSubmitInfo s{VK_STRUCTURE_TYPE_SUBMIT_INFO}; s.waitSemaphoreCount = uint32_t(before.size()); s.pWaitSemaphores = before.data(); s.pWaitDstStageMask = at.data(); s.commandBufferCount = uint32_t(commands.size()); s.pCommandBuffers = commands.data(); s.signalSemaphoreCount = uint32_t(after.size()); s.pSignalSemaphores = after.data();
        vkResetFences(c.device, 1, &fence[turn]);
        VkResult ok; { std::lock_guard l(queue); ok = vkQueueSubmit(c.queue, 1, &s, fence[turn]); }
        waits[turn] = ok == VK_SUCCESS; commands.clear(); before.clear(); signal = VK_NULL_HANDLE; turn = (turn + 1) % N;
        if (ok != VK_SUCCESS) { if (failed++ < 5) say("vulkan: a picture is lost, %d", ok); return 0; }
        VkSemaphoreGetFdInfoKHR f{VK_STRUCTURE_TYPE_SEMAPHORE_GET_FD_INFO_KHR}; f.semaphore = t.done; f.handleType = VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_SYNC_FD_BIT; int fd = -1;
        if (vkGetSemaphoreFdKHR(c.device, &f, &fd) == VK_SUCCESS) gl.after(fd);
        now = &t;
        return t.gl.texture;
    }
    int failed = 0;
    Target* now = nullptr;
    /** After the picture was drawn: from when on its buffer may be written again. */
    void drawn() { if (now && !now->gl.used) now->gl.used = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0); }

    void stop() {
        if (!c.device) return;
        clear();
        for (auto& f : fence) if (f) vkDestroyFence(c.device, f, nullptr);
        if (pool) vkDestroyCommandPool(c.device, pool, nullptr);
        if (deal && deal->destroy_device) deal->destroy_device();
        vkDestroyDevice(c.device, nullptr);
        if (surface) { if (auto d = reinterpret_cast<PFN_vkDestroySurfaceKHR>(gipa(instance, "vkDestroySurfaceKHR"))) d(instance, surface, nullptr); }
        if (unseen) AImageReader_delete(unseen);
        vkDestroyInstance(instance, nullptr); c = {};
    }
};
