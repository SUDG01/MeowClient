package cn.sux1ng.client.render.vulkan;

import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFWVulkan;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.KHRPortabilityEnumeration;
import org.lwjgl.vulkan.KHRSurface;
import org.lwjgl.vulkan.KHRSwapchain;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VK11;
import org.lwjgl.vulkan.VkApplicationInfo;
import org.lwjgl.vulkan.VkBufferCreateInfo;
import org.lwjgl.vulkan.VkBufferMemoryBarrier;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkCommandBufferAllocateInfo;
import org.lwjgl.vulkan.VkCommandBufferBeginInfo;
import org.lwjgl.vulkan.VkCommandPoolCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkDeviceCreateInfo;
import org.lwjgl.vulkan.VkDeviceQueueCreateInfo;
import org.lwjgl.vulkan.VkExtensionProperties;
import org.lwjgl.vulkan.VkFenceCreateInfo;
import org.lwjgl.vulkan.VkImageCreateInfo;
import org.lwjgl.vulkan.VkImageMemoryBarrier;
import org.lwjgl.vulkan.VkImageViewCreateInfo;
import org.lwjgl.vulkan.VkInstance;
import org.lwjgl.vulkan.VkInstanceCreateInfo;
import org.lwjgl.vulkan.VkMemoryAllocateInfo;
import org.lwjgl.vulkan.VkMemoryRequirements;
import org.lwjgl.vulkan.VkPhysicalDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceFeatures;
import org.lwjgl.vulkan.VkPhysicalDeviceMemoryProperties;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkQueue;
import org.lwjgl.vulkan.VkQueueFamilyProperties;
import org.lwjgl.vulkan.VkSemaphoreCreateInfo;
import org.lwjgl.vulkan.VkSubmitInfo;
import org.lwjgl.vulkan.VkSurfaceCapabilitiesKHR;
import org.lwjgl.vulkan.VkSurfaceFormatKHR;
import org.lwjgl.vulkan.VkSwapchainCreateInfoKHR;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;

/**
 * Owns the Vulkan 1.1+ instance, physical/logical device, graphics queue, swapchain (windowed mode),
 * and frame synchronization primitives. Supports both GLFW windowed mode and headless offscreen mode.
 */
public final class VkContext {
    public static final int MAX_FRAMES_IN_FLIGHT = 3;
    // Scene and mask attachments use LOAD when a pass resumes after uploads or post-processing.
    static final int COLOR_ACCESS = VK10.VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
    static final int DEPTH_ACCESS = VK10.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK10.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT;
    static final int DEPTH_STAGES = VK10.VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK10.VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT;

    static {
        org.lwjgl.system.Configuration.STACK_SIZE.set(256);
    }

    public VkInstance instance;
    public VkPhysicalDevice physicalDevice;
    public VkDevice device;
    public VkQueue graphicsQueue;
    public int graphicsQueueFamily = -1;
    public long commandPool;
    public long surface;
    public boolean headless;

    public String gpuName = "GPU";
    public String gpuVendor = "GPU";
    public String apiVersionString = "1.1";
    public long minUboAlignment = 256;
    public boolean supportsWideLines;
    public float maxLineWidth = 1f;
    public boolean supportsAnisotropy;
    public float maxAnisotropy = 1f;
    public boolean supportsMultiDrawIndirect;
    public int maxImageDimension2D = 16384;

    // Swapchain (windowed mode only)
    public long swapchain;
    public int swapchainFormat = VK10.VK_FORMAT_B8G8R8A8_UNORM;
    public int swapchainWidth;
    public int swapchainHeight;
    public long[] swapchainImages = new long[0];
    public long[] swapchainImageViews = new long[0];
    public String presentModeName = "OFFSCREEN";
    public boolean vsyncEnabled;
    public int swapchainGeneration;

    // Per-frame command buffers and sync objects
    public final VkCommandBuffer[] commandBuffers = new VkCommandBuffer[MAX_FRAMES_IN_FLIGHT];
    public final long[] inFlightFences = new long[MAX_FRAMES_IN_FLIGHT];
    public final long[] imageAvailableSemaphores = new long[MAX_FRAMES_IN_FLIGHT];
    /** Presentation may still be waiting after a frame fence signals. Reuse only on image reacquisition. */
    public long[] renderFinishedSemaphores = new long[0];
    public int currentFrame;
    public long frameCounter;

    private VkPhysicalDeviceMemoryProperties memProps;
    private boolean initialized;

    public boolean isInitialized() {
        return initialized;
    }

    public void initWindowed(long glfwWindow, int width, int height, boolean vsync) {
        if (initialized) return;
        this.headless = false;
        this.vsyncEnabled = vsync;
        createInstance(true);
        createSurface(glfwWindow);
        pickPhysicalDevice(true);
        createLogicalDevice(true);
        createCommandPoolAndSync();
        createSwapchain(Math.max(1, width), Math.max(1, height));
        this.initialized = true;
    }

    public void initHeadless(int width, int height) {
        if (initialized) return;
        this.headless = true;
        this.swapchainWidth = Math.max(1, width);
        this.swapchainHeight = Math.max(1, height);
        createInstance(false);
        pickPhysicalDevice(false);
        createLogicalDevice(false);
        createCommandPoolAndSync();
        this.initialized = true;
    }

    private void createInstance(boolean withSurface) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkApplicationInfo app = VkApplicationInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_APPLICATION_INFO)
                    .pApplicationName(stack.UTF8("MeowClient Vulkan"))
                    .applicationVersion(VK10.VK_MAKE_VERSION(1, 8, 9))
                    .pEngineName(stack.UTF8("MeowVulkan"))
                    .engineVersion(VK10.VK_MAKE_VERSION(1, 0, 0))
                    .apiVersion(VK11.VK_API_VERSION_1_1);

            PointerBuffer required = withSurface ? GLFWVulkan.glfwGetRequiredInstanceExtensions() : null;
            int count = required != null ? required.remaining() : 0;

            boolean portability = hasInstanceExtension(KHRPortabilityEnumeration.VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME);
            PointerBuffer exts = stack.mallocPointer(count + (portability ? 1 : 0));
            if (required != null) {
                for (int i = 0; i < count; i++) exts.put(required.get(i));
            }
            if (portability) {
                exts.put(stack.UTF8(KHRPortabilityEnumeration.VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME));
            }
            exts.flip();

            VkInstanceCreateInfo ci = VkInstanceCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO)
                    .pApplicationInfo(app)
                    .ppEnabledExtensionNames(exts);
            if (portability) {
                ci.flags(KHRPortabilityEnumeration.VK_INSTANCE_CREATE_ENUMERATE_PORTABILITY_BIT_KHR);
            }

            PointerBuffer pInst = stack.mallocPointer(1);
            check(VK10.vkCreateInstance(ci, null, pInst), "vkCreateInstance");
            this.instance = new VkInstance(pInst.get(0), ci);
        }
    }

    private static boolean hasInstanceExtension(String name) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer count = stack.callocInt(1);
            if (VK10.vkEnumerateInstanceExtensionProperties((ByteBuffer) null, count, null) != VK10.VK_SUCCESS) {
                return false;
            }
            VkExtensionProperties.Buffer props = VkExtensionProperties.calloc(count.get(0));
            try {
                VK10.vkEnumerateInstanceExtensionProperties((ByteBuffer) null, count, props);
                for (int i = 0; i < props.capacity(); i++) {
                    if (name.equals(props.get(i).extensionNameString())) return true;
                }
            } finally {
                props.free();
            }
        }
        return false;
    }

    private void createSurface(long glfwWindow) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer pSurf = stack.mallocLong(1);
            check(GLFWVulkan.glfwCreateWindowSurface(instance, glfwWindow, null, pSurf), "glfwCreateWindowSurface");
            this.surface = pSurf.get(0);
        }
    }

    private void pickPhysicalDevice(boolean requirePresent) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer count = stack.callocInt(1);
            check(VK10.vkEnumeratePhysicalDevices(instance, count, null), "vkEnumeratePhysicalDevices");
            if (count.get(0) == 0) {
                throw new IllegalStateException("No Vulkan physical devices found");
            }
            PointerBuffer devs = stack.mallocPointer(count.get(0));
            check(VK10.vkEnumeratePhysicalDevices(instance, count, devs), "vkEnumeratePhysicalDevices(list)");

            VkPhysicalDevice best = null;
            int bestFamily = -1;
            int bestScore = -1;

            for (int i = 0; i < devs.capacity(); i++) {
                VkPhysicalDevice pd = new VkPhysicalDevice(devs.get(i), instance);
                int family = findGraphicsQueueFamily(pd, requirePresent);
                if (family < 0) continue;
                VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.calloc(stack);
                VK10.vkGetPhysicalDeviceProperties(pd, props);
                int score = 100;
                if (props.deviceType() == VK10.VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) score += 1000;
                else if (props.deviceType() == VK10.VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU) score += 300;
                if (score > bestScore) {
                    bestScore = score;
                    best = pd;
                    bestFamily = family;
                }
            }
            if (best == null) {
                throw new IllegalStateException("No suitable Vulkan graphics GPU found");
            }
            this.physicalDevice = best;
            this.graphicsQueueFamily = bestFamily;

            VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.calloc(stack);
            VK10.vkGetPhysicalDeviceProperties(best, props);
            this.gpuName = props.deviceNameString();
            this.gpuVendor = vendorName(props.vendorID());
            int api = props.apiVersion();
            this.apiVersionString = VK10.VK_VERSION_MAJOR(api) + "." + VK10.VK_VERSION_MINOR(api) + "." + VK10.VK_VERSION_PATCH(api);
            this.minUboAlignment = Math.max(16L, props.limits().minUniformBufferOffsetAlignment());
            this.maxLineWidth = props.limits().lineWidthRange(1);
            this.maxAnisotropy = Math.min(16.0f, props.limits().maxSamplerAnisotropy());
            this.maxImageDimension2D = Math.max(4096, props.limits().maxImageDimension2D());

            VkPhysicalDeviceFeatures feats = VkPhysicalDeviceFeatures.calloc(stack);
            VK10.vkGetPhysicalDeviceFeatures(best, feats);
            this.supportsWideLines = feats.wideLines();
            this.supportsAnisotropy = feats.samplerAnisotropy();
            // Both shadow and terrain draws use nonzero firstInstance to index chunk offsets.
            this.supportsMultiDrawIndirect = feats.multiDrawIndirect() && feats.drawIndirectFirstInstance();

            this.memProps = VkPhysicalDeviceMemoryProperties.calloc();
            VK10.vkGetPhysicalDeviceMemoryProperties(best, this.memProps);
        }
    }

    private int findGraphicsQueueFamily(VkPhysicalDevice pd, boolean requirePresent) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer count = stack.callocInt(1);
            VK10.vkGetPhysicalDeviceQueueFamilyProperties(pd, count, null);
            VkQueueFamilyProperties.Buffer fams = VkQueueFamilyProperties.calloc(count.get(0), stack);
            VK10.vkGetPhysicalDeviceQueueFamilyProperties(pd, count, fams);
            IntBuffer supported = stack.callocInt(1);
            for (int i = 0; i < fams.capacity(); i++) {
                if ((fams.get(i).queueFlags() & VK10.VK_QUEUE_GRAPHICS_BIT) == 0) continue;
                if (requirePresent) {
                    KHRSurface.vkGetPhysicalDeviceSurfaceSupportKHR(pd, i, surface, supported);
                    if (supported.get(0) != VK10.VK_TRUE) continue;
                }
                return i;
            }
            return -1;
        }
    }

    private void createLogicalDevice(boolean withSwapchain) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDeviceQueueCreateInfo.Buffer qci = VkDeviceQueueCreateInfo.calloc(1, stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO)
                    .queueFamilyIndex(graphicsQueueFamily)
                    .pQueuePriorities(stack.floats(1.0f));

            VkPhysicalDeviceFeatures enabled = VkPhysicalDeviceFeatures.calloc(stack);
            if (supportsWideLines) enabled.wideLines(true);
            if (supportsAnisotropy) enabled.samplerAnisotropy(true);
            if (supportsMultiDrawIndirect) enabled.multiDrawIndirect(true).drawIndirectFirstInstance(true);

            PointerBuffer exts = withSwapchain
                    ? stack.pointers(stack.UTF8(KHRSwapchain.VK_KHR_SWAPCHAIN_EXTENSION_NAME))
                    : null;

            VkDeviceCreateInfo dci = VkDeviceCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO)
                    .pQueueCreateInfos(qci)
                    .pEnabledFeatures(enabled)
                    .ppEnabledExtensionNames(exts);

            PointerBuffer pDev = stack.mallocPointer(1);
            check(VK10.vkCreateDevice(physicalDevice, dci, null, pDev), "vkCreateDevice");
            this.device = new VkDevice(pDev.get(0), physicalDevice, dci);

            PointerBuffer pQueue = stack.mallocPointer(1);
            VK10.vkGetDeviceQueue(device, graphicsQueueFamily, 0, pQueue);
            this.graphicsQueue = new VkQueue(pQueue.get(0), device);
        }
    }

    private void createCommandPoolAndSync() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkCommandPoolCreateInfo pci = VkCommandPoolCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO)
                    .flags(VK10.VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT)
                    .queueFamilyIndex(graphicsQueueFamily);
            LongBuffer pPool = stack.mallocLong(1);
            check(VK10.vkCreateCommandPool(device, pci, null, pPool), "vkCreateCommandPool");
            this.commandPool = pPool.get(0);

            VkCommandBufferAllocateInfo ai = VkCommandBufferAllocateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO)
                    .commandPool(commandPool)
                    .level(VK10.VK_COMMAND_BUFFER_LEVEL_PRIMARY)
                    .commandBufferCount(MAX_FRAMES_IN_FLIGHT);
            PointerBuffer pBufs = stack.mallocPointer(MAX_FRAMES_IN_FLIGHT);
            check(VK10.vkAllocateCommandBuffers(device, ai, pBufs), "vkAllocateCommandBuffers");

            VkFenceCreateInfo fci = VkFenceCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_FENCE_CREATE_INFO)
                    .flags(VK10.VK_FENCE_CREATE_SIGNALED_BIT);
            VkSemaphoreCreateInfo sci = VkSemaphoreCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO);
            LongBuffer pHandle = stack.mallocLong(1);

            for (int i = 0; i < MAX_FRAMES_IN_FLIGHT; i++) {
                commandBuffers[i] = new VkCommandBuffer(pBufs.get(i), device);
                check(VK10.vkCreateFence(device, fci, null, pHandle), "vkCreateFence");
                inFlightFences[i] = pHandle.get(0);
                check(VK10.vkCreateSemaphore(device, sci, null, pHandle), "vkCreateSemaphore(avail)");
                imageAvailableSemaphores[i] = pHandle.get(0);
            }
        }
    }

    public void createSwapchain(int reqWidth, int reqHeight) {
        if (headless) {
            this.swapchainWidth = Math.max(1, reqWidth);
            this.swapchainHeight = Math.max(1, reqHeight);
            this.swapchainGeneration++;
            return;
        }
        check(VK10.vkDeviceWaitIdle(device), "waitForSwapchainRecreation");
        destroySwapchain();

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSurfaceCapabilitiesKHR caps = VkSurfaceCapabilitiesKHR.calloc(stack);
            check(KHRSurface.vkGetPhysicalDeviceSurfaceCapabilitiesKHR(physicalDevice, surface, caps), "getSurfaceCapabilities");

            IntBuffer fmtCount = stack.callocInt(1);
            KHRSurface.vkGetPhysicalDeviceSurfaceFormatsKHR(physicalDevice, surface, fmtCount, null);
            VkSurfaceFormatKHR.Buffer fmts = VkSurfaceFormatKHR.calloc(fmtCount.get(0), stack);
            KHRSurface.vkGetPhysicalDeviceSurfaceFormatsKHR(physicalDevice, surface, fmtCount, fmts);

            int chosenFormat = fmts.get(0).format();
            int chosenColorSpace = fmts.get(0).colorSpace();
            for (int i = 0; i < fmts.capacity(); i++) {
                int f = fmts.get(i).format();
                if (f == VK10.VK_FORMAT_B8G8R8A8_UNORM || f == VK10.VK_FORMAT_R8G8B8A8_UNORM) {
                    chosenFormat = f;
                    chosenColorSpace = fmts.get(i).colorSpace();
                    break;
                }
            }

            IntBuffer pmCount = stack.callocInt(1);
            KHRSurface.vkGetPhysicalDeviceSurfacePresentModesKHR(physicalDevice, surface, pmCount, null);
            IntBuffer pms = stack.mallocInt(pmCount.get(0));
            KHRSurface.vkGetPhysicalDeviceSurfacePresentModesKHR(physicalDevice, surface, pmCount, pms);
            int presentMode = choosePresentMode(pms, vsyncEnabled);

            int w = caps.currentExtent().width() != 0xFFFFFFFF ? caps.currentExtent().width()
                    : clamp(reqWidth, caps.minImageExtent().width(), caps.maxImageExtent().width());
            int h = caps.currentExtent().height() != 0xFFFFFFFF ? caps.currentExtent().height()
                    : clamp(reqHeight, caps.minImageExtent().height(), caps.maxImageExtent().height());
            final int extW = Math.max(1, w);
            final int extH = Math.max(1, h);

            int imageCount = Math.max(MAX_FRAMES_IN_FLIGHT + 1, caps.minImageCount() + 1);
            if (caps.maxImageCount() > 0 && imageCount > caps.maxImageCount()) {
                imageCount = caps.maxImageCount();
            }

            int usage = VK10.VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK10.VK_IMAGE_USAGE_TRANSFER_DST_BIT;

            VkSwapchainCreateInfoKHR sci = VkSwapchainCreateInfoKHR.calloc(stack)
                    .sType(KHRSwapchain.VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR)
                    .surface(surface)
                    .minImageCount(imageCount)
                    .imageFormat(chosenFormat)
                    .imageColorSpace(chosenColorSpace)
                    .imageExtent(e -> e.set(extW, extH))
                    .imageArrayLayers(1)
                    .imageUsage(usage)
                    .imageSharingMode(VK10.VK_SHARING_MODE_EXCLUSIVE)
                    .preTransform(caps.currentTransform())
                    .compositeAlpha(KHRSurface.VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR)
                    .presentMode(presentMode)
                    .clipped(true)
                    .oldSwapchain(VK10.VK_NULL_HANDLE);

            LongBuffer pSc = stack.mallocLong(1);
            check(KHRSwapchain.vkCreateSwapchainKHR(device, sci, null, pSc), "vkCreateSwapchainKHR");
            this.swapchain = pSc.get(0);
            this.swapchainFormat = chosenFormat;
            this.swapchainWidth = extW;
            this.swapchainHeight = extH;

            IntBuffer imgCount = stack.callocInt(1);
            check(KHRSwapchain.vkGetSwapchainImagesKHR(device, swapchain, imgCount, null), "vkGetSwapchainImagesKHR");
            LongBuffer imgs = stack.mallocLong(imgCount.get(0));
            check(KHRSwapchain.vkGetSwapchainImagesKHR(device, swapchain, imgCount, imgs), "vkGetSwapchainImagesKHR(list)");
            this.swapchainImages = new long[imgCount.get(0)];
            this.swapchainImageViews = new long[imgCount.get(0)];
            this.renderFinishedSemaphores = new long[imgCount.get(0)];
            VkSemaphoreCreateInfo semaphoreInfo = VkSemaphoreCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO);
            LongBuffer pHandle = stack.mallocLong(1);
            for (int i = 0; i < swapchainImages.length; i++) {
                swapchainImages[i] = imgs.get(i);
                swapchainImageViews[i] = createImageView(swapchainImages[i], chosenFormat, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1);
                check(VK10.vkCreateSemaphore(device, semaphoreInfo, null, pHandle), "vkCreateSemaphore(present)");
                renderFinishedSemaphores[i] = pHandle.get(0);
            }
            this.swapchainGeneration++;
        }
    }

    private int choosePresentMode(IntBuffer modes, boolean vsync) {
        if (vsync) {
            presentModeName = "FIFO (VSync)";
            return KHRSurface.VK_PRESENT_MODE_FIFO_KHR;
        }
        String pref = System.getProperty("meow.vk.present", "mailbox").toLowerCase();
        boolean hasMailbox = false, hasImmediate = false;
        for (int i = 0; i < modes.limit(); i++) {
            int m = modes.get(i);
            if (m == KHRSurface.VK_PRESENT_MODE_MAILBOX_KHR) hasMailbox = true;
            if (m == KHRSurface.VK_PRESENT_MODE_IMMEDIATE_KHR) hasImmediate = true;
        }
        if ("immediate".equals(pref) && hasImmediate) {
            presentModeName = "IMMEDIATE";
            return KHRSurface.VK_PRESENT_MODE_IMMEDIATE_KHR;
        }
        if (hasMailbox) {
            presentModeName = "MAILBOX";
            return KHRSurface.VK_PRESENT_MODE_MAILBOX_KHR;
        }
        if (hasImmediate) {
            presentModeName = "IMMEDIATE";
            return KHRSurface.VK_PRESENT_MODE_IMMEDIATE_KHR;
        }
        presentModeName = "FIFO";
        return KHRSurface.VK_PRESENT_MODE_FIFO_KHR;
    }

    public void setVsync(boolean vsync) {
        if (this.vsyncEnabled == vsync) return;
        this.vsyncEnabled = vsync;
        if (initialized && !headless) {
            createSwapchain(swapchainWidth, swapchainHeight);
        }
    }

    public void destroySwapchain() {
        for (long semaphore : renderFinishedSemaphores) {
            if (semaphore != VK10.VK_NULL_HANDLE) VK10.vkDestroySemaphore(device, semaphore, null);
        }
        renderFinishedSemaphores = new long[0];
        for (long iv : swapchainImageViews) {
            if (iv != VK10.VK_NULL_HANDLE) VK10.vkDestroyImageView(device, iv, null);
        }
        swapchainImageViews = new long[0];
        swapchainImages = new long[0];
        if (swapchain != VK10.VK_NULL_HANDLE) {
            KHRSwapchain.vkDestroySwapchainKHR(device, swapchain, null);
            swapchain = VK10.VK_NULL_HANDLE;
        }
    }

    public int findMemoryType(int typeFilter, int properties) {
        for (int i = 0; i < memProps.memoryTypeCount(); i++) {
            if ((typeFilter & (1 << i)) != 0
                    && (memProps.memoryTypes(i).propertyFlags() & properties) == properties) {
                return i;
            }
        }
        throw new IllegalStateException("Failed to find Vulkan memory type for flags=" + properties);
    }

    public long[] createBuffer(long size, int usage, int memFlags) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkBufferCreateInfo bci = VkBufferCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO)
                    .size(Math.max(16L, size))
                    .usage(usage)
                    .sharingMode(VK10.VK_SHARING_MODE_EXCLUSIVE);
            LongBuffer pBuf = stack.mallocLong(1);
            check(VK10.vkCreateBuffer(device, bci, null, pBuf), "vkCreateBuffer");
            long buf = pBuf.get(0);

            VkMemoryRequirements req = VkMemoryRequirements.calloc(stack);
            VK10.vkGetBufferMemoryRequirements(device, buf, req);

            VkMemoryAllocateInfo mai = VkMemoryAllocateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO)
                    .allocationSize(req.size())
                    .memoryTypeIndex(findMemoryType(req.memoryTypeBits(), memFlags));
            LongBuffer pMem = stack.mallocLong(1);
            check(VK10.vkAllocateMemory(device, mai, null, pMem), "vkAllocateMemory(buffer)");
            long mem = pMem.get(0);
            check(VK10.vkBindBufferMemory(device, buf, mem, 0), "vkBindBufferMemory");
            return new long[]{buf, mem, req.size()};
        }
    }

    public long[] createImage(int width, int height, int mipLevels, int format, int usage, int memFlags) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageCreateInfo ici = VkImageCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO)
                    .imageType(VK10.VK_IMAGE_TYPE_2D)
                    .extent(e -> e.set(Math.max(1, width), Math.max(1, height), 1))
                    .mipLevels(Math.max(1, mipLevels))
                    .arrayLayers(1)
                    .format(format)
                    .tiling(VK10.VK_IMAGE_TILING_OPTIMAL)
                    .initialLayout(VK10.VK_IMAGE_LAYOUT_UNDEFINED)
                    .usage(usage)
                    .samples(VK10.VK_SAMPLE_COUNT_1_BIT)
                    .sharingMode(VK10.VK_SHARING_MODE_EXCLUSIVE);
            LongBuffer pImg = stack.mallocLong(1);
            check(VK10.vkCreateImage(device, ici, null, pImg), "vkCreateImage");
            long img = pImg.get(0);

            VkMemoryRequirements req = VkMemoryRequirements.calloc(stack);
            VK10.vkGetImageMemoryRequirements(device, img, req);
            VkMemoryAllocateInfo mai = VkMemoryAllocateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO)
                    .allocationSize(req.size())
                    .memoryTypeIndex(findMemoryType(req.memoryTypeBits(), memFlags));
            LongBuffer pMem = stack.mallocLong(1);
            check(VK10.vkAllocateMemory(device, mai, null, pMem), "vkAllocateMemory(image)");
            long mem = pMem.get(0);
            check(VK10.vkBindImageMemory(device, img, mem, 0), "vkBindImageMemory");
            return new long[]{img, mem};
        }
    }

    public long createImageView(long image, int format, int aspect, int mipLevels) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageViewCreateInfo ci = VkImageViewCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO)
                    .image(image)
                    .viewType(VK10.VK_IMAGE_VIEW_TYPE_2D)
                    .format(format);
            ci.subresourceRange()
                    .aspectMask(aspect)
                    .baseMipLevel(0)
                    .levelCount(Math.max(1, mipLevels))
                    .baseArrayLayer(0)
                    .layerCount(1);
            LongBuffer pView = stack.mallocLong(1);
            check(VK10.vkCreateImageView(device, ci, null, pView), "vkCreateImageView");
            return pView.get(0);
        }
    }

    public VkCommandBuffer beginSingleTimeCommands() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkCommandBufferAllocateInfo ai = VkCommandBufferAllocateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO)
                    .level(VK10.VK_COMMAND_BUFFER_LEVEL_PRIMARY)
                    .commandPool(commandPool)
                    .commandBufferCount(1);
            PointerBuffer pCmd = stack.mallocPointer(1);
            check(VK10.vkAllocateCommandBuffers(device, ai, pCmd), "allocSingleTimeCmd");
            VkCommandBuffer cmd = new VkCommandBuffer(pCmd.get(0), device);
            VkCommandBufferBeginInfo bi = VkCommandBufferBeginInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO)
                    .flags(VK10.VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);
            check(VK10.vkBeginCommandBuffer(cmd, bi), "beginSingleTimeCmd");
            return cmd;
        }
    }

    public void endSingleTimeCommands(VkCommandBuffer cmd) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            check(VK10.vkEndCommandBuffer(cmd), "endSingleTimeCmd");
            VkFenceCreateInfo fci = VkFenceCreateInfo.calloc(stack).sType(VK10.VK_STRUCTURE_TYPE_FENCE_CREATE_INFO);
            LongBuffer pFence = stack.mallocLong(1);
            check(VK10.vkCreateFence(device, fci, null, pFence), "singleTimeFence");
            long fence = pFence.get(0);
            try {
                VkSubmitInfo si = VkSubmitInfo.calloc(stack)
                        .sType(VK10.VK_STRUCTURE_TYPE_SUBMIT_INFO)
                        .pCommandBuffers(stack.pointers(cmd));
                check(VK10.vkQueueSubmit(graphicsQueue, si, fence), "submitSingleTimeCmd");
                check(VK10.vkWaitForFences(device, fence, true, Long.MAX_VALUE), "waitSingleTimeCmd");
            } finally {
                VK10.vkDestroyFence(device, fence, null);
                VK10.vkFreeCommandBuffers(device, commandPool, cmd);
            }
        }
    }

    static void orderTransferWrites(VkCommandBuffer cmd, long image, int mipLevels) {
        cmdTransitionImage(cmd, image, VK10.VK_IMAGE_ASPECT_COLOR_BIT, mipLevels,
                VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK10.VK_ACCESS_TRANSFER_WRITE_BIT, VK10.VK_ACCESS_TRANSFER_WRITE_BIT,
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);
    }

    static void orderTransferBufferForVertexRead(VkCommandBuffer cmd, long buffer, long offset, long size) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkBufferMemoryBarrier.Buffer barrier = VkBufferMemoryBarrier.calloc(1, stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER)
                    .srcAccessMask(VK10.VK_ACCESS_TRANSFER_WRITE_BIT)
                    .dstAccessMask(VK10.VK_ACCESS_VERTEX_ATTRIBUTE_READ_BIT)
                    .srcQueueFamilyIndex(VK10.VK_QUEUE_FAMILY_IGNORED)
                    .dstQueueFamilyIndex(VK10.VK_QUEUE_FAMILY_IGNORED)
                    .buffer(buffer)
                    .offset(offset)
                    .size(size);
            VK10.vkCmdPipelineBarrier(cmd,
                    VK10.VK_PIPELINE_STAGE_TRANSFER_BIT,
                    VK10.VK_PIPELINE_STAGE_VERTEX_INPUT_BIT,
                    0, null, barrier, null);
        }
    }

    public static void cmdTransitionImage(
            VkCommandBuffer cmd, long image, int aspect, int mipLevels,
            int oldLayout, int newLayout,
            int srcAccess, int dstAccess,
            int srcStage, int dstStage) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageMemoryBarrier.Buffer barrier = VkImageMemoryBarrier.calloc(1, stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER)
                    .oldLayout(oldLayout)
                    .newLayout(newLayout)
                    .srcQueueFamilyIndex(VK10.VK_QUEUE_FAMILY_IGNORED)
                    .dstQueueFamilyIndex(VK10.VK_QUEUE_FAMILY_IGNORED)
                    .image(image)
                    .srcAccessMask(srcAccess)
                    .dstAccessMask(dstAccess);
            barrier.subresourceRange()
                    .aspectMask(aspect)
                    .baseMipLevel(0)
                    .levelCount(Math.max(1, mipLevels))
                    .baseArrayLayer(0)
                    .layerCount(1);
            VK10.vkCmdPipelineBarrier(cmd, srcStage, dstStage, 0, null, null, barrier);
        }
    }

    public void destroy() {
        if (!initialized) return;
        VK10.vkDeviceWaitIdle(device);
        destroySwapchain();
        for (int i = 0; i < MAX_FRAMES_IN_FLIGHT; i++) {
            if (inFlightFences[i] != VK10.VK_NULL_HANDLE) VK10.vkDestroyFence(device, inFlightFences[i], null);
            if (imageAvailableSemaphores[i] != VK10.VK_NULL_HANDLE) VK10.vkDestroySemaphore(device, imageAvailableSemaphores[i], null);
        }
        if (commandPool != VK10.VK_NULL_HANDLE) VK10.vkDestroyCommandPool(device, commandPool, null);
        if (device != null) VK10.vkDestroyDevice(device, null);
        if (surface != VK10.VK_NULL_HANDLE) KHRSurface.vkDestroySurfaceKHR(instance, surface, null);
        if (instance != null) VK10.vkDestroyInstance(instance, null);
        if (memProps != null) {
            memProps.free();
            memProps = null;
        }
        initialized = false;
    }

    public static void check(int err, String what) {
        if (err != VK10.VK_SUCCESS) {
            throw new IllegalStateException("Vulkan error in " + what + ": " + err);
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static String vendorName(int vendorId) {
        switch (vendorId) {
            case 0x10DE: return "NVIDIA";
            case 0x1002: return "AMD";
            case 0x8086: return "Intel";
            case 0x106B: return "Apple";
            default: return String.format("0x%04X", vendorId);
        }
    }
}
