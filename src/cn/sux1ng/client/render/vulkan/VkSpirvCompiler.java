package cn.sux1ng.client.render.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;

/**
 * Compiles GLSL 450 shaders to SPIR-V using LWJGL 3 shaderc with transparent disk caching.
 */
public final class VkSpirvCompiler {
    private static final Path CACHE_DIR = Paths.get("cache", "spirv");

    private VkSpirvCompiler() {
    }

    public static ByteBuffer compile(String name, String source, int shadercKind) {
        String key = sha256(name + "|" + shadercKind + "|" + source);
        Path cached = CACHE_DIR.resolve(key + ".spv");
        if (Files.isRegularFile(cached)) {
            try {
                byte[] bytes = Files.readAllBytes(cached);
                if (bytes.length >= 16 && (bytes.length & 3) == 0) {
                    ByteBuffer buf = MemoryUtil.memAlloc(bytes.length);
                    buf.put(bytes).flip();
                    return buf;
                }
            } catch (IOException ignored) {
            }
        }

        long compiler = Shaderc.shaderc_compiler_initialize();
        long options = Shaderc.shaderc_compile_options_initialize();
        try {
            Shaderc.shaderc_compile_options_set_optimization_level(options, Shaderc.shaderc_optimization_level_performance);
            Shaderc.shaderc_compile_options_set_target_env(options, Shaderc.shaderc_target_env_vulkan, Shaderc.shaderc_env_version_vulkan_1_1);
            long result = Shaderc.shaderc_compile_into_spv(compiler, source, shadercKind, name, "main", options);
            try {
                int status = Shaderc.shaderc_result_get_compilation_status(result);
                if (status != Shaderc.shaderc_compilation_status_success) {
                    throw new IllegalStateException("SPIR-V compile failed (" + name + "): "
                            + Shaderc.shaderc_result_get_error_message(result));
                }
                ByteBuffer src = Shaderc.shaderc_result_get_bytes(result);
                int len = src.remaining();
                byte[] arr = new byte[len];
                src.get(arr);
                try {
                    Files.createDirectories(CACHE_DIR);
                    Files.write(cached, arr);
                } catch (IOException ignored) {
                }
                ByteBuffer out = MemoryUtil.memAlloc(len);
                out.put(arr).flip();
                return out;
            } finally {
                Shaderc.shaderc_result_release(result);
            }
        } finally {
            Shaderc.shaderc_compile_options_release(options);
            Shaderc.shaderc_compiler_release(compiler);
        }
    }

    public static long createShaderModule(VkDevice device, String name, String source, int shadercKind) {
        ByteBuffer spv = compile(name, source, shadercKind);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkShaderModuleCreateInfo ci = VkShaderModuleCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO)
                    .pCode(spv);
            LongBuffer pMod = stack.mallocLong(1);
            int err = VK10.vkCreateShaderModule(device, ci, null, pMod);
            if (err != VK10.VK_SUCCESS) {
                throw new IllegalStateException("vkCreateShaderModule(" + name + ") failed: " + err);
            }
            return pMod.get(0);
        } finally {
            MemoryUtil.memFree(spv);
        }
    }

    private static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
