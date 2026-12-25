import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.glfw.GLFWVulkan.*;
import static org.lwjgl.system.MemoryStack.stackPush;
import static org.lwjgl.util.shaderc.Shaderc.*;
import static org.lwjgl.vulkan.KHRSurface.*;
import static org.lwjgl.vulkan.KHRSwapchain.*;
import static org.lwjgl.vulkan.VK10.*;

public final class VulkanHud implements AutoCloseable {
    private long window, surface, commandPool, acquired, fence, layout, vertex, fragment;
    private VkInstance instance;
    private VkPhysicalDevice gpu;
    private VkDevice device;
    private VkQueue queue;
    private VkCommandBuffer command;
    private int family;
    private Swapchain chain;
    private boolean resized, glfwReady;
    private int generations;

    public static void main(String[] args) throws IOException {
        boolean smoke = args.length == 1 && "--smoke".equals(args[0]);
        if (args.length != 0 && !smoke) throw new IllegalArgumentException("Usage: run.sh [--smoke]");
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        glfwSetErrorCallback(errors);
        try (VulkanHud hud = new VulkanHud()) {
            hud.init();
            hud.loop(smoke);
        } finally {
            glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private void init() throws IOException {
        if (!glfwInit()) throw new IllegalStateException("GLFW initialization failed");
        glfwReady = true;
        if (!glfwVulkanSupported()) throw new IllegalStateException("No usable Vulkan loader or driver");
        glfwWindowHint(GLFW_CLIENT_API, GLFW_NO_API);
        window = glfwCreateWindow(900, 540, "MeowClient - Vulkan HUD prototype", 0, 0);
        if (window == 0) throw new IllegalStateException("Window creation failed");
        glfwSetFramebufferSizeCallback(window, (handle, width, height) -> resized = true);
        glfwSetKeyCallback(window, (handle, key, scancode, action, modifiers) -> {
            if (key == GLFW_KEY_ESCAPE && action == GLFW_PRESS) glfwSetWindowShouldClose(handle, true);
        });
        try (MemoryStack s = stackPush()) {
            PointerBuffer extensions = glfwGetRequiredInstanceExtensions();
            if (extensions == null) throw new IllegalStateException("GLFW surface extensions unavailable");
            VkApplicationInfo app = VkApplicationInfo.calloc(s).sType$Default()
                    .pApplicationName(s.UTF8("MeowClient Vulkan prototype")).apiVersion(VK_API_VERSION_1_0);
            VkInstanceCreateInfo info = VkInstanceCreateInfo.calloc(s).sType$Default()
                    .pApplicationInfo(app).ppEnabledExtensionNames(extensions);
            PointerBuffer handle = s.mallocPointer(1);
            check(vkCreateInstance(info, null, handle), "create instance");
            instance = new VkInstance(handle.get(0), info);
            LongBuffer result = s.mallocLong(1);
            check(glfwCreateWindowSurface(instance, window, null, result), "create surface");
            surface = result.get(0);
        }
        createDevice();
        try (MemoryStack s = stackPush()) {
            LongBuffer result = s.mallocLong(1);
            VkCommandPoolCreateInfo pool = VkCommandPoolCreateInfo.calloc(s).sType$Default()
                    .flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT).queueFamilyIndex(family);
            check(vkCreateCommandPool(device, pool, null, result), "create command pool");
            commandPool = result.get(0);
            VkCommandBufferAllocateInfo commands = VkCommandBufferAllocateInfo.calloc(s).sType$Default()
                    .commandPool(commandPool).level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1);
            PointerBuffer handle = s.mallocPointer(1);
            check(vkAllocateCommandBuffers(device, commands, handle), "allocate command buffer");
            command = new VkCommandBuffer(handle.get(0), device);
            acquired = createSemaphore(s);
            check(vkCreateFence(device, VkFenceCreateInfo.calloc(s).sType$Default().flags(VK_FENCE_CREATE_SIGNALED_BIT),
                    null, result), "create submission fence");
            fence = result.get(0);
            VkPushConstantRange.Buffer range = VkPushConstantRange.calloc(1, s)
                    .stageFlags(VK_SHADER_STAGE_FRAGMENT_BIT).offset(0).size(16);
            VkPipelineLayoutCreateInfo pipelineLayout = VkPipelineLayoutCreateInfo.calloc(s).sType$Default()
                    .pPushConstantRanges(range);
            check(vkCreatePipelineLayout(device, pipelineLayout, null, result), "create pipeline layout");
            layout = result.get(0);
        }
        vertex = shader("shaders/hud.vert", shaderc_glsl_vertex_shader);
        fragment = shader("shaders/hud.frag", shaderc_glsl_fragment_shader);
    }

    private void createDevice() {
        try (MemoryStack s = stackPush()) {
            IntBuffer count = s.ints(0);
            check(vkEnumeratePhysicalDevices(instance, count, null), "count physical devices");
            PointerBuffer handles = s.mallocPointer(count.get(0));
            check(vkEnumeratePhysicalDevices(instance, count, handles), "enumerate physical devices");
            for (int i = 0; i < count.get(0); i++) {
                VkPhysicalDevice candidate = new VkPhysicalDevice(handles.get(i), instance);
                int queueFamily = findQueue(candidate);
                if (queueFamily >= 0) {
                    gpu = candidate;
                    family = queueFamily;
                    break;
                }
            }
            if (gpu == null) throw new IllegalStateException("No device supports swapchains and a combined graphics/present queue");
            VkPhysicalDeviceProperties props = VkPhysicalDeviceProperties.calloc(s);
            vkGetPhysicalDeviceProperties(gpu, props);
            System.out.println("GPU: " + props.deviceNameString());
            VkDeviceQueueCreateInfo.Buffer queueInfo = VkDeviceQueueCreateInfo.calloc(1, s).sType$Default()
                    .queueFamilyIndex(family).pQueuePriorities(s.floats(1.0f));
            VkDeviceCreateInfo info = VkDeviceCreateInfo.calloc(s).sType$Default().pQueueCreateInfos(queueInfo)
                    .ppEnabledExtensionNames(s.pointers(s.UTF8(VK_KHR_SWAPCHAIN_EXTENSION_NAME)));
            PointerBuffer result = s.mallocPointer(1);
            check(vkCreateDevice(gpu, info, null, result), "create device");
            device = new VkDevice(result.get(0), gpu, info);
            vkGetDeviceQueue(device, family, 0, result);
            queue = new VkQueue(result.get(0), device);
        }
    }

    private int findQueue(VkPhysicalDevice candidate) {
        try (MemoryStack s = stackPush()) {
            IntBuffer count = s.ints(0);
            check(vkEnumerateDeviceExtensionProperties(candidate, (ByteBuffer) null, count, null), "count device extensions");
            VkExtensionProperties.Buffer extensions = VkExtensionProperties.calloc(count.get(0), s);
            check(vkEnumerateDeviceExtensionProperties(candidate, (ByteBuffer) null, count, extensions), "query device extensions");
            boolean supported = false;
            for (int i = 0; i < count.get(0); i++) {
                if (VK_KHR_SWAPCHAIN_EXTENSION_NAME.equals(extensions.get(i).extensionNameString())) supported = true;
            }
            if (!supported) return -1;
            check(vkGetPhysicalDeviceSurfaceFormatsKHR(candidate, surface, count, null), "count surface formats");
            if (count.get(0) == 0) return -1;
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, count, null);
            VkQueueFamilyProperties.Buffer families = VkQueueFamilyProperties.calloc(count.get(0), s);
            vkGetPhysicalDeviceQueueFamilyProperties(candidate, count, families);
            IntBuffer present = s.ints(0);
            for (int i = 0; i < count.get(0); i++) {
                if ((families.get(i).queueFlags() & VK_QUEUE_GRAPHICS_BIT) == 0) continue;
                check(vkGetPhysicalDeviceSurfaceSupportKHR(candidate, i, surface, present), "query presentation support");
                if (present.get(0) == VK_TRUE) return i;
            }
            return -1;
        }
    }

    private long shader(String file, int kind) throws IOException {
        String source = new String(Files.readAllBytes(Paths.get(file)), StandardCharsets.UTF_8);
        long compiler = shaderc_compiler_initialize();
        if (compiler == 0) throw new IllegalStateException("Shaderc initialization failed");
        try {
            long result = shaderc_compile_into_spv(compiler, source, kind, file, "main", 0);
            if (result == 0) throw new IllegalStateException("Shaderc returned no result for " + file);
            try (MemoryStack s = stackPush()) {
                if (shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success) {
                    throw new IllegalStateException(shaderc_result_get_error_message(result));
                }
                VkShaderModuleCreateInfo info = VkShaderModuleCreateInfo.calloc(s).sType$Default()
                        .pCode(shaderc_result_get_bytes(result));
                LongBuffer handle = s.mallocLong(1);
                check(vkCreateShaderModule(device, info, null, handle), "create shader " + file);
                return handle.get(0);
            } finally {
                shaderc_result_release(result);
            }
        } finally {
            shaderc_compiler_release(compiler);
        }
    }

    private long createSemaphore(MemoryStack s) {
        LongBuffer handle = s.mallocLong(1);
        check(vkCreateSemaphore(device, VkSemaphoreCreateInfo.calloc(s).sType$Default(), null, handle), "create semaphore");
        return handle.get(0);
    }

    private void loop(boolean smoke) {
        int frames = 0;
        int initialWidth = 0, initialHeight = 0;
        boolean sawNewExtent = false;
        double start = glfwGetTime();
        while (!glfwWindowShouldClose(window)) {
            glfwPollEvents();
            if (smoke && glfwGetTime() - start > 20) throw new IllegalStateException("Presentation/resize smoke test timed out");
            try (MemoryStack s = stackPush()) {
                IntBuffer width = s.mallocInt(1), height = s.mallocInt(1);
                glfwGetFramebufferSize(window, width, height);
                if (width.get(0) == 0 || height.get(0) == 0) {
                    glfwWaitEventsTimeout(0.1);
                    continue;
                }
                if (chain == null || resized) rebuild(width.get(0), height.get(0));
            }
            if (!draw((float) (glfwGetTime() - start))) continue;
            frames++;
            if (smoke && frames == 1) {
                initialWidth = chain.width;
                initialHeight = chain.height;
            }
            if (smoke && frames == 20) glfwSetWindowSize(window, 680, 420);
            if (smoke && generations >= 2 && (chain.width != initialWidth || chain.height != initialHeight)) sawNewExtent = true;
            if (smoke && frames >= 80 && sawNewExtent) {
                System.out.println("PASS: " + frames + " presented frames, " + generations + " swapchains, resized framebuffer");
                return;
            }
        }
        if (smoke) throw new IllegalStateException("Window closed before the smoke test finished");
    }

    private void rebuild(int width, int height) {
        check(vkDeviceWaitIdle(device), "wait before swapchain rebuild");
        if (chain != null) chain.close();
        chain = new Swapchain();
        chain.create(width, height);
        resized = false;
        System.out.println("Swapchain " + (++generations) + ": " + chain.width + "x" + chain.height);
    }

    private boolean draw(float time) {
        try (MemoryStack s = stackPush()) {
            check(vkWaitForFences(device, fence, true, Long.MAX_VALUE), "wait for frame");
            IntBuffer index = s.mallocInt(1);
            int result = vkAcquireNextImageKHR(device, chain.handle, Long.MAX_VALUE, acquired, 0, index);
            if (result == VK_ERROR_OUT_OF_DATE_KHR) { resized = true; return false; }
            if (result != VK_SUBOPTIMAL_KHR) check(result, "acquire image");
            else resized = true;
            int image = index.get(0);
            check(vkResetCommandBuffer(command, 0), "reset command buffer");
            record(image, time, s);
            check(vkResetFences(device, fence), "reset frame fence");
            VkSubmitInfo submit = VkSubmitInfo.calloc(s).sType$Default().waitSemaphoreCount(1)
                    .pWaitSemaphores(s.longs(acquired)).pWaitDstStageMask(s.ints(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT))
                    .pCommandBuffers(s.pointers(command.address())).pSignalSemaphores(s.longs(chain.finished[image]));
            check(vkQueueSubmit(queue, submit, fence), "submit frame");
            VkPresentInfoKHR present = VkPresentInfoKHR.calloc(s).sType$Default().pWaitSemaphores(s.longs(chain.finished[image]))
                    .swapchainCount(1).pSwapchains(s.longs(chain.handle)).pImageIndices(index);
            result = vkQueuePresentKHR(queue, present);
            if (result == VK_ERROR_OUT_OF_DATE_KHR || result == VK_SUBOPTIMAL_KHR) {
                resized = true;
                return result == VK_SUBOPTIMAL_KHR;
            }
            check(result, "present frame");
            return true;
        }
    }

    private void record(int image, float time, MemoryStack s) {
        check(vkBeginCommandBuffer(command, VkCommandBufferBeginInfo.calloc(s).sType$Default()
                .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT)), "begin frame");
        VkRenderPassBeginInfo info = VkRenderPassBeginInfo.calloc(s).sType$Default()
                .renderPass(chain.pass).framebuffer(chain.framebuffers[image]);
        info.renderArea().extent().set(chain.width, chain.height);
        vkCmdBeginRenderPass(command, info, VK_SUBPASS_CONTENTS_INLINE);
        vkCmdBindPipeline(command, VK_PIPELINE_BIND_POINT_GRAPHICS, chain.pipeline);
        ByteBuffer constants = s.malloc(16);
        constants.putFloat(0, chain.width).putFloat(4, chain.height).putFloat(8, time);
        for (int layer = 0; layer < 2; layer++) {
            constants.putFloat(12, layer);
            vkCmdPushConstants(command, layout, VK_SHADER_STAGE_FRAGMENT_BIT, 0, constants);
            vkCmdDraw(command, 3, 1, 0, 0);
        }
        vkCmdEndRenderPass(command);
        check(vkEndCommandBuffer(command), "end frame");
    }

    private final class Swapchain implements AutoCloseable {
        private int width, height, format;
        private long handle, pass, pipeline;
        private long[] views = {}, framebuffers = {}, finished = {};

        private void create(int framebufferWidth, int framebufferHeight) {
            try (MemoryStack s = stackPush()) {
                VkSurfaceCapabilitiesKHR caps = VkSurfaceCapabilitiesKHR.calloc(s);
                check(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(gpu, surface, caps), "query surface capabilities");
                IntBuffer count = s.ints(0);
                check(vkGetPhysicalDeviceSurfaceFormatsKHR(gpu, surface, count, null), "count surface formats");
                if (count.get(0) == 0) throw new IllegalStateException("The surface has no supported color formats");
                VkSurfaceFormatKHR.Buffer formats = VkSurfaceFormatKHR.calloc(count.get(0), s);
                check(vkGetPhysicalDeviceSurfaceFormatsKHR(gpu, surface, count, formats), "enumerate surface formats");
                VkSurfaceFormatKHR chosen = formats.get(0);
                for (int i = 0; i < count.get(0); i++) {
                    VkSurfaceFormatKHR candidate = formats.get(i);
                    if (candidate.format() == VK_FORMAT_B8G8R8A8_SRGB && candidate.colorSpace() == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR) {
                        chosen = candidate;
                        break;
                    }
                }
                format = chosen.format() == VK_FORMAT_UNDEFINED ? VK_FORMAT_B8G8R8A8_SRGB : chosen.format();
                width = caps.currentExtent().width();
                height = caps.currentExtent().height();
                if (width == -1) {
                    width = clamp(framebufferWidth, caps.minImageExtent().width(), caps.maxImageExtent().width());
                    height = clamp(framebufferHeight, caps.minImageExtent().height(), caps.maxImageExtent().height());
                }
                int images = caps.minImageCount() + 1;
                if (caps.maxImageCount() != 0) images = Math.min(images, caps.maxImageCount());
                int alpha = (caps.supportedCompositeAlpha() & VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR) != 0
                        ? VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR : Integer.lowestOneBit(caps.supportedCompositeAlpha());
                VkSwapchainCreateInfoKHR info = VkSwapchainCreateInfoKHR.calloc(s).sType$Default().surface(surface)
                        .minImageCount(images).imageFormat(format).imageColorSpace(chosen.colorSpace()).imageArrayLayers(1)
                        .imageUsage(VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT).imageSharingMode(VK_SHARING_MODE_EXCLUSIVE)
                        .preTransform(caps.currentTransform()).compositeAlpha(alpha).presentMode(VK_PRESENT_MODE_FIFO_KHR).clipped(true);
                info.imageExtent().set(width, height);
                LongBuffer result = s.mallocLong(1);
                check(vkCreateSwapchainKHR(device, info, null, result), "create swapchain");
                handle = result.get(0);
                check(vkGetSwapchainImagesKHR(device, handle, count, null), "count swapchain images");
                LongBuffer buffers = s.mallocLong(count.get(0));
                check(vkGetSwapchainImagesKHR(device, handle, count, buffers), "query swapchain images");
                views = new long[count.get(0)];
                framebuffers = new long[views.length];
                finished = new long[views.length];
                makePass(s, result);
                makePipeline(s, result);
                for (int i = 0; i < views.length; i++) {
                    VkImageViewCreateInfo view = VkImageViewCreateInfo.calloc(s).sType$Default()
                            .image(buffers.get(i)).viewType(VK_IMAGE_VIEW_TYPE_2D).format(format);
                    view.subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
                    check(vkCreateImageView(device, view, null, result), "create image view");
                    views[i] = result.get(0);
                    VkFramebufferCreateInfo framebuffer = VkFramebufferCreateInfo.calloc(s).sType$Default()
                            .renderPass(pass).pAttachments(s.longs(views[i])).width(width).height(height).layers(1);
                    check(vkCreateFramebuffer(device, framebuffer, null, result), "create framebuffer");
                    framebuffers[i] = result.get(0);
                    // An image's reacquisition, not the frame fence, makes its present semaphore reusable.
                    finished[i] = createSemaphore(s);
                }
            }
        }

        private void makePass(MemoryStack s, LongBuffer result) {
            VkAttachmentDescription.Buffer attachments = VkAttachmentDescription.calloc(1, s).format(format)
                    .samples(VK_SAMPLE_COUNT_1_BIT).loadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).storeOp(VK_ATTACHMENT_STORE_OP_STORE)
                    .stencilLoadOp(VK_ATTACHMENT_LOAD_OP_DONT_CARE).stencilStoreOp(VK_ATTACHMENT_STORE_OP_DONT_CARE)
                    .initialLayout(VK_IMAGE_LAYOUT_UNDEFINED).finalLayout(VK_IMAGE_LAYOUT_PRESENT_SRC_KHR);
            VkAttachmentReference.Buffer color = VkAttachmentReference.calloc(1, s).attachment(0).layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            VkSubpassDescription.Buffer subpass = VkSubpassDescription.calloc(1, s).pipelineBindPoint(VK_PIPELINE_BIND_POINT_GRAPHICS)
                    .colorAttachmentCount(1).pColorAttachments(color);
            VkSubpassDependency.Buffer dependency = VkSubpassDependency.calloc(1, s).srcSubpass(VK_SUBPASS_EXTERNAL).dstSubpass(0)
                    .srcStageMask(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT).dstStageMask(VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT)
                    .dstAccessMask(VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
            VkRenderPassCreateInfo info = VkRenderPassCreateInfo.calloc(s).sType$Default().pAttachments(attachments)
                    .pSubpasses(subpass).pDependencies(dependency);
            check(vkCreateRenderPass(device, info, null, result), "create render pass");
            pass = result.get(0);
        }

        private void makePipeline(MemoryStack s, LongBuffer result) {
            VkPipelineShaderStageCreateInfo.Buffer shaderStages = VkPipelineShaderStageCreateInfo.calloc(2, s);
            ByteBuffer main = s.UTF8("main");
            shaderStages.get(0).sType$Default().stage(VK_SHADER_STAGE_VERTEX_BIT).module(vertex).pName(main);
            shaderStages.get(1).sType$Default().stage(VK_SHADER_STAGE_FRAGMENT_BIT).module(fragment).pName(main);
            VkViewport.Buffer viewport = VkViewport.calloc(1, s).width(width).height(height).minDepth(0).maxDepth(1);
            VkRect2D.Buffer scissor = VkRect2D.calloc(1, s);
            scissor.get(0).extent().set(width, height);
            VkPipelineColorBlendAttachmentState.Buffer blend = VkPipelineColorBlendAttachmentState.calloc(1, s).blendEnable(true)
                    .srcColorBlendFactor(VK_BLEND_FACTOR_SRC_ALPHA).dstColorBlendFactor(VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA)
                    .colorBlendOp(VK_BLEND_OP_ADD).srcAlphaBlendFactor(VK_BLEND_FACTOR_ONE)
                    .dstAlphaBlendFactor(VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA).alphaBlendOp(VK_BLEND_OP_ADD)
                    .colorWriteMask(VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT | VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT);
            VkGraphicsPipelineCreateInfo.Buffer info = VkGraphicsPipelineCreateInfo.calloc(1, s).sType$Default()
                    .pStages(shaderStages).pVertexInputState(VkPipelineVertexInputStateCreateInfo.calloc(s).sType$Default())
                    .pInputAssemblyState(VkPipelineInputAssemblyStateCreateInfo.calloc(s).sType$Default().topology(VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST))
                    .pViewportState(VkPipelineViewportStateCreateInfo.calloc(s).sType$Default().pViewports(viewport).pScissors(scissor))
                    .pRasterizationState(VkPipelineRasterizationStateCreateInfo.calloc(s).sType$Default()
                            .polygonMode(VK_POLYGON_MODE_FILL).cullMode(VK_CULL_MODE_NONE).lineWidth(1))
                    .pMultisampleState(VkPipelineMultisampleStateCreateInfo.calloc(s).sType$Default().rasterizationSamples(VK_SAMPLE_COUNT_1_BIT))
                    .pColorBlendState(VkPipelineColorBlendStateCreateInfo.calloc(s).sType$Default().pAttachments(blend))
                    .layout(layout).renderPass(pass).subpass(0);
            check(vkCreateGraphicsPipelines(device, 0, info, null, result), "create graphics pipeline");
            pipeline = result.get(0);
        }

        @Override public void close() {
            if (pipeline != 0) vkDestroyPipeline(device, pipeline, null);
            for (long id : framebuffers) if (id != 0) vkDestroyFramebuffer(device, id, null);
            if (pass != 0) vkDestroyRenderPass(device, pass, null);
            for (long id : views) if (id != 0) vkDestroyImageView(device, id, null);
            for (long id : finished) if (id != 0) vkDestroySemaphore(device, id, null);
            if (handle != 0) vkDestroySwapchainKHR(device, handle, null);
        }
    }

    private static int clamp(int value, int low, int high) { return Math.max(low, Math.min(value, high)); }

    private static void check(int result, String operation) {
        if (result != VK_SUCCESS) throw new IllegalStateException(operation + " failed: VkResult " + result);
    }

    @Override public void close() {
        if (device != null) {
            vkDeviceWaitIdle(device);
            if (chain != null) chain.close();
            if (fence != 0) vkDestroyFence(device, fence, null);
            if (acquired != 0) vkDestroySemaphore(device, acquired, null);
            if (commandPool != 0) vkDestroyCommandPool(device, commandPool, null);
            if (vertex != 0) vkDestroyShaderModule(device, vertex, null);
            if (fragment != 0) vkDestroyShaderModule(device, fragment, null);
            if (layout != 0) vkDestroyPipelineLayout(device, layout, null);
            vkDestroyDevice(device, null);
        }
        if (surface != 0) vkDestroySurfaceKHR(instance, surface, null);
        if (instance != null) vkDestroyInstance(instance, null);
        if (window != 0) {
            org.lwjgl.glfw.Callbacks.glfwFreeCallbacks(window);
            glfwDestroyWindow(window);
        }
        if (glfwReady) glfwTerminate();
    }
}
