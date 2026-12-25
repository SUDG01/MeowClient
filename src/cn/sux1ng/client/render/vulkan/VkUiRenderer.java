package cn.sux1ng.client.render.vulkan;

import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.UiBackend;
import cn.sux1ng.client.render.ui.UiDrawList;
import cn.sux1ng.client.render.ui.UiViewport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkAttachmentDescription;
import org.lwjgl.vulkan.VkAttachmentReference;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.vulkan.VkClearColorValue;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkImageCopy;
import org.lwjgl.vulkan.VkImageSubresourceRange;
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkFramebufferCreateInfo;
import org.lwjgl.vulkan.VkGraphicsPipelineCreateInfo;
import org.lwjgl.vulkan.VkPipelineColorBlendAttachmentState;
import org.lwjgl.vulkan.VkPipelineColorBlendStateCreateInfo;
import org.lwjgl.vulkan.VkPipelineDepthStencilStateCreateInfo;
import org.lwjgl.vulkan.VkPipelineDynamicStateCreateInfo;
import org.lwjgl.vulkan.VkPipelineInputAssemblyStateCreateInfo;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineMultisampleStateCreateInfo;
import org.lwjgl.vulkan.VkPipelineRasterizationStateCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.lwjgl.vulkan.VkPipelineVertexInputStateCreateInfo;
import org.lwjgl.vulkan.VkPipelineViewportStateCreateInfo;
import org.lwjgl.vulkan.VkPushConstantRange;
import org.lwjgl.vulkan.VkRect2D;
import org.lwjgl.vulkan.VkRenderPassBeginInfo;
import org.lwjgl.vulkan.VkRenderPassCreateInfo;
import org.lwjgl.vulkan.VkSamplerCreateInfo;
import org.lwjgl.vulkan.VkSubpassDescription;
import org.lwjgl.vulkan.VkVertexInputAttributeDescription;
import org.lwjgl.vulkan.VkVertexInputBindingDescription;
import org.lwjgl.vulkan.VkViewport;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Native Vulkan 2D UI renderer implementing {@link UiBackend} directly inside {@link VkEngine}.
 * Renders instanced SDF rounded rectangles/outlines/shadows/lines, Dual Kawase frosted backdrop
 * blur directly over the live 3D Vulkan Minecraft scene, and batched FontAtlas / rounded avatars.
 */
public final class VkUiRenderer implements UiBackend, FontAtlas.EvictionListener {
    private static final int INSTANCE_STRIDE = 64;

    private static final String FULLSCREEN_VERT =
            "#version 450\n"
          + "layout(location = 0) out vec2 vUv;\n"
          + "void main() {\n"
          + "  vec2 pos[3] = vec2[](vec2(-1.0, -1.0), vec2(3.0, -1.0), vec2(-1.0, 3.0));\n"
          + "  vUv = pos[gl_VertexIndex] * 0.5 + 0.5;\n"
          + "  gl_Position = vec4(pos[gl_VertexIndex], 0.0, 1.0);\n"
          + "}\n";

    private static final String KAWASE_DOWN_FRAG =
            "#version 450\n"
          + "layout(set = 0, binding = 0) uniform sampler2D uSrc;\n"
          + "layout(push_constant) uniform PC { vec2 uTexel; float uOffset; } pc;\n"
          + "layout(location = 0) in vec2 vUv;\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "void main() {\n"
          + "  vec2 hp = pc.uTexel * pc.uOffset;\n"
          + "  vec4 s = texture(uSrc, vUv) * 4.0;\n"
          + "  s += texture(uSrc, vUv - hp);\n"
          + "  s += texture(uSrc, vUv + hp);\n"
          + "  s += texture(uSrc, vUv + vec2(hp.x, -hp.y));\n"
          + "  s += texture(uSrc, vUv - vec2(hp.x, -hp.y));\n"
          + "  outColor = s * 0.125;\n"
          + "}\n";

    private static final String KAWASE_UP_FRAG =
            "#version 450\n"
          + "layout(set = 0, binding = 0) uniform sampler2D uSrc;\n"
          + "layout(push_constant) uniform PC { vec2 uTexel; float uOffset; } pc;\n"
          + "layout(location = 0) in vec2 vUv;\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "void main() {\n"
          + "  vec2 hp = pc.uTexel * pc.uOffset;\n"
          + "  vec4 s = texture(uSrc, vUv + vec2(-hp.x * 2.0, 0.0));\n"
          + "  s += texture(uSrc, vUv + vec2(-hp.x, hp.y)) * 2.0;\n"
          + "  s += texture(uSrc, vUv + vec2(0.0, hp.y * 2.0));\n"
          + "  s += texture(uSrc, vUv + vec2(hp.x, hp.y)) * 2.0;\n"
          + "  s += texture(uSrc, vUv + vec2(hp.x * 2.0, 0.0));\n"
          + "  s += texture(uSrc, vUv + vec2(hp.x, -hp.y)) * 2.0;\n"
          + "  s += texture(uSrc, vUv + vec2(0.0, -hp.y * 2.0));\n"
          + "  s += texture(uSrc, vUv + vec2(-hp.x, -hp.y)) * 2.0;\n"
          + "  outColor = s / 12.0;\n"
          + "}\n";

    private static final String BLOOM_EXTRACT_FRAG =
            "#version 450\n"
          + "layout(set = 0, binding = 0) uniform sampler2D uSrc;\n"
          + "layout(push_constant) uniform PC { vec2 uTexel; float uThreshold; float uSoft; } pc;\n"
          + "layout(location = 0) in vec2 vUv;\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "void main() {\n"
          + "  vec3 c = texture(uSrc, vUv).rgb;\n"
          + "  float luma = max(max(c.r, c.g), c.b);\n"
          + "  float knee = max(0.05, pc.uSoft);\n"
          + "  float soft = clamp((luma - pc.uThreshold + knee) / (2.0 * knee), 0.0, 1.0);\n"
          + "  float weight = max(luma - pc.uThreshold, soft * soft * knee) / max(luma, 1e-4);\n"
          + "  outColor = vec4(c * clamp(weight, 0.0, 2.0), 1.0);\n"
          + "}\n";

    private static final String POST_COMPOSITE_FRAG =
            "#version 450\n"
          + "layout(set = 0, binding = 0) uniform sampler2D uScene;\n"
          + "layout(set = 0, binding = 1) uniform sampler2D uBloom;\n"
          + "layout(push_constant) uniform PC {\n"
          + "  vec4 p0; // bloomStrength, vibrance, contrast, warmth\n"
          + "  vec4 p1; // vignette, underwater, timeSec, bloomEnabled\n"
          + "} pc;\n"
          + "layout(location = 0) in vec2 vUv;\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "void main() {\n"
          + "  vec2 uv = vUv;\n"
          + "  if (pc.p1.y > 0.01) {\n"
          + "    float t = pc.p1.z;\n"
          + "    uv.x += sin(uv.y * 22.0 + t * 2.6) * 0.0022 * pc.p1.y;\n"
          + "    uv.y += cos(uv.x * 18.0 + t * 2.1) * 0.0018 * pc.p1.y;\n"
          + "    uv = clamp(uv, vec2(0.001), vec2(0.999));\n"
          + "  }\n"
          + "  vec3 col = texture(uScene, uv).rgb;\n"
          + "  if (pc.p1.w > 0.5 && pc.p0.x > 0.001) {\n"
          + "    col += texture(uBloom, uv).rgb * pc.p0.x;\n"
          + "  }\n"
          + "  // Subtle warmth shift\n"
          + "  col.r *= (1.0 + pc.p0.w * 0.32);\n"
          + "  col.b *= (1.0 - pc.p0.w * 0.32);\n"
          + "  // Contrast around perceptual midpoint\n"
          + "  col = (col - 0.5) * pc.p0.z + 0.5;\n"
          + "  // Vibrance / saturation\n"
          + "  float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));\n"
          + "  col = mix(vec3(luma), col, pc.p0.y);\n"
          + "  // Soft underwater cyan-teal tint\n"
          + "  if (pc.p1.y > 0.01) {\n"
          + "    vec3 aqua = vec3(0.16, 0.56, 0.78);\n"
          + "    col = mix(col, col * 0.82 + aqua * 0.22, 0.32 * pc.p1.y);\n"
          + "  }\n"
          + "  // Cinematic radial vignette\n"
          + "  if (pc.p1.x > 0.001) {\n"
          + "    vec2 d = (vUv - 0.5) * 1.414;\n"
          + "    float vig = 1.0 - smoothstep(0.35, 1.15, dot(d, d)) * pc.p1.x;\n"
          + "    col *= vig;\n"
          + "  }\n"
          + "  outColor = vec4(clamp(col, 0.0, 1.0), 1.0);\n"
          + "}\n";

    private static final String MOTION_BLUR_FRAG =
            "#version 450\n"
          + "layout(set = 0, binding = 0) uniform sampler2D uCurrent;\n"
          + "layout(set = 0, binding = 1) uniform sampler2D uHistory;\n"
          + "layout(push_constant) uniform PC {\n"
          + "  vec4 p0; // blendFactor, velX, velY, unused\n"
          + "  vec4 p1;\n"
          + "} pc;\n"
          + "layout(location = 0) in vec2 vUv;\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "void main() {\n"
          + "  vec2 vel = clamp(pc.p0.yz, vec2(-0.022), vec2(0.022));\n"
          + "  vec3 cur = texture(uCurrent, vUv).rgb;\n"
          + "  float speed = length(vel);\n"
          + "  if (speed > 0.0005) {\n"
          + "    vec3 s1 = texture(uCurrent, clamp(vUv - vel * 0.5, vec2(0.001), vec2(0.999))).rgb;\n"
          + "    vec3 s2 = texture(uCurrent, clamp(vUv + vel * 0.5, vec2(0.001), vec2(0.999))).rgb;\n"
          + "    cur = cur * 0.52 + (s1 + s2) * 0.24;\n"
          + "  }\n"
          + "  vec3 hist = texture(uHistory, clamp(vUv - vel * 0.35, vec2(0.001), vec2(0.999))).rgb;\n"
          + "  vec3 blended = mix(cur, hist, clamp(pc.p0.x, 0.0, 0.82));\n"
          + "  outColor = vec4(blended, 1.0);\n"
          + "}\n";

    private static final String SHADER_COMPOSITE_FRAG =
            "#version 450\n"
          + "layout(set = 0, binding = 0) uniform sampler2D uScene;\n"
          + "layout(set = 0, binding = 1) uniform sampler2D uBloom;\n"
          + "layout(set = 0, binding = 2) uniform sampler2D uDepth;\n"
          + "layout(push_constant) uniform PC {\n"
          + "  vec4 p0; // bloomStrength, vibrance, contrast, warmth\n"
          + "  vec4 p1; // vignette, underwater, timeSec, exposure\n"
          + "  vec4 p2; // fogDensity, godRayStrength, nearPlane, farPlane\n"
          + "  vec4 p3; // mistR, mistG, mistB, sunFacing\n"
          + "  vec4 p4; // sunScreenX, sunScreenY, rainStrength, acesFilmic\n"
          + "  vec4 p5; // ssaoStrength, sunElevation, texelX, texelY\n"
          + "} pc;\n"
          + "layout(location = 0) in vec2 vUv;\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "float linearizeDepth(float d, float nearP, float farP) {\n"
          + "  return (nearP * farP) / max(1e-4, farP - d * (farP - nearP));\n"
          + "}\n"
          + "float ignComp(vec2 p) {\n"
          + "  return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));\n"
          + "}\n"
          + "vec3 acesToneMap(vec3 x) {\n"
          + "  const float a = 2.51;\n"
          + "  const float b = 0.03;\n"
          + "  const float c = 2.43;\n"
          + "  const float d = 0.59;\n"
          + "  const float e = 0.14;\n"
          + "  return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);\n"
          + "}\n"
          + "void main() {\n"
          + "  vec2 uv = vUv;\n"
          + "  float t = pc.p1.z;\n"
          + "  if (pc.p1.y > 0.01) {\n"
          + "    uv.x += sin(uv.y * 24.0 + t * 2.8) * 0.0024 * pc.p1.y;\n"
          + "    uv.y += cos(uv.x * 19.0 + t * 2.2) * 0.0020 * pc.p1.y;\n"
          + "    uv = clamp(uv, vec2(0.001), vec2(0.999));\n"
          + "  }\n"
          + "  vec3 col = texture(uScene, uv).rgb;\n"
          + "  float rawDepth = texture(uDepth, uv).r;\n"
          + "  float nearP = max(0.02, pc.p2.z);\n"
          + "  float farP = max(32.0, pc.p2.w);\n"
          + "  float linDist = linearizeDepth(rawDepth, nearP, farP);\n"
          + "  bool isSky = rawDepth >= 0.99985;\n"
          + "  float sunElev = pc.p5.y;\n"
          + "  float golden = 1.0 - smoothstep(0.10, 0.56, sunElev);\n"
          + "  float noise = ignComp(gl_FragCoord.xy);\n"
          + "  // 1. Fast 8-Direction Ground-Truth Depth SSAO (crevice & character contact shadows!)\n"
          + "  float ssaoStr = pc.p5.x;\n"
          + "  if (ssaoStr > 0.01 && !isSky && linDist > 0.42 && linDist < 58.0) {\n"
          + "    vec2 texel = max(pc.p5.zw, vec2(1.0 / 1920.0, 1.0 / 1080.0));\n"
          + "    float screenRad = clamp(18.0 / max(1.2, linDist), 2.5, 16.0);\n"
          + "    float occ = 0.0;\n"
          + "    float baseAng = noise * 6.2831853;\n"
          + "    for (int i = 0; i < 8; i++) {\n"
          + "      float ang = baseAng + float(i) * 0.78539816;\n"
          + "      float radScale = (i % 2 == 0) ? 0.55 : 1.0;\n"
          + "      vec2 sUv = clamp(uv + vec2(cos(ang), sin(ang)) * texel * (screenRad * radScale), vec2(0.002), vec2(0.998));\n"
          + "      float sD = linearizeDepth(texture(uDepth, sUv).r, nearP, farP);\n"
          + "      float diff = linDist - sD;\n"
          + "      float rangeMask = smoothstep(0.035, 0.22, diff) * (1.0 - smoothstep(0.55, 2.15, diff));\n"
          + "      occ += rangeMask;\n"
          + "    }\n"
          + "    float aoFade = (1.0 - smoothstep(26.0, 56.0, linDist)) * smoothstep(0.42, 0.85, linDist);\n"
          + "    float ao = 1.0 - clamp((occ * 0.125) * ssaoStr * 0.62 * aoFade, 0.0, 0.52);\n"
          + "    // Cool sky-tinted AO crevice darkening rather than muddy black\n"
          + "    vec3 aoTint = mix(vec3(0.76, 0.84, 0.98), vec3(1.0), ao);\n"
          + "    col *= ao * aoTint;\n"
          + "  }\n"
          + "  // 2. Rayleigh-Mie Atmospheric Distance Mist & Golden Horizon Haze\n"
          + "  float fogDense = pc.p2.x;\n"
          + "  if (fogDense > 0.005 && !isSky) {\n"
          + "    float distNorm = clamp(linDist / max(44.0, farP * 0.68), 0.0, 2.0);\n"
          + "    float mistFactor = 1.0 - exp(-distNorm * distNorm * fogDense * (1.35 + pc.p4.z * 0.90));\n"
          + "    float band = smoothstep(0.0, 0.75, 1.0 - abs(vUv.y - 0.50) * 1.65);\n"
          + "    vec3 warmHaze = mix(pc.p3.rgb, vec3(1.06, 0.78, 0.56), golden * 0.45 * (0.4 + 0.6 * pc.p3.w));\n"
          + "    vec3 mistCol = warmHaze * (0.90 + 0.18 * band);\n"
          + "    col = mix(col, mistCol, clamp(mistFactor * 0.74, 0.0, 0.80));\n"
          + "  }\n"
          + "  // 3. 16-Step Jittered Volumetric Crepuscular Sun Shafts (God Rays) & Solar Corona\n"
          + "  float rayStr = pc.p2.y * pow(max(0.0, pc.p3.w), 0.75) * (1.0 - pc.p4.z * 0.68);\n"
          + "  if (rayStr > 0.005) {\n"
          + "    vec2 sunPos = pc.p4.xy;\n"
          + "    vec2 delta = (vUv - sunPos) * vec2(1.55, 1.0);\n"
          + "    float d2 = dot(delta, delta);\n"
          + "    float sunGlow = (exp(-d2 * 3.2) * 0.72 + exp(-d2 * 22.0) * 0.55) * rayStr;\n"
          + "    float shaft = 0.0;\n"
          + "    float decay = 1.0;\n"
          + "    vec2 stepUv = (sunPos - vUv) * (0.92 / 16.0);\n"
          + "    vec2 samp = vUv + stepUv * noise;\n"
          + "    for (int i = 0; i < 16; i++) {\n"
          + "      samp = clamp(samp + stepUv, vec2(0.002), vec2(0.998));\n"
          + "      float dS = texture(uDepth, samp).r;\n"
          + "      shaft += step(0.9985, dS) * decay;\n"
          + "      decay *= 0.93;\n"
          + "    }\n"
          + "    shaft *= (1.0 / 10.2);\n"
          + "    vec3 rayTint = mix(vec3(1.05, 0.96, 0.82), vec3(1.25, 0.76, 0.44), golden);\n"
          + "    rayTint = mix(rayTint, pc.p3.rgb, 0.22);\n"
          + "    col += rayTint * (sunGlow * (0.24 + 0.76 * shaft) * 0.48);\n"
          + "  }\n"
          + "  // 4. Dual-Kawase Soft-Knee HDR Bloom\n"
          + "  if (pc.p0.x > 0.001) {\n"
          + "    col += texture(uBloom, uv).rgb * pc.p0.x;\n"
          + "  }\n"
          + "  // 5. Exposure + Tuned Filmic ACES Tone Mapping\n"
          + "  col *= max(0.5, pc.p1.w);\n"
          + "  if (pc.p4.w > 0.5) {\n"
          + "    col = mix(col, acesToneMap(col * 1.16), 0.78);\n"
          + "  }\n"
          + "  // 6. Color Grading: Warmth, S-Curve Contrast, Perceptual Vibrance\n"
          + "  col.r *= (1.0 + pc.p0.w * 0.34);\n"
          + "  col.b *= (1.0 - pc.p0.w * 0.34);\n"
          + "  col = (col - 0.5) * pc.p0.z + 0.5;\n"
          + "  float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));\n"
          + "  col = mix(vec3(luma), col, pc.p0.y);\n"
          + "  if (pc.p1.y > 0.01) {\n"
          + "    vec3 aqua = vec3(0.12, 0.54, 0.78);\n"
          + "    col = mix(col, col * 0.80 + aqua * 0.24, 0.34 * pc.p1.y);\n"
          + "  }\n"
          + "  if (pc.p1.x > 0.001) {\n"
          + "    vec2 d = (vUv - 0.5) * 1.414;\n"
          + "    float vig = 1.0 - smoothstep(0.38, 1.22, dot(d, d)) * pc.p1.x;\n"
          + "    col *= vig;\n"
          + "  }\n"
          + "  outColor = vec4(clamp(col, 0.0, 1.0), 1.0);\n"
          + "}\n";

    private static final String GLOW_OUTLINE_FRAG =
            "#version 450\n"
          + "layout(set = 0, binding = 0) uniform sampler2D uMask;\n"
          + "layout(set = 0, binding = 1) uniform sampler2D uHalo;\n"
          + "layout(push_constant) uniform PC {\n"
          + "  vec4 p0; // texelX, texelY, outlineWidthPx, glowIntensity\n"
          + "  vec4 p1; // secR, secG, secB, fillAlpha\n"
          + "  vec4 p2; // timeSec, auroraFlow, glowRadius, pad\n"
          + "} pc;\n"
          + "layout(location = 0) in vec2 vUv;\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "void main() {\n"
          + "  vec4 center = texture(uMask, vUv);\n"
          + "  vec2 texel = pc.p0.xy;\n"
          + "  float widthPx = max(0.75, pc.p0.z);\n"
          + "  float intensity = max(0.05, pc.p0.w);\n"
          + "  float fillAlpha = pc.p1.w;\n"
          + "  float t = pc.p2.x;\n"
          + "  float auroraOn = pc.p2.y;\n"
          + "  float wave = 0.5 + 0.5 * sin(vUv.x * 5.2 + vUv.y * 6.8 - t * 2.15);\n"
          + "  float wave2 = 0.5 + 0.5 * cos(vUv.x * 3.4 - vUv.y * 4.9 + t * 1.45);\n"
          + "  float auroraMix = auroraOn * (0.18 + 0.54 * wave + 0.18 * wave2);\n"
          + "  if (center.a >= 0.5) {\n"
          + "    if (fillAlpha <= 0.002) discard;\n"
          + "    float innerHole = 0.0;\n"
          + "    vec2 stepV = texel * (widthPx * 1.15);\n"
          + "    innerHole += 1.0 - texture(uMask, vUv + vec2(stepV.x, 0.0)).a;\n"
          + "    innerHole += 1.0 - texture(uMask, vUv - vec2(stepV.x, 0.0)).a;\n"
          + "    innerHole += 1.0 - texture(uMask, vUv + vec2(0.0, stepV.y)).a;\n"
          + "    innerHole += 1.0 - texture(uMask, vUv - vec2(0.0, stepV.y)).a;\n"
          + "    innerHole = clamp(innerHole * 0.45, 0.0, 1.0);\n"
          + "    if (fillAlpha > 1.5) {\n"
          + "      // SkyGlass Chrome/Cloud Mirror Reflection (matches reflective sky hand with glowing rim)\n"
          + "      float skyStrength = clamp(fillAlpha - 2.0, 0.10, 0.96);\n"
          + "      vec2 p = vUv * vec2(4.2, 3.6) + vec2(t * 0.14, -t * 0.06);\n"
          + "      float c1 = sin(p.x * 1.7 + sin(p.y * 2.1 + t * 0.4)) * 0.5 + 0.5;\n"
          + "      float c2 = cos(p.y * 2.9 - p.x * 1.3 + t * 0.25) * 0.5 + 0.5;\n"
          + "      float c3 = sin((p.x + p.y) * 3.8 - t * 0.35) * 0.5 + 0.5;\n"
          + "      float cloud = smoothstep(0.28, 0.78, c1 * 0.48 + c2 * 0.34 + c3 * 0.18);\n"
          + "      vec3 darkSky = vec3(0.09, 0.11, 0.16);\n"
          + "      vec3 midSky = mix(vec3(0.28, 0.34, 0.44), center.rgb * 0.55 + vec3(0.22), 0.25);\n"
          + "      vec3 brightCloud = vec3(0.92, 0.95, 1.00);\n"
          + "      vec3 refl = mix(mix(darkSky, midSky, clamp(1.15 - vUv.y, 0.0, 1.0)), brightCloud, cloud * 0.85);\n"
          + "      refl = mix(refl, vec3(1.0), innerHole * 0.55);\n"
          + "      outColor = vec4(clamp(refl, 0.0, 1.0), clamp(skyStrength + innerHole * 0.25, 0.25, 0.96));\n"
          + "      return;\n"
          + "    }\n"
          + "    vec3 cIn = mix(center.rgb, pc.p1.rgb, auroraMix);\n"
          + "    cIn = mix(cIn, vec3(1.0), innerHole * 0.25);\n"
          + "    float aIn = clamp(fillAlpha * (0.42 + 0.38 * wave + innerHole * 0.72), 0.0, 0.72);\n"
          + "    outColor = vec4(cIn, aIn);\n"
          + "    return;\n"
          + "  }\n"
          + "  vec4 halo = texture(uHalo, vUv);\n"
          + "  float maxHit = 0.0;\n"
          + "  float sumHit = 0.0;\n"
          + "  vec3 edgeRgbAcc = vec3(0.0);\n"
          + "  float edgeW = 0.0;\n"
          + "  for (int i = 0; i < 12; i++) {\n"
          + "    float ang = float(i) * 0.52359878;\n"
          + "    vec2 dir = vec2(cos(ang), sin(ang)) * texel;\n"
          + "    vec4 s1 = texture(uMask, vUv + dir * widthPx);\n"
          + "    vec4 s2 = texture(uMask, vUv + dir * (widthPx * 0.52));\n"
          + "    float a1 = s1.a;\n"
          + "    float a2 = s2.a;\n"
          + "    maxHit = max(maxHit, max(a1, a2));\n"
          + "    sumHit += a1 * 0.65 + a2 * 1.15;\n"
          + "    edgeRgbAcc += s1.rgb * a1 + s2.rgb * (a2 * 1.35);\n"
          + "    edgeW += a1 + a2 * 1.35;\n"
          + "  }\n"
          + "  float edge = clamp(max(maxHit * 0.82, sumHit * 0.14), 0.0, 1.0);\n"
          + "  float bloomA = pow(clamp(halo.a, 0.0, 1.0), 0.74) * clamp(intensity * 0.82, 0.0, 1.35);\n"
          + "  float rimA = smoothstep(0.08, 0.78, edge) * clamp(0.68 + 0.30 * intensity, 0.0, 1.0);\n"
          + "  float outA = clamp(max(rimA, bloomA) + rimA * bloomA * 0.22, 0.0, 0.96);\n"
          + "  if (outA <= 0.003) discard;\n"
          + "  vec3 haloRgb = halo.a > 0.002 ? clamp(halo.rgb / halo.a, 0.0, 1.0) : vec3(1.0);\n"
          + "  vec3 edgeRgb = edgeW > 0.002 ? clamp(edgeRgbAcc / edgeW, 0.0, 1.0) : haloRgb;\n"
          + "  vec3 baseRgb = mix(haloRgb, edgeRgb, clamp(rimA * 1.25, 0.0, 1.0));\n"
          + "  vec3 finalRgb = mix(baseRgb, pc.p1.rgb, auroraMix);\n"
          + "  finalRgb = mix(finalRgb, vec3(1.0), rimA * 0.34);\n"
          + "  outColor = vec4(clamp(finalRgb, 0.0, 1.0), outA);\n"
          + "}\n";

    private static final String UI_SDF_VERT =
            "#version 450\n"
          + "layout(push_constant) uniform PC { vec2 uViewport; float uPixel; } pc;\n"
          + "layout(location = 0) in vec4 iBounds;\n"
          + "layout(location = 1) in vec4 iRadii;\n"
          + "layout(location = 2) in vec4 iParams;\n"
          + "layout(location = 3) in uvec4 iColors;\n"
          + "layout(location = 0) out vec2 vLocal;\n"
          + "layout(location = 1) out vec2 vHalf;\n"
          + "layout(location = 2) out vec4 vRadii;\n"
          + "layout(location = 3) out vec4 vParams;\n"
          + "layout(location = 4) out vec4 vColTL;\n"
          + "layout(location = 5) out vec4 vColTR;\n"
          + "layout(location = 6) out vec4 vColBR;\n"
          + "layout(location = 7) out vec4 vColBL;\n"
          + "layout(location = 8) out vec2 vUv;\n"
          + "layout(location = 9) out vec2 vScreenUv;\n"
          + "vec4 unpack(uint c) {\n"
          + "  return vec4(float((c >> 16) & 255u), float((c >> 8) & 255u), float(c & 255u), float((c >> 24) & 255u)) / 255.0;\n"
          + "}\n"
          + "void main() {\n"
          + "  vec2 corners[6] = vec2[](vec2(0,0), vec2(0,1), vec2(1,1), vec2(0,0), vec2(1,1), vec2(1,0));\n"
          + "  vec2 u = corners[gl_VertexIndex];\n"
          + "  float pad = max(2.0, iParams.y * 2.5 + iParams.x);\n"
          + "  vec2 pos, halfExt, localPos;\n"
          + "  if (iParams.w > 1.5) {\n"
          + "    vec2 a = iBounds.xy, b = iBounds.zw;\n"
          + "    vec2 mn = min(a, b) - vec2(pad), mx = max(a, b) + vec2(pad);\n"
          + "    pos = mix(mn, mx, u);\n"
          + "    localPos = pos;\n"
          + "    halfExt = a;\n"
          + "    vRadii = vec4(b, iParams.x * 0.5, 0.0);\n"
          + "  } else {\n"
          + "    vec2 origin = iBounds.xy - vec2(pad);\n"
          + "    vec2 ext = iBounds.zw + vec2(pad * 2.0);\n"
          + "    pos = origin + u * ext;\n"
          + "    halfExt = iBounds.zw * 0.5;\n"
          + "    localPos = pos - (iBounds.xy + halfExt);\n"
          + "    vRadii = iRadii;\n"
          + "  }\n"
          + "  vec2 ndc = (pos / pc.uViewport) * 2.0 - 1.0;\n"
          + "  gl_Position = vec4(ndc, 0.0, 1.0);\n"
          + "  vLocal = localPos;\n"
          + "  vHalf = halfExt;\n"
          + "  vParams = iParams;\n"
          + "  vColTL = unpack(iColors.x);\n"
          + "  vColTR = unpack(iColors.y);\n"
          + "  vColBR = unpack(iColors.z);\n"
          + "  vColBL = unpack(iColors.w);\n"
          + "  vUv = clamp((pos - iBounds.xy) / max(iBounds.zw, vec2(1e-4)), 0.0, 1.0);\n"
          + "  vScreenUv = pos / pc.uViewport;\n"
          + "}\n";

    private static final String UI_SDF_FRAG =
            "#version 450\n"
          + "layout(set = 0, binding = 0) uniform sampler2D uBlurTex;\n"
          + "layout(push_constant) uniform PC { vec2 uViewport; float uPixel; } pc;\n"
          + "layout(location = 0) in vec2 vLocal;\n"
          + "layout(location = 1) in vec2 vHalf;\n"
          + "layout(location = 2) in vec4 vRadii;\n"
          + "layout(location = 3) in vec4 vParams;\n"
          + "layout(location = 4) in vec4 vColTL;\n"
          + "layout(location = 5) in vec4 vColTR;\n"
          + "layout(location = 6) in vec4 vColBR;\n"
          + "layout(location = 7) in vec4 vColBL;\n"
          + "layout(location = 8) in vec2 vUv;\n"
          + "layout(location = 9) in vec2 vScreenUv;\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "float sdRoundBox(vec2 p, vec2 b, vec4 r) {\n"
          + "  vec2 s = (p.x > 0.0) ? vec2(r.y, r.z) : vec2(r.x, r.w);\n"
          + "  float rad = (p.y > 0.0) ? s.y : s.x;\n"
          + "  rad = min(rad, min(b.x, b.y));\n"
          + "  vec2 q = abs(p) - b + vec2(rad);\n"
          + "  return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - rad;\n"
          + "}\n"
          + "float sdSegment(vec2 p, vec2 a, vec2 b) {\n"
          + "  vec2 pa = p - a, ba = b - a;\n"
          + "  float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1e-6), 0.0, 1.0);\n"
          + "  return length(pa - ba * h);\n"
          + "}\n"
          + "void main() {\n"
          + "  float aa = max(0.55, pc.uPixel * 0.85);\n"
          + "  if (vParams.w > 1.5) {\n"
          + "    float d = sdSegment(vLocal, vHalf, vRadii.xy) - vRadii.z;\n"
          + "    float cov = 1.0 - smoothstep(-aa, aa, d);\n"
          + "    if (cov <= 0.002) discard;\n"
          + "    outColor = vec4(vColTL.rgb, vColTL.a * cov);\n"
          + "    return;\n"
          + "  }\n"
          + "  float d = sdRoundBox(vLocal, vHalf, vRadii);\n"
          + "  if (vParams.w > 0.5) {\n"
          + "    float cov = 1.0 - smoothstep(-aa, aa, d);\n"
          + "    if (cov <= 0.002) discard;\n"
          + "    vec3 blurred = texture(uBlurTex, clamp(vScreenUv, vec2(0.002), vec2(0.998))).rgb;\n"
          + "    // Gentle vibrancy boost so world colors glow cleanly through frosted acrylic\n"
          + "    float blurLuma = dot(blurred, vec3(0.2126, 0.7152, 0.0722));\n"
          + "    blurred = mix(vec3(blurLuma), blurred, 1.18);\n"
          + "    // Adaptive contrast guard: compress harsh bright snow/sky on dark glass, lift deep caves on light glass\n"
          + "    float tintLuma = dot(vColTL.rgb, vec3(0.2126, 0.7152, 0.0722));\n"
          + "    if (tintLuma < 0.45) {\n"
          + "      float excess = max(0.0, blurLuma - 0.34);\n"
          + "      blurred /= (1.0 + excess * 1.15);\n"
          + "    } else {\n"
          + "      float deficit = max(0.0, 0.42 - blurLuma);\n"
          + "      blurred = mix(blurred, vec3(0.88, 0.85, 0.90), deficit * 0.65);\n"
          + "    }\n"
          + "    vec3 rgb = mix(blurred, vColTL.rgb, vColTL.a);\n"
          + "    // Subtle top optical sheen + tactile frosted micro-grain\n"
          + "    float sheen = pow(clamp(1.0 - vUv.y, 0.0, 1.0), 2.4) * (tintLuma < 0.45 ? 0.045 : 0.065);\n"
          + "    float grain = (fract(sin(dot(floor(gl_FragCoord.xy), vec2(12.9898, 78.233))) * 43758.5453) - 0.5) * 0.016;\n"
          + "    rgb = clamp(rgb + vec3(sheen + grain), 0.0, 1.0);\n"
          + "    outColor = vec4(rgb, cov);\n"
          + "    return;\n"
          + "  }\n"
          + "  vec4 topCol = mix(vColTL, vColTR, vUv.x);\n"
          + "  vec4 botCol = mix(vColBL, vColBR, vUv.x);\n"
          + "  vec4 col = mix(topCol, botCol, vUv.y);\n"
          + "  float cov;\n"
          + "  if (vParams.y > 0.01) {\n"
          + "    cov = 1.0 - smoothstep(-vParams.y, vParams.y, d);\n"
          + "    cov = cov * cov;\n"
          + "  } else if (vParams.x > 0.01) {\n"
          + "    float outer = 1.0 - smoothstep(-aa, aa, d);\n"
          + "    float inner = 1.0 - smoothstep(-aa, aa, d + vParams.x);\n"
          + "    cov = max(0.0, outer - inner);\n"
          + "  } else {\n"
          + "    cov = 1.0 - smoothstep(-aa, aa, d);\n"
          + "  }\n"
          + "  if (cov <= 0.002) discard;\n"
          + "  outColor = vec4(col.rgb, col.a * cov);\n"
          + "}\n";

    private static final String UI_TEX_VERT =
            "#version 450\n"
          + "layout(push_constant) uniform PC { vec2 uViewport; float uPixel; } pc;\n"
          + "layout(location = 0) in vec4 iBounds;\n"
          + "layout(location = 1) in vec4 iUv;\n"
          + "layout(location = 2) in vec4 iRadii;\n"
          + "layout(location = 3) in uvec4 iColors;\n"
          + "layout(location = 0) out vec2 vUv;\n"
          + "layout(location = 1) out vec2 vLocal;\n"
          + "layout(location = 2) out vec2 vHalf;\n"
          + "layout(location = 3) out vec4 vRadii;\n"
          + "layout(location = 4) out vec4 vTint;\n"
          + "vec4 unpack(uint c) {\n"
          + "  return vec4(float((c >> 16) & 255u), float((c >> 8) & 255u), float(c & 255u), float((c >> 24) & 255u)) / 255.0;\n"
          + "}\n"
          + "void main() {\n"
          + "  vec2 corners[6] = vec2[](vec2(0,0), vec2(0,1), vec2(1,1), vec2(0,0), vec2(1,1), vec2(1,0));\n"
          + "  vec2 u = corners[gl_VertexIndex];\n"
          + "  vec2 pos = iBounds.xy + u * iBounds.zw;\n"
          + "  gl_Position = vec4((pos / pc.uViewport) * 2.0 - 1.0, 0.0, 1.0);\n"
          + "  vUv = mix(iUv.xy, iUv.zw, u);\n"
          + "  vHalf = iBounds.zw * 0.5;\n"
          + "  vLocal = pos - (iBounds.xy + vHalf);\n"
          + "  vRadii = iRadii;\n"
          + "  vTint = unpack(iColors.x);\n"
          + "}\n";

    private static final String UI_TEX_FRAG =
            "#version 450\n"
          + "layout(set = 0, binding = 0) uniform sampler2D uTex;\n"
          + "layout(push_constant) uniform PC { vec2 uViewport; float uPixel; } pc;\n"
          + "layout(location = 0) in vec2 vUv;\n"
          + "layout(location = 1) in vec2 vLocal;\n"
          + "layout(location = 2) in vec2 vHalf;\n"
          + "layout(location = 3) in vec4 vRadii;\n"
          + "layout(location = 4) in vec4 vTint;\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "float sdRoundBox(vec2 p, vec2 b, vec4 r) {\n"
          + "  vec2 s = (p.x > 0.0) ? vec2(r.y, r.z) : vec2(r.x, r.w);\n"
          + "  float rad = (p.y > 0.0) ? s.y : s.x;\n"
          + "  rad = min(rad, min(b.x, b.y));\n"
          + "  vec2 q = abs(p) - b + vec2(rad);\n"
          + "  return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - rad;\n"
          + "}\n"
          + "void main() {\n"
          + "  vec4 tex = texture(uTex, vUv);\n"
          + "  float cov = 1.0;\n"
          + "  if (max(max(vRadii.x, vRadii.y), max(vRadii.z, vRadii.w)) > 0.01) {\n"
          + "    float aa = max(0.55, pc.uPixel * 0.85);\n"
          + "    cov = 1.0 - smoothstep(-aa, aa, sdRoundBox(vLocal, vHalf, vRadii));\n"
          + "    if (cov <= 0.002) discard;\n"
          + "  }\n"
          + "  vec4 outC = tex * vTint;\n"
          + "  outC.a *= cov;\n"
          + "  if (outC.a <= 0.002) discard;\n"
          + "  outColor = outC;\n"
          + "}\n";

    private static final class AtlasGpuPage {
        long image, memory, view, descSet;
        int uploadedRevision = -1;
    }

    private static final class RetiredAtlasPage {
        final long image, memory, view, descSet, retireFrame;
        RetiredAtlasPage(long image, long memory, long view, long descSet, long retireFrame) {
            this.image = image;
            this.memory = memory;
            this.view = view;
            this.descSet = descSet;
            this.retireFrame = retireFrame;
        }
    }

    private final VkEngine engine;
    private final VkContext ctx;
    private final long samplerDescLayout;
    private final long postDescLayout;
    private final long shaderCompDescLayout;
    private static final int DESCRIPTORS_PER_POOL = 2048;
    private final java.util.List<Long> descriptorPools = new java.util.ArrayList<>();
    private int remainingDescriptors;
    private final long linearSampler;
    private final long nearestSampler;
    private final long blurRenderPass;
    private final long blurPipelineLayout;
    private final long uiPipelineLayout;
    private final long postPipelineLayout;
    private final long shaderCompPipelineLayout;
    private final long glowPipelineLayout;
    private final long kawaseDownPipeline;
    private final long kawaseUpPipeline;
    private final long bloomExtractPipeline;
    private final long postCompositePipeline;
    private final long motionBlurPipeline;
    private final long shaderCompositePipeline;
    private final long silhouetteGlowPipeline;
    private final long sdfPipeline;
    private final long texPipeline;

    // Dual Kawase blur ping-pong targets
    private long blurHalfImg, blurHalfMem, blurHalfView, blurHalfFb, blurHalfDesc;
    private long blurQtrImg, blurQtrMem, blurQtrView, blurQtrFb, blurQtrDesc;
    private long sceneColorDesc;
    private long sceneColorOnlyFb;
    private long sceneDepthViewRef;
    private int blurW, blurH, qtrW, qtrH;

    // Lazy full-res scene copy target for zero-hazard native Vulkan post-processing (allocated only if enabled)
    private long postCopyImg, postCopyMem, postCopyView, postCopySingleDesc, postPairDesc, shaderTriDesc;
    private int postCopyW, postCopyH;
    // Lazy temporal accumulation buffer for Native Vulkan Motion Blur
    private long motionAccumImg, motionAccumMem, motionAccumView, motionPairDesc;
    private int motionAccumW, motionAccumH;
    private boolean motionAccumValid;
    private final float[] postPushScratch = new float[8];
    private final float[] shaderPushScratch = new float[24];
    private long customShaderCompositePipeline;
    private long loadedCustomShaderVersion = -1L;

    // Descriptor sets for lazy silhouette glow mask compositing
    private long maskSingleDesc, maskPairDesc;
    private final float[] glowPushScratch = new float[12];

    private final Map<Integer, AtlasGpuPage> atlasPages = new HashMap<>();
    private final java.util.List<RetiredAtlasPage> retiredAtlasPages = new java.util.ArrayList<>();
    private final java.util.ArrayDeque<Long> freeSamplerSets = new java.util.ArrayDeque<>();
    private final Map<Integer, Integer> billboardAtlasTexIds = new HashMap<>();
    private final Map<Integer, Integer> billboardAtlasRevs = new HashMap<>();
    private final Map<Long, Long> externalViewDescs = new HashMap<>();
    private final float[] uiPushScratch = new float[4];
    private final float[] blurPushScratch = new float[4];
    private int lastOps;

    public VkUiRenderer(VkEngine engine) {
        this.engine = engine;
        this.ctx = engine.ctx;
        FontAtlas.shared().addEvictionListener(this);

        this.samplerDescLayout = createSamplerDescLayout();
        this.postDescLayout = createDualSamplerDescLayout();
        this.shaderCompDescLayout = createTriSamplerDescLayout();
        this.linearSampler = createSampler(VK10.VK_FILTER_LINEAR);
        this.nearestSampler = createSampler(VK10.VK_FILTER_NEAREST);
        this.blurRenderPass = createBlurRenderPass();
        this.blurPipelineLayout = createPipelineLayout(samplerDescLayout, 16);
        this.uiPipelineLayout = createPipelineLayout(samplerDescLayout, 16);
        this.postPipelineLayout = createPipelineLayout(postDescLayout, 32);
        this.shaderCompPipelineLayout = createPipelineLayout(shaderCompDescLayout, 96);
        this.glowPipelineLayout = createPipelineLayout(postDescLayout, 48);

        long fsVert = VkSpirvCompiler.createShaderModule(ctx.device, "ui_fs.vert", FULLSCREEN_VERT, Shaderc.shaderc_glsl_vertex_shader);
        long kDown = VkSpirvCompiler.createShaderModule(ctx.device, "ui_kdown.frag", KAWASE_DOWN_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        long kUp = VkSpirvCompiler.createShaderModule(ctx.device, "ui_kup.frag", KAWASE_UP_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        long bExt = VkSpirvCompiler.createShaderModule(ctx.device, "post_bloom.frag", BLOOM_EXTRACT_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        long pComp = VkSpirvCompiler.createShaderModule(ctx.device, "post_comp.frag", POST_COMPOSITE_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        long mBlur = VkSpirvCompiler.createShaderModule(ctx.device, "motion_blur.frag", MOTION_BLUR_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        long sComp = VkSpirvCompiler.createShaderModule(ctx.device, "shader_comp.frag", SHADER_COMPOSITE_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        long gOut = VkSpirvCompiler.createShaderModule(ctx.device, "glow_out.frag", GLOW_OUTLINE_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        long sdfV = VkSpirvCompiler.createShaderModule(ctx.device, "ui_sdf.vert", UI_SDF_VERT, Shaderc.shaderc_glsl_vertex_shader);
        long sdfF = VkSpirvCompiler.createShaderModule(ctx.device, "ui_sdf.frag", UI_SDF_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        long texV = VkSpirvCompiler.createShaderModule(ctx.device, "ui_tex.vert", UI_TEX_VERT, Shaderc.shaderc_glsl_vertex_shader);
        long texF = VkSpirvCompiler.createShaderModule(ctx.device, "ui_tex.frag", UI_TEX_FRAG, Shaderc.shaderc_glsl_fragment_shader);

        try {
            this.kawaseDownPipeline = createFullscreenPipeline(blurRenderPass, blurPipelineLayout, fsVert, kDown, false, false);
            this.kawaseUpPipeline = createFullscreenPipeline(blurRenderPass, blurPipelineLayout, fsVert, kUp, false, false);
            this.bloomExtractPipeline = createFullscreenPipeline(blurRenderPass, blurPipelineLayout, fsVert, bExt, false, false);
            this.postCompositePipeline = createFullscreenPipeline(engine.mainRenderPass, postPipelineLayout, fsVert, pComp, true, false);
            this.motionBlurPipeline = createFullscreenPipeline(blurRenderPass, postPipelineLayout, fsVert, mBlur, false, false);
            this.shaderCompositePipeline = createFullscreenPipeline(blurRenderPass, shaderCompPipelineLayout, fsVert, sComp, false, false);
            this.silhouetteGlowPipeline = createFullscreenPipeline(engine.mainRenderPass, glowPipelineLayout, fsVert, gOut, true, true);
            this.sdfPipeline = createInstancedUiPipeline(engine.mainRenderPass, uiPipelineLayout, sdfV, sdfF);
            this.texPipeline = createInstancedUiPipeline(engine.mainRenderPass, uiPipelineLayout, texV, texF);
        } finally {
            VK10.vkDestroyShaderModule(ctx.device, fsVert, null);
            VK10.vkDestroyShaderModule(ctx.device, kDown, null);
            VK10.vkDestroyShaderModule(ctx.device, kUp, null);
            VK10.vkDestroyShaderModule(ctx.device, bExt, null);
            VK10.vkDestroyShaderModule(ctx.device, pComp, null);
            VK10.vkDestroyShaderModule(ctx.device, mBlur, null);
            VK10.vkDestroyShaderModule(ctx.device, sComp, null);
            VK10.vkDestroyShaderModule(ctx.device, gOut, null);
            VK10.vkDestroyShaderModule(ctx.device, sdfV, null);
            VK10.vkDestroyShaderModule(ctx.device, sdfF, null);
            VK10.vkDestroyShaderModule(ctx.device, texV, null);
            VK10.vkDestroyShaderModule(ctx.device, texF, null);
        }

        onSceneTargetResized(engine.sceneWidth, engine.sceneHeight, engine.sceneColorView, engine.sceneDepthView);
    }

    public static void installDefault() {
        VkEngine e = VkEngine.get();
        if (e.isReady() && e.uiRenderer != null) {
            cn.sux1ng.client.render.ui.UiContext.configure(e.uiRenderer, VkUiRenderer::currentViewport);
        }
    }

    public static UiViewport currentViewport() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            VkEngine e = VkEngine.get();
            int w = Math.max(1, e.sceneWidth);
            int h = Math.max(1, e.sceneHeight);
            return new UiViewport(w, h, w, h, 1f);
        }
        ScaledResolution sr = new ScaledResolution(mc);
        return new UiViewport(
                (float) sr.getScaledWidth_double(),
                (float) sr.getScaledHeight_double(),
                Math.max(1, mc.displayWidth),
                Math.max(1, mc.displayHeight),
                Math.max(1f, sr.getScaleFactor()));
    }

    public void onSceneTargetResized(int w, int h, long sceneView, long depthView) {
        destroyBlurTargets();
        destroyPostCopyTarget();
        destroyMotionAccumTarget();
        sceneDepthViewRef = depthView;
        blurW = Math.max(2, w / 2);
        blurH = Math.max(2, h / 2);
        qtrW = Math.max(2, w / 4);
        qtrH = Math.max(2, h / 4);

        long[] hImg = ctx.createImage(blurW, blurH, 1, VK10.VK_FORMAT_R8G8B8A8_UNORM,
                VK10.VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK10.VK_IMAGE_USAGE_SAMPLED_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        blurHalfImg = hImg[0];
        blurHalfMem = hImg[1];
        blurHalfView = ctx.createImageView(blurHalfImg, VK10.VK_FORMAT_R8G8B8A8_UNORM, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1);
        blurHalfFb = createBlurFramebuffer(blurHalfView, blurW, blurH);
        blurHalfDesc = allocateOrUpdateSamplerSet(blurHalfDesc, blurHalfView);

        long[] qImg = ctx.createImage(qtrW, qtrH, 1, VK10.VK_FORMAT_R8G8B8A8_UNORM,
                VK10.VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK10.VK_IMAGE_USAGE_SAMPLED_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        blurQtrImg = qImg[0];
        blurQtrMem = qImg[1];
        blurQtrView = ctx.createImageView(blurQtrImg, VK10.VK_FORMAT_R8G8B8A8_UNORM, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1);
        blurQtrFb = createBlurFramebuffer(blurQtrView, qtrW, qtrH);
        blurQtrDesc = allocateOrUpdateSamplerSet(blurQtrDesc, blurQtrView);

        sceneColorDesc = allocateOrUpdateSamplerSet(sceneColorDesc, sceneView);
        sceneColorOnlyFb = createBlurFramebuffer(sceneView, Math.max(1, w), Math.max(1, h));

        VkCommandBuffer cmd = ctx.beginSingleTimeCommands();
        VkContext.cmdTransitionImage(cmd, blurHalfImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                0, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        VkContext.cmdTransitionImage(cmd, blurQtrImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                0, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        ctx.endSingleTimeCommands(cmd);
    }

    public void onMaskTargetResized(long maskView) {
        if (maskView == VK10.VK_NULL_HANDLE || blurHalfView == VK10.VK_NULL_HANDLE) return;
        maskSingleDesc = allocateOrUpdateSamplerSet(maskSingleDesc, maskView);
        maskPairDesc = allocateOrUpdateDualSamplerSet(maskPairDesc, maskView, blurHalfView);
    }

    public void compositeSilhouetteGlow(
            long maskImage,
            float outlineWidthPx, float glowRadius, float glowIntensity, float fillAlpha,
            boolean auroraFlow, float secR, float secG, float secB, float timeSec) {
        if (!engine.isReady() || maskImage == VK10.VK_NULL_HANDLE
                || maskSingleDesc == VK10.VK_NULL_HANDLE || maskPairDesc == VK10.VK_NULL_HANDLE
                || engine.sceneWidth <= 1 || engine.sceneHeight <= 1) {
            return;
        }
        engine.endRenderPassIfActive();
        VkCommandBuffer cmd = engine.ensureFrameRecording();

        // 1. Transition maskColorImage for sampling
        VkContext.cmdTransitionImage(cmd, maskImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);

        // 2. Dual-Kawase bloom pyramid over maskColorImage (reusing blurHalf / blurQtr targets)
        float rad = Math.max(0.4f, Math.min(4.0f, glowRadius));
        runBlurPass(cmd, blurHalfImg, blurHalfFb, blurW, blurH, kawaseDownPipeline, maskSingleDesc,
                1f / engine.sceneWidth, 1f / engine.sceneHeight, 1.15f * rad);
        runBlurPass(cmd, blurQtrImg, blurQtrFb, qtrW, qtrH, kawaseDownPipeline, blurHalfDesc,
                1f / blurW, 1f / blurH, 1.75f * rad);
        runBlurPass(cmd, blurHalfImg, blurHalfFb, blurW, blurH, kawaseUpPipeline, blurQtrDesc,
                1f / qtrW, 1f / qtrH, 1.65f * rad);

        // 3. Composite crisp neon outline + wide bloom halo onto sceneColorImage
        engine.beginMainRenderPassIfNeeded();
        glowPushScratch[0] = 1f / engine.sceneWidth;
        glowPushScratch[1] = 1f / engine.sceneHeight;
        glowPushScratch[2] = Math.max(0.75f, outlineWidthPx);
        glowPushScratch[3] = Math.max(0.05f, glowIntensity);
        glowPushScratch[4] = secR;
        glowPushScratch[5] = secG;
        glowPushScratch[6] = secB;
        glowPushScratch[7] = Math.max(0f, fillAlpha);
        glowPushScratch[8] = timeSec;
        glowPushScratch[9] = auroraFlow ? 1f : 0f;
        glowPushScratch[10] = rad;
        glowPushScratch[11] = 0f;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkViewport.Buffer vp = VkViewport.calloc(1, stack)
                    .x(0f).y(0f).width(engine.sceneWidth).height(engine.sceneHeight).minDepth(0f).maxDepth(1f);
            VK10.vkCmdSetViewport(cmd, 0, vp);
            setScissor(cmd, stack, 0, 0, engine.sceneWidth, engine.sceneHeight);
            VK10.vkCmdBindPipeline(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, silhouetteGlowPipeline);
            VK10.vkCmdBindDescriptorSets(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                    glowPipelineLayout, 0, stack.longs(maskPairDesc), null);
            VK10.vkCmdPushConstants(cmd, glowPipelineLayout,
                    VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT, 0, glowPushScratch);
            VK10.vkCmdDraw(cmd, 3, 1, 0, 0);
        }

        // 4. End render pass and restore maskColorImage back to COLOR_ATTACHMENT_OPTIMAL
        engine.endRenderPassIfActive();
        VkContext.cmdTransitionImage(cmd, maskImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK10.VK_ACCESS_SHADER_READ_BIT, VkContext.COLOR_ACCESS,
                VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);

        engine.blurBackdropDirty = true;
        engine.invalidateBoundState();
    }

    /**
     * Fullscreen depth-aware Vulkan Atmospheric PBR Shader composite pass:
     * volumetric distance mist, crepuscular sun shafts, Dual-Kawase HDR bloom, ACES filmic tone mapping,
     * and optional hot-compiled GLSL 450 {@code shaders/composite.frag} from external MeowVulkan packs.
     */
    public void applyShaderPackComposite(VkShaderPackManager.FrameUniforms u) {
        if (u == null || !u.active || !engine.isReady()
                || engine.sceneWidth <= 1 || engine.sceneHeight <= 1
                || sceneColorOnlyFb == VK10.VK_NULL_HANDLE || sceneDepthViewRef == VK10.VK_NULL_HANDLE) {
            return;
        }
        engine.endRenderPassIfActive();
        VkCommandBuffer cmd = engine.ensureFrameRecording();
        ensurePostCopyTarget(engine.sceneWidth, engine.sceneHeight);
        syncCustomCompositePipeline();

        // 1. Copy sceneColorImage -> postCopyImg
        VkContext.cmdTransitionImage(cmd, engine.sceneColorImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK10.VK_ACCESS_TRANSFER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);
        VkContext.cmdTransitionImage(cmd, postCopyImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK10.VK_ACCESS_SHADER_READ_BIT, VK10.VK_ACCESS_TRANSFER_WRITE_BIT,
                VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageCopy.Buffer region = VkImageCopy.calloc(1, stack);
            region.srcSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
            region.dstSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
            region.extent().set(engine.sceneWidth, engine.sceneHeight, 1);
            VK10.vkCmdCopyImage(cmd,
                    engine.sceneColorImage, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    postCopyImg, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    region);
        }

        VkContext.cmdTransitionImage(cmd, postCopyImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK10.VK_ACCESS_TRANSFER_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        VkContext.cmdTransitionImage(cmd, engine.sceneColorImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK10.VK_ACCESS_TRANSFER_READ_BIT, VkContext.COLOR_ACCESS,
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);

        // 2. Dual-Kawase HDR Bloom extract & blur
        VkShaderPackManager.ShaderProfile p = u.profile;
        if (p.bloomStrength > 0.002f) {
            runBloomExtractPass(cmd, postCopySingleDesc, p.bloomThreshold);
            runBlurPass(cmd, blurQtrImg, blurQtrFb, qtrW, qtrH, kawaseDownPipeline, blurHalfDesc,
                    1f / blurW, 1f / blurH, 2.0f);
            runBlurPass(cmd, blurHalfImg, blurHalfFb, blurW, blurH, kawaseUpPipeline, blurQtrDesc,
                    1f / qtrW, 1f / qtrH, 1.85f);
        }

        // 3. Transition sceneDepthImage for read-only shader sampling (zero hazard via color-only blurRenderPass!)
        VkContext.cmdTransitionImage(cmd, engine.sceneDepthImage, VK10.VK_IMAGE_ASPECT_DEPTH_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK10.VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                VkContext.DEPTH_STAGES, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);

        shaderPushScratch[0] = p.bloomStrength;
        shaderPushScratch[1] = p.vibrance;
        shaderPushScratch[2] = p.contrast;
        shaderPushScratch[3] = p.warmth;
        shaderPushScratch[4] = p.vignette;
        shaderPushScratch[5] = u.underwater;
        shaderPushScratch[6] = u.timeSec;
        shaderPushScratch[7] = p.exposure;
        shaderPushScratch[8] = p.fogDensity;
        shaderPushScratch[9] = p.godRayStrength;
        shaderPushScratch[10] = u.nearPlane;
        shaderPushScratch[11] = u.farPlane;
        shaderPushScratch[12] = p.mistR * 0.65f + u.skyR * 0.35f;
        shaderPushScratch[13] = p.mistG * 0.65f + u.skyG * 0.35f;
        shaderPushScratch[14] = p.mistB * 0.65f + u.skyB * 0.35f;
        shaderPushScratch[15] = u.sunFacing;
        shaderPushScratch[16] = u.sunScreenX;
        shaderPushScratch[17] = u.sunScreenY;
        shaderPushScratch[18] = u.rainStrength;
        shaderPushScratch[19] = p.acesFilmic ? 1.0f : 0.0f;
        shaderPushScratch[20] = VkShaderPackManager.get().ssaoEnabled ? 1.0f : 0.0f;
        shaderPushScratch[21] = u.sunElevation;
        shaderPushScratch[22] = 1.0f / Math.max(1, engine.sceneWidth);
        shaderPushScratch[23] = 1.0f / Math.max(1, engine.sceneHeight);

        long activePipe = customShaderCompositePipeline != VK10.VK_NULL_HANDLE
                ? customShaderCompositePipeline
                : shaderCompositePipeline;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkRenderPassBeginInfo rbi = VkRenderPassBeginInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO)
                    .renderPass(blurRenderPass)
                    .framebuffer(sceneColorOnlyFb);
            rbi.renderArea().offset().set(0, 0);
            rbi.renderArea().extent().set(engine.sceneWidth, engine.sceneHeight);
            VK10.vkCmdBeginRenderPass(cmd, rbi, VK10.VK_SUBPASS_CONTENTS_INLINE);

            VkViewport.Buffer vp = VkViewport.calloc(1, stack)
                    .x(0f).y(0f).width(engine.sceneWidth).height(engine.sceneHeight).minDepth(0f).maxDepth(1f);
            VK10.vkCmdSetViewport(cmd, 0, vp);
            setScissor(cmd, stack, 0, 0, engine.sceneWidth, engine.sceneHeight);

            VK10.vkCmdBindPipeline(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, activePipe);
            VK10.vkCmdBindDescriptorSets(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                    shaderCompPipelineLayout, 0, stack.longs(shaderTriDesc), null);
            VK10.vkCmdPushConstants(cmd, shaderCompPipelineLayout,
                    VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT, 0, shaderPushScratch);
            VK10.vkCmdDraw(cmd, 3, 1, 0, 0);
            VK10.vkCmdEndRenderPass(cmd);
        }

        // 4. Restore sceneDepthImage back to DEPTH_STENCIL_ATTACHMENT_OPTIMAL for subsequent HUD / hand rendering
        VkContext.cmdTransitionImage(cmd, engine.sceneDepthImage, VK10.VK_IMAGE_ASPECT_DEPTH_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK10.VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL,
                VK10.VK_ACCESS_SHADER_READ_BIT, VkContext.DEPTH_ACCESS,
                VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VkContext.DEPTH_STAGES);

        engine.blurBackdropDirty = true;
        engine.invalidateBoundState();
    }

    public void resetMotionBlurHistory() {
        motionAccumValid = false;
    }

    /**
     * Native Vulkan temporal + directional Motion Blur operating directly on the 3D scene color target
     * before 2D HUD rendering so menus, hotbar, and text stay razor-sharp.
     */
    public void applyMotionBlur(float blendFactor, float velX, float velY) {
        if (!engine.isReady() || engine.sceneWidth <= 1 || engine.sceneHeight <= 1
                || sceneColorOnlyFb == VK10.VK_NULL_HANDLE) {
            return;
        }
        engine.endRenderPassIfActive();
        VkCommandBuffer cmd = engine.ensureFrameRecording();
        ensurePostCopyTarget(engine.sceneWidth, engine.sceneHeight);
        ensureMotionAccumTarget(engine.sceneWidth, engine.sceneHeight);

        if (!motionAccumValid || blendFactor <= 0.005f) {
            copySceneToImage(cmd, engine.sceneColorImage, motionAccumImg, engine.sceneWidth, engine.sceneHeight);
            motionAccumValid = true;
            return;
        }

        // 1. Snapshot current 3D frame into postCopyImg
        copySceneToImage(cmd, engine.sceneColorImage, postCopyImg, engine.sceneWidth, engine.sceneHeight);

        // 2. Blend current (postCopyImg) + history (motionAccumImg) back into sceneColorImage
        postPushScratch[0] = Math.max(0.0f, Math.min(0.80f, blendFactor));
        postPushScratch[1] = velX;
        postPushScratch[2] = velY;
        postPushScratch[3] = 0f;
        postPushScratch[4] = postPushScratch[5] = postPushScratch[6] = postPushScratch[7] = 0f;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkRenderPassBeginInfo rbi = VkRenderPassBeginInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO)
                    .renderPass(blurRenderPass)
                    .framebuffer(sceneColorOnlyFb);
            rbi.renderArea().offset().set(0, 0);
            rbi.renderArea().extent().set(engine.sceneWidth, engine.sceneHeight);
            VK10.vkCmdBeginRenderPass(cmd, rbi, VK10.VK_SUBPASS_CONTENTS_INLINE);

            VkViewport.Buffer vp = VkViewport.calloc(1, stack)
                    .x(0f).y(0f).width(engine.sceneWidth).height(engine.sceneHeight).minDepth(0f).maxDepth(1f);
            VK10.vkCmdSetViewport(cmd, 0, vp);
            setScissor(cmd, stack, 0, 0, engine.sceneWidth, engine.sceneHeight);

            VK10.vkCmdBindPipeline(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, motionBlurPipeline);
            VK10.vkCmdBindDescriptorSets(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                    postPipelineLayout, 0, stack.longs(motionPairDesc), null);
            VK10.vkCmdPushConstants(cmd, postPipelineLayout,
                    VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT, 0, postPushScratch);
            VK10.vkCmdDraw(cmd, 3, 1, 0, 0);
            VK10.vkCmdEndRenderPass(cmd);
        }

        // 3. Persist blended result into motionAccumImg for next frame
        copySceneToImage(cmd, engine.sceneColorImage, motionAccumImg, engine.sceneWidth, engine.sceneHeight);
        engine.blurBackdropDirty = true;
        engine.invalidateBoundState();
    }

    private static void copySceneToImage(VkCommandBuffer cmd, long srcColorAttach, long dstSampled, int w, int h) {
        VkContext.cmdTransitionImage(cmd, srcColorAttach, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK10.VK_ACCESS_TRANSFER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);
        VkContext.cmdTransitionImage(cmd, dstSampled, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK10.VK_ACCESS_SHADER_READ_BIT, VK10.VK_ACCESS_TRANSFER_WRITE_BIT,
                VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageCopy.Buffer region = VkImageCopy.calloc(1, stack);
            region.srcSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
            region.dstSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
            region.extent().set(w, h, 1);
            VK10.vkCmdCopyImage(cmd, srcColorAttach, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    dstSampled, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
        }
        VkContext.cmdTransitionImage(cmd, dstSampled, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK10.VK_ACCESS_TRANSFER_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        VkContext.cmdTransitionImage(cmd, srcColorAttach, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK10.VK_ACCESS_TRANSFER_READ_BIT, VkContext.COLOR_ACCESS,
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);
    }

    private void ensureMotionAccumTarget(int w, int h) {
        if (motionAccumImg != VK10.VK_NULL_HANDLE && motionAccumW == w && motionAccumH == h) return;
        destroyMotionAccumTarget();
        motionAccumW = w;
        motionAccumH = h;
        long[] im = ctx.createImage(w, h, 1, VK10.VK_FORMAT_R8G8B8A8_UNORM,
                VK10.VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK10.VK_IMAGE_USAGE_SAMPLED_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        motionAccumImg = im[0];
        motionAccumMem = im[1];
        motionAccumView = ctx.createImageView(motionAccumImg, VK10.VK_FORMAT_R8G8B8A8_UNORM, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1);
        motionPairDesc = allocateOrUpdateDualSamplerSet(motionPairDesc, postCopyView, motionAccumView);
        motionAccumValid = false;
        VkCommandBuffer initCmd = ctx.beginSingleTimeCommands();
        VkContext.cmdTransitionImage(initCmd, motionAccumImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                0, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        ctx.endSingleTimeCommands(initCmd);
    }

    private void destroyMotionAccumTarget() {
        if (motionAccumView != VK10.VK_NULL_HANDLE) { VK10.vkDestroyImageView(ctx.device, motionAccumView, null); motionAccumView = 0; }
        if (motionAccumImg != VK10.VK_NULL_HANDLE) { VK10.vkDestroyImage(ctx.device, motionAccumImg, null); VK10.vkFreeMemory(ctx.device, motionAccumMem, null); motionAccumImg = motionAccumMem = 0; }
        motionAccumW = motionAccumH = 0;
        motionAccumValid = false;
    }

    private void syncCustomCompositePipeline() {
        VkShaderPackManager mgr = VkShaderPackManager.get();
        long ver = mgr.getCustomShaderVersion();
        if (ver == loadedCustomShaderVersion) return;
        loadedCustomShaderVersion = ver;
        if (customShaderCompositePipeline != VK10.VK_NULL_HANDLE) {
            VK10.vkDeviceWaitIdle(ctx.device);
            VK10.vkDestroyPipeline(ctx.device, customShaderCompositePipeline, null);
            customShaderCompositePipeline = VK10.VK_NULL_HANDLE;
        }
        VkShaderPackManager.PackEntry pack = mgr.getActivePack();
        if (pack == null || pack.customCompositeGlsl == null || pack.customCompositeGlsl.trim().isEmpty()) {
            return;
        }
        long vert = VK10.VK_NULL_HANDLE;
        long frag = VK10.VK_NULL_HANDLE;
        try {
            vert = VkSpirvCompiler.createShaderModule(ctx.device, "custom_fs.vert", FULLSCREEN_VERT, Shaderc.shaderc_glsl_vertex_shader);
            frag = VkSpirvCompiler.createShaderModule(ctx.device, pack.id + "/composite.frag", pack.customCompositeGlsl, Shaderc.shaderc_glsl_fragment_shader);
            customShaderCompositePipeline = createFullscreenPipeline(blurRenderPass, shaderCompPipelineLayout, vert, frag, false, false);
            mgr.setLastCustomCompileError("");
        } catch (Throwable t) {
            mgr.setLastCustomCompileError("Custom composite.frag fallback: " + t.getMessage());
            customShaderCompositePipeline = VK10.VK_NULL_HANDLE;
        } finally {
            if (vert != VK10.VK_NULL_HANDLE) VK10.vkDestroyShaderModule(ctx.device, vert, null);
            if (frag != VK10.VK_NULL_HANDLE) VK10.vkDestroyShaderModule(ctx.device, frag, null);
        }
    }

    @Override
    public void onPageEvicted(int pageId) {
        AtlasGpuPage p = atlasPages.remove(pageId);
        if (p != null && ctx.isInitialized()) {
            // Defer GPU destruction until in-flight frames finish (ZERO vkDeviceWaitIdle mid-frame!).
            retiredAtlasPages.add(new RetiredAtlasPage(p.image, p.memory, p.view, p.descSet, ctx.frameCounter));
        }
        Integer bbTex = billboardAtlasTexIds.remove(pageId);
        billboardAtlasRevs.remove(pageId);
        if (bbTex != null && engine.textures != null) {
            engine.textures.deleteTexture(bbTex);
        }
    }

    /** Called only when the last frame that could sample this image has completed. */
    void releaseTextureDescriptor(long storageSerial) {
        Long set = externalViewDescs.remove(storageSerial);
        if (set != null) freeSamplerSets.addLast(set);
    }

    public void processDeferredFrees(long frameCounter) {
        if (retiredAtlasPages.isEmpty() || !ctx.isInitialized()) return;
        java.util.Iterator<RetiredAtlasPage> it = retiredAtlasPages.iterator();
        while (it.hasNext()) {
            RetiredAtlasPage p = it.next();
            if (frameCounter - p.retireFrame >= VkContext.MAX_FRAMES_IN_FLIGHT) {
                if (p.view != VK10.VK_NULL_HANDLE) VK10.vkDestroyImageView(ctx.device, p.view, null);
                if (p.image != VK10.VK_NULL_HANDLE) VK10.vkDestroyImage(ctx.device, p.image, null);
                if (p.memory != VK10.VK_NULL_HANDLE) VK10.vkFreeMemory(ctx.device, p.memory, null);
                if (p.descSet != VK10.VK_NULL_HANDLE) {
                    freeSamplerSets.addLast(p.descSet);
                }
                it.remove();
            }
        }
    }

    public int consumeLastOps() {
        int v = lastOps;
        lastOps = 0;
        return v;
    }

    @Override
    public void execute(UiDrawList list, UiViewport viewport) {
        if (list == null || list.isEmpty() || !engine.isReady()) return;
        if (engine.state.isPerspectiveProjection()) {
            execute3dBillboard(list);
            return;
        }
        engine.flushWorldBatch();
        int n = list.size();
        lastOps += n;

        // 1. Check whether Kawase backdrop blur is requested and whether any FontAtlas page needs upload
        boolean needsBlur = false;
        boolean needsAtlasUpload = false;
        for (int i = 0; i < n; i++) {
            UiDrawList.Cmd c = list.get(i);
            if (c.op == UiDrawList.OP_BLUR_RECT) needsBlur = true;
            else if (c.op == UiDrawList.OP_TEXTURE_QUAD && c.texture instanceof FontAtlas.Page) {
                FontAtlas.Page pg = (FontAtlas.Page) c.texture;
                pg.syncPixels();
                AtlasGpuPage gp = atlasPages.get(pg.id);
                if (gp == null || gp.uploadedRevision != pg.revision) needsAtlasUpload = true;
            }
        }

        VkCommandBuffer cmd = engine.ensureFrameRecording();
        int frameIdx = engine.activeFrameIndex();

        boolean runBlur = needsBlur && engine.blurBackdropDirty;
        if (needsAtlasUpload || runBlur) {
            engine.endRenderPassIfActive();
        }
        if (needsAtlasUpload) {
            for (int i = 0; i < n; i++) {
                UiDrawList.Cmd c = list.get(i);
                if (c.op == UiDrawList.OP_TEXTURE_QUAD && c.texture instanceof FontAtlas.Page) {
                    ensureAtlasUploaded(cmd, frameIdx, (FontAtlas.Page) c.texture);
                }
            }
        }
        if (runBlur) {
            runKawaseBlurPasses(cmd);
            engine.blurBackdropDirty = false;
        }

        engine.beginMainRenderPassIfNeeded();

        int fbW = engine.sceneWidth;
        int fbH = engine.sceneHeight;
        int vpW = Math.max(1, Math.min(fbW, viewport.pixelWidth));
        int vpH = Math.max(1, Math.min(fbH, viewport.pixelHeight));
        int vpTopY = fbH - vpH;
        float uiW = Math.max(1f, viewport.logicalWidth);
        float uiH = Math.max(1f, viewport.logicalHeight);
        float pixelSize = viewport.pixelSize();
        uiPushScratch[0] = uiW;
        uiPushScratch[1] = uiH;
        uiPushScratch[2] = pixelSize;
        uiPushScratch[3] = 0f;
        long boundUiPipe = VK10.VK_NULL_HANDLE;
        long boundUiDesc = VK10.VK_NULL_HANDLE;
        boolean uiPushBound = false;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            // Standard positive top-down viewport for 2D UI shaders (aligned to GL bottom-left sub-viewport if smaller)
            VkViewport.Buffer vp = VkViewport.calloc(1, stack)
                    .x(0f).y(vpTopY).width(vpW).height(vpH).minDepth(0f).maxDepth(1f);
            VK10.vkCmdSetViewport(cmd, 0, vp);
            setScissor(cmd, stack, 0, vpTopY, vpW, vpH);

            int i = 0;
            while (i < n) {
                UiDrawList.Cmd c = list.get(i);
                if (c.op == UiDrawList.OP_CLIP) {
                    if (c.clipEnabled) {
                        int sx = clamp(Math.round(c.x * vpW / uiW), 0, vpW);
                        int sy = clamp(vpTopY + Math.round(c.y * vpH / uiH), vpTopY, fbH);
                        int ex = clamp(Math.round((c.x + c.w) * vpW / uiW), 0, vpW);
                        int ey = clamp(vpTopY + Math.round((c.y + c.h) * vpH / uiH), vpTopY, fbH);
                        setScissor(cmd, stack, sx, sy, Math.max(0, ex - sx), Math.max(0, ey - sy));
                    } else {
                        setScissor(cmd, stack, 0, vpTopY, vpW, vpH);
                    }
                    i++;
                    continue;
                }

                if (c.op == UiDrawList.OP_SDF_RECT || c.op == UiDrawList.OP_BLUR_RECT || c.op == UiDrawList.OP_LINE) {
                    int end = i + 1;
                    while (end < n) {
                        int op = list.get(end).op;
                        if (op != UiDrawList.OP_SDF_RECT && op != UiDrawList.OP_BLUR_RECT && op != UiDrawList.OP_LINE) break;
                        end++;
                    }
                    int count = end - i;
                    VkStagingRing.Slice slice = engine.ring.allocVertices(frameIdx, count * INSTANCE_STRIDE);
                    long addr = slice.address;
                    for (int k = i; k < end; k++) {
                        UiDrawList.Cmd cmdItem = list.get(k);
                        writeSdfInstance(addr, cmdItem);
                        addr += INSTANCE_STRIDE;
                    }
                    if (boundUiPipe != sdfPipeline) {
                        VK10.vkCmdBindPipeline(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, sdfPipeline);
                        boundUiPipe = sdfPipeline;
                    }
                    if (boundUiDesc != blurHalfDesc) {
                        VK10.vkCmdBindDescriptorSets(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                                uiPipelineLayout, 0, stack.longs(blurHalfDesc), null);
                        boundUiDesc = blurHalfDesc;
                    }
                    if (!uiPushBound) {
                        VK10.vkCmdPushConstants(cmd, uiPipelineLayout,
                                VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT, 0, uiPushScratch);
                        uiPushBound = true;
                    }
                    VK10.vkCmdBindVertexBuffers(cmd, 0, stack.longs(slice.buffer), stack.longs(slice.offset));
                    VK10.vkCmdDraw(cmd, 6, count, 0, 0);
                    i = end;
                    continue;
                }

                if (c.op == UiDrawList.OP_TEXTURE_QUAD) {
                    Object texKey = c.texture;
                    long descSet = resolveTextureDescriptor(texKey);
                    int end = i + 1;
                    while (end < n) {
                        UiDrawList.Cmd nxt = list.get(end);
                        if (nxt.op != UiDrawList.OP_TEXTURE_QUAD || nxt.texture != texKey) break;
                        end++;
                    }
                    if (descSet != VK10.VK_NULL_HANDLE) {
                        int count = end - i;
                        VkStagingRing.Slice slice = engine.ring.allocVertices(frameIdx, count * INSTANCE_STRIDE);
                        long addr = slice.address;
                        for (int k = i; k < end; k++) {
                            writeTexInstance(addr, list.get(k));
                            addr += INSTANCE_STRIDE;
                        }
                        if (boundUiPipe != texPipeline) {
                            VK10.vkCmdBindPipeline(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, texPipeline);
                            boundUiPipe = texPipeline;
                        }
                        if (boundUiDesc != descSet) {
                            VK10.vkCmdBindDescriptorSets(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                                    uiPipelineLayout, 0, stack.longs(descSet), null);
                            boundUiDesc = descSet;
                        }
                        if (!uiPushBound) {
                            VK10.vkCmdPushConstants(cmd, uiPipelineLayout,
                                    VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT, 0, uiPushScratch);
                            uiPushBound = true;
                        }
                        VK10.vkCmdBindVertexBuffers(cmd, 0, stack.longs(slice.buffer), stack.longs(slice.offset));
                        VK10.vkCmdDraw(cmd, 6, count, 0, 0);
                    }
                    i = end;
                    continue;
                }
                i++;
            }
        }
        engine.invalidateBoundState();
    }

    /**
     * Renders 3D world-space billboards (HitParticles petals/stars, NameTag cards, TNT timers)
     * through the active 3D ModelView/Projection/Depth pipeline instead of 2D ortho screen space.
     */
    private void execute3dBillboard(UiDrawList list) {
        VkRenderState st = engine.state;
        boolean prevTex0 = st.tex2dEnabled[0];
        boolean prevBlend = st.blendEnabled;
        int prevTexId = st.boundTexture[0];
        net.minecraft.client.renderer.Tessellator tess = net.minecraft.client.renderer.Tessellator.getInstance();
        net.minecraft.client.renderer.WorldRenderer wr = tess.getWorldRenderer();
        try {
            st.blendEnabled = true;
            st.blendSrcRgb = VkRenderState.GL_SRC_ALPHA;
            st.blendDstRgb = VkRenderState.GL_ONE_MINUS_SRC_ALPHA;
            st.blendSrcAlpha = VkRenderState.GL_ONE;
            st.blendDstAlpha = VkRenderState.GL_ZERO;
            for (int i = 0; i < list.size(); i++) {
                UiDrawList.Cmd c = list.get(i);
                if (c.op == UiDrawList.OP_SDF_RECT || c.op == UiDrawList.OP_BLUR_RECT) {
                    st.tex2dEnabled[0] = false;
                    float rad = Math.min(Math.max(Math.max(c.rTL, c.rTR), Math.max(c.rBR, c.rBL)), Math.min(c.w, c.h) * 0.5f);
                    if (c.op == UiDrawList.OP_SDF_RECT && c.param < -1e-4f) {
                        // Crisp rounded outline ring (thickness = -c.param)
                        float thick = Math.min(-c.param, Math.min(c.w, c.h) * 0.5f);
                        drawBillboardOutline(tess, wr, c.x, c.y, c.w, c.h, rad, thick, c.cTL);
                    } else if (c.op == UiDrawList.OP_SDF_RECT && c.param > 1e-4f) {
                        // Soft feathered shadow / bloom halo (feather = c.param)
                        drawBillboardBloom(tess, wr, c.x, c.y, c.w, c.h, rad, c.param, c.cTL);
                    } else {
                        // Filled rounded rect with 4-corner gradient interpolation
                        drawBillboardRoundedFill(tess, wr, c.x, c.y, c.w, c.h, rad, c.cTL, c.cTR, c.cBR, c.cBL);
                    }
                } else if (c.op == UiDrawList.OP_LINE) {
                    st.tex2dEnabled[0] = false;
                    int r = (c.cTL >>> 16) & 255, g = (c.cTL >>> 8) & 255, b = c.cTL & 255, a = (c.cTL >>> 24) & 255;
                    float dx = c.w - c.x, dy = c.h - c.y;
                    float len = (float) Math.hypot(dx, dy);
                    if (len > 1e-4f) {
                        float half = Math.max(0.25f, c.param * 0.5f);
                        float nx = -dy / len * half, ny = dx / len * half;
                        wr.begin(7, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_COLOR);
                        wr.pos(c.x + nx, c.y + ny, 0.0).color(r, g, b, a).endVertex();
                        wr.pos(c.x - nx, c.y - ny, 0.0).color(r, g, b, a).endVertex();
                        wr.pos(c.w - nx, c.h - ny, 0.0).color(r, g, b, a).endVertex();
                        wr.pos(c.w + nx, c.h + ny, 0.0).color(r, g, b, a).endVertex();
                        tess.draw();
                    }
                } else if (c.op == UiDrawList.OP_TEXTURE_QUAD && c.texture instanceof FontAtlas.Page) {
                    FontAtlas.Page pg = (FontAtlas.Page) c.texture;
                    int texId = ensureBillboardAtlasTexture(pg);
                    st.tex2dEnabled[0] = true;
                    st.boundTexture[0] = texId;
                    wr.begin(7, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_TEX_COLOR);
                    int end = i;
                    while (end < list.size()) {
                        UiDrawList.Cmd g = list.get(end);
                        if (g.op != UiDrawList.OP_TEXTURE_QUAD || g.texture != pg) break;
                        int r = (g.cTL >>> 16) & 255, gr = (g.cTL >>> 8) & 255, b = g.cTL & 255, a = (g.cTL >>> 24) & 255;
                        wr.pos(g.x, g.y + g.h, 0.0).tex(g.u0, g.v1).color(r, gr, b, a).endVertex();
                        wr.pos(g.x + g.w, g.y + g.h, 0.0).tex(g.u1, g.v1).color(r, gr, b, a).endVertex();
                        wr.pos(g.x + g.w, g.y, 0.0).tex(g.u1, g.v0).color(r, gr, b, a).endVertex();
                        wr.pos(g.x, g.y, 0.0).tex(g.u0, g.v0).color(r, gr, b, a).endVertex();
                        end++;
                    }
                    tess.draw();
                    i = end - 1;
                }
            }
        } finally {
            st.tex2dEnabled[0] = prevTex0;
            st.blendEnabled = prevBlend;
            st.boundTexture[0] = prevTexId;
        }
    }

    private static int sampleBilinearColor(float u, float v, int cTL, int cTR, int cBR, int cBL) {
        if (cTL == cTR && cTL == cBR && cTL == cBL) return cTL;
        float cu = Math.max(0f, Math.min(1f, u));
        float cv = Math.max(0f, Math.min(1f, v));
        int top = cn.sux1ng.client.render.ui.TonalScheme.mix(cTL, cTR, cu);
        int bot = cn.sux1ng.client.render.ui.TonalScheme.mix(cBL, cBR, cu);
        return cn.sux1ng.client.render.ui.TonalScheme.mix(top, bot, cv);
    }

    private static void drawBillboardRoundedFill(net.minecraft.client.renderer.Tessellator tess,
                                                 net.minecraft.client.renderer.WorldRenderer wr,
                                                 float x, float y, float w, float h, float rad,
                                                 int cTL, int cTR, int cBR, int cBL) {
        float cx = x + w * 0.5f, cy = y + h * 0.5f;
        int centerCol = sampleBilinearColor(0.5f, 0.5f, cTL, cTR, cBR, cBL);
        wr.begin(6, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_COLOR);
        wr.pos(cx, cy, 0.0).color((centerCol >>> 16) & 255, (centerCol >>> 8) & 255, centerCol & 255, (centerCol >>> 24) & 255).endVertex();
        int segs = rad > 0.1f ? 6 : 1;
        float[][] corners = {
                {x + w - rad, y + rad, -90f},
                {x + w - rad, y + h - rad, 0f},
                {x + rad, y + h - rad, 90f},
                {x + rad, y + rad, 180f}
        };
        float invW = w > 1e-4f ? 1f / w : 0f;
        float invH = h > 1e-4f ? 1f / h : 0f;
        for (int ci = 0; ci < 4; ci++) {
            for (int s = 0; s <= segs; s++) {
                double ang = Math.toRadians(corners[ci][2] + 90.0 * s / segs);
                float px = (float) (corners[ci][0] + Math.cos(ang) * rad);
                float py = (float) (corners[ci][1] + Math.sin(ang) * rad);
                int col = sampleBilinearColor((px - x) * invW, (py - y) * invH, cTL, cTR, cBR, cBL);
                wr.pos(px, py, 0.0).color((col >>> 16) & 255, (col >>> 8) & 255, col & 255, (col >>> 24) & 255).endVertex();
            }
        }
        double ang0 = Math.toRadians(-90.0);
        float px0 = (float) (corners[0][0] + Math.cos(ang0) * rad);
        float py0 = (float) (corners[0][1] + Math.sin(ang0) * rad);
        int col0 = sampleBilinearColor((px0 - x) * invW, (py0 - y) * invH, cTL, cTR, cBR, cBL);
        wr.pos(px0, py0, 0.0).color((col0 >>> 16) & 255, (col0 >>> 8) & 255, col0 & 255, (col0 >>> 24) & 255).endVertex();
        tess.draw();
    }

    private static void drawBillboardOutline(net.minecraft.client.renderer.Tessellator tess,
                                             net.minecraft.client.renderer.WorldRenderer wr,
                                             float x, float y, float w, float h, float rad, float thick, int color) {
        int r = (color >>> 16) & 255, g = (color >>> 8) & 255, b = color & 255, a = (color >>> 24) & 255;
        if (a <= 0) return;
        float inX = x + thick, inY = y + thick;
        float inW = Math.max(0f, w - thick * 2f), inH = Math.max(0f, h - thick * 2f);
        float inRad = Math.max(0f, Math.min(rad - thick, Math.min(inW, inH) * 0.5f));
        int segs = rad > 0.1f ? 6 : 1;
        float[][] outC = {
                {x + w - rad, y + rad, -90f},
                {x + w - rad, y + h - rad, 0f},
                {x + rad, y + h - rad, 90f},
                {x + rad, y + rad, 180f}
        };
        float[][] inC = {
                {inX + inW - inRad, inY + inRad, -90f},
                {inX + inW - inRad, inY + inH - inRad, 0f},
                {inX + inRad, inY + inH - inRad, 90f},
                {inX + inRad, inY + inRad, 180f}
        };
        wr.begin(5, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_COLOR); // GL_TRIANGLE_STRIP
        for (int ci = 0; ci < 4; ci++) {
            for (int s = 0; s <= segs; s++) {
                double ang = Math.toRadians(outC[ci][2] + 90.0 * s / segs);
                double cos = Math.cos(ang), sin = Math.sin(ang);
                wr.pos(outC[ci][0] + cos * rad, outC[ci][1] + sin * rad, 0.0).color(r, g, b, a).endVertex();
                wr.pos(inC[ci][0] + cos * inRad, inC[ci][1] + sin * inRad, 0.0).color(r, g, b, a).endVertex();
            }
        }
        double ang0 = Math.toRadians(-90.0);
        wr.pos(outC[0][0] + Math.cos(ang0) * rad, outC[0][1] + Math.sin(ang0) * rad, 0.0).color(r, g, b, a).endVertex();
        wr.pos(inC[0][0] + Math.cos(ang0) * inRad, inC[0][1] + Math.sin(ang0) * inRad, 0.0).color(r, g, b, a).endVertex();
        tess.draw();
    }

    private static void drawBillboardBloom(net.minecraft.client.renderer.Tessellator tess,
                                           net.minecraft.client.renderer.WorldRenderer wr,
                                           float x, float y, float w, float h, float rad, float blur, int color) {
        int r = (color >>> 16) & 255, g = (color >>> 8) & 255, b = color & 255, a = (color >>> 24) & 255;
        if (a <= 0) return;
        float pad = Math.max(1f, blur * 0.85f);
        float outX = x - pad, outY = y - pad, outW = w + pad * 2f, outH = h + pad * 2f;
        float outRad = Math.min(rad + pad, Math.min(outW, outH) * 0.5f);
        int coreA = Math.max(1, (int) (a * 0.65f));
        int segs = outRad > 0.1f ? 6 : 1;
        float[][] inC = {
                {x + w - rad, y + rad, -90f},
                {x + w - rad, y + h - rad, 0f},
                {x + rad, y + h - rad, 90f},
                {x + rad, y + rad, 180f}
        };
        float[][] outC = {
                {outX + outW - outRad, outY + outRad, -90f},
                {outX + outW - outRad, outY + outH - outRad, 0f},
                {outX + outRad, outY + outH - outRad, 90f},
                {outX + outRad, outY + outRad, 180f}
        };
        // Inner soft translucent core
        drawBillboardRoundedFill(tess, wr, x, y, w, h, rad,
                (coreA << 24) | (r << 16) | (g << 8) | b,
                (coreA << 24) | (r << 16) | (g << 8) | b,
                (coreA << 24) | (r << 16) | (g << 8) | b,
                (coreA << 24) | (r << 16) | (g << 8) | b);
        // Smooth outer radial feather (coreA -> 0)
        wr.begin(5, net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_COLOR);
        for (int ci = 0; ci < 4; ci++) {
            for (int s = 0; s <= segs; s++) {
                double ang = Math.toRadians(outC[ci][2] + 90.0 * s / segs);
                double cos = Math.cos(ang), sin = Math.sin(ang);
                wr.pos(inC[ci][0] + cos * rad, inC[ci][1] + sin * rad, 0.0).color(r, g, b, coreA).endVertex();
                wr.pos(outC[ci][0] + cos * outRad, outC[ci][1] + sin * outRad, 0.0).color(r, g, b, 0).endVertex();
            }
        }
        double ang0 = Math.toRadians(-90.0);
        wr.pos(inC[0][0] + Math.cos(ang0) * rad, inC[0][1] + Math.sin(ang0) * rad, 0.0).color(r, g, b, coreA).endVertex();
        wr.pos(outC[0][0] + Math.cos(ang0) * outRad, outC[0][1] + Math.sin(ang0) * outRad, 0.0).color(r, g, b, 0).endVertex();
        tess.draw();
    }

    private int ensureBillboardAtlasTexture(FontAtlas.Page page) {
        page.syncPixels();
        Integer id = billboardAtlasTexIds.get(page.id);
        Integer rev = billboardAtlasRevs.get(page.id);
        if (id == null) {
            id = engine.textures.genTexture();
            engine.textures.setTexParameter(id, 0x2801, 0x2601); // LINEAR
            engine.textures.setTexParameter(id, 0x2800, 0x2601);
            engine.textures.setTexParameter(id, 0x2802, 0x812F);
            engine.textures.setTexParameter(id, 0x2803, 0x812F);
            billboardAtlasTexIds.put(page.id, id);
        }
        if (rev == null || rev != page.revision) {
            int size = FontAtlas.ATLAS_SIZE;
            java.nio.ByteBuffer buf = MemoryUtil.memAlloc(size * size * 4);
            try {
                for (int px : page.pixels) buf.putInt(px);
                buf.flip();
                engine.endRenderPassIfActive();
                VkCommandBuffer cmd = engine.isFrameRecording() ? engine.activeCommandBuffer() : null;
                engine.textures.texImage2D(id, 0, size, size, 0x80E1, buf, engine.ring, cmd, engine.activeFrameIndex());
            } finally {
                MemoryUtil.memFree(buf);
            }
            billboardAtlasRevs.put(page.id, page.revision);
        }
        return id;
    }

    /**
     * Applies lightweight native Vulkan post-processing (Bloom, Vibrance, Contrast, Warmth,
     * Vignette, soft Underwater shimmer) to the 3D scene before 2D HUD/ClickGUI rendering.
     */
    public void applyWorldPostProcess(cn.sux1ng.client.mod.mods.render.PostProcessMod.Params p) {
        if (p == null || !engine.isReady() || engine.sceneWidth <= 1 || engine.sceneHeight <= 1) return;
        engine.endRenderPassIfActive();
        VkCommandBuffer cmd = engine.ensureFrameRecording();
        ensurePostCopyTarget(engine.sceneWidth, engine.sceneHeight);

        // 1. Copy sceneColor -> postCopyImg (zero-hazard full-res GPU copy)
        VkContext.cmdTransitionImage(cmd, engine.sceneColorImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK10.VK_ACCESS_TRANSFER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);
        VkContext.cmdTransitionImage(cmd, postCopyImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK10.VK_ACCESS_SHADER_READ_BIT, VK10.VK_ACCESS_TRANSFER_WRITE_BIT,
                VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageCopy.Buffer region = VkImageCopy.calloc(1, stack);
            region.srcSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
            region.dstSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
            region.extent().set(engine.sceneWidth, engine.sceneHeight, 1);
            VK10.vkCmdCopyImage(cmd, engine.sceneColorImage, VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    postCopyImg, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
        }
        VkContext.cmdTransitionImage(cmd, postCopyImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK10.VK_ACCESS_TRANSFER_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        VkContext.cmdTransitionImage(cmd, engine.sceneColorImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK10.VK_ACCESS_TRANSFER_READ_BIT, VkContext.COLOR_ACCESS,
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);

        // 2. Optional soft Bloom pyramid (reusing blurHalf/blurQtr buffers)
        if (p.bloomEnabled && p.bloomStrength > 0.005f) {
            runBloomExtractPass(cmd, postCopySingleDesc, p.bloomThreshold);
            runBlurPass(cmd, blurQtrImg, blurQtrFb, qtrW, qtrH, kawaseDownPipeline, blurHalfDesc,
                    1f / blurW, 1f / blurH, 2.0f);
            runBlurPass(cmd, blurHalfImg, blurHalfFb, blurW, blurH, kawaseUpPipeline, blurQtrDesc,
                    1f / qtrW, 1f / qtrH, 1.85f);
        }

        // 3. Fullscreen composite directly onto sceneColor inside mainRenderPass
        engine.beginMainRenderPassIfNeeded();
        postPushScratch[0] = p.bloomStrength;
        postPushScratch[1] = p.vibrance;
        postPushScratch[2] = p.contrast;
        postPushScratch[3] = p.warmth;
        postPushScratch[4] = p.vignette;
        postPushScratch[5] = p.underwater;
        postPushScratch[6] = p.timeSec;
        postPushScratch[7] = p.bloomEnabled ? 1f : 0f;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkViewport.Buffer vp = VkViewport.calloc(1, stack)
                    .x(0f).y(0f).width(engine.sceneWidth).height(engine.sceneHeight).minDepth(0f).maxDepth(1f);
            VK10.vkCmdSetViewport(cmd, 0, vp);
            setScissor(cmd, stack, 0, 0, engine.sceneWidth, engine.sceneHeight);
            VK10.vkCmdBindPipeline(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, postCompositePipeline);
            VK10.vkCmdBindDescriptorSets(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                    postPipelineLayout, 0, stack.longs(postPairDesc), null);
            VK10.vkCmdPushConstants(cmd, postPipelineLayout,
                    VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT, 0, postPushScratch);
            VK10.vkCmdDraw(cmd, 3, 1, 0, 0);
        }
        engine.blurBackdropDirty = true;
        engine.invalidateBoundState();
    }

    private void runBloomExtractPass(VkCommandBuffer cmd, long srcDesc, float threshold) {
        VkContext.cmdTransitionImage(cmd, blurHalfImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK10.VK_ACCESS_SHADER_READ_BIT, VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
                VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkRenderPassBeginInfo rbi = VkRenderPassBeginInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO)
                    .renderPass(blurRenderPass)
                    .framebuffer(blurHalfFb);
            rbi.renderArea().offset().set(0, 0);
            rbi.renderArea().extent().set(blurW, blurH);
            VK10.vkCmdBeginRenderPass(cmd, rbi, VK10.VK_SUBPASS_CONTENTS_INLINE);

            VkViewport.Buffer vp = VkViewport.calloc(1, stack)
                    .x(0f).y(0f).width(blurW).height(blurH).minDepth(0f).maxDepth(1f);
            VK10.vkCmdSetViewport(cmd, 0, vp);
            setScissor(cmd, stack, 0, 0, blurW, blurH);

            VK10.vkCmdBindPipeline(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, bloomExtractPipeline);
            VK10.vkCmdBindDescriptorSets(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                    blurPipelineLayout, 0, stack.longs(srcDesc), null);
            blurPushScratch[0] = 1f / engine.sceneWidth;
            blurPushScratch[1] = 1f / engine.sceneHeight;
            blurPushScratch[2] = threshold;
            blurPushScratch[3] = 0.14f;
            VK10.vkCmdPushConstants(cmd, blurPipelineLayout,
                    VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT, 0, blurPushScratch);
            VK10.vkCmdDraw(cmd, 3, 1, 0, 0);
            VK10.vkCmdEndRenderPass(cmd);
        }
        VkContext.cmdTransitionImage(cmd, blurHalfImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
    }

    private void ensurePostCopyTarget(int w, int h) {
        if (postCopyImg != VK10.VK_NULL_HANDLE && postCopyW == w && postCopyH == h) return;
        destroyPostCopyTarget();
        postCopyW = w;
        postCopyH = h;
        long[] im = ctx.createImage(w, h, 1, VK10.VK_FORMAT_R8G8B8A8_UNORM,
                VK10.VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK10.VK_IMAGE_USAGE_SAMPLED_BIT,
                VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        postCopyImg = im[0];
        postCopyMem = im[1];
        postCopyView = ctx.createImageView(postCopyImg, VK10.VK_FORMAT_R8G8B8A8_UNORM, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1);
        postCopySingleDesc = allocateOrUpdateSamplerSet(postCopySingleDesc, postCopyView);
        postPairDesc = allocateOrUpdateDualSamplerSet(postPairDesc, postCopyView, blurHalfView);
        if (sceneDepthViewRef != VK10.VK_NULL_HANDLE) {
            shaderTriDesc = allocateOrUpdateTriSamplerSet(shaderTriDesc, postCopyView, blurHalfView, sceneDepthViewRef);
        }
        VkCommandBuffer initCmd = ctx.beginSingleTimeCommands();
        VkContext.cmdTransitionImage(initCmd, postCopyImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_UNDEFINED, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                0, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        ctx.endSingleTimeCommands(initCmd);
    }

    private void destroyPostCopyTarget() {
        if (postCopyView != VK10.VK_NULL_HANDLE) { VK10.vkDestroyImageView(ctx.device, postCopyView, null); postCopyView = 0; }
        if (postCopyImg != VK10.VK_NULL_HANDLE) { VK10.vkDestroyImage(ctx.device, postCopyImg, null); VK10.vkFreeMemory(ctx.device, postCopyMem, null); postCopyImg = postCopyMem = 0; }
        postCopyW = postCopyH = 0;
    }

    private void runKawaseBlurPasses(VkCommandBuffer cmd) {
        VkContext.cmdTransitionImage(cmd, engine.sceneColorImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);

        // 5-pass silky Dual-Kawase pyramid (scene -> half -> qtr -> half -> qtr -> half)
        // Gives wide, creamy acrylic optical blur with zero extra framebuffer VRAM.
        runBlurPass(cmd, blurHalfImg, blurHalfFb, blurW, blurH, kawaseDownPipeline, sceneColorDesc,
                1f / engine.sceneWidth, 1f / engine.sceneHeight, 1.4f);
        runBlurPass(cmd, blurQtrImg, blurQtrFb, qtrW, qtrH, kawaseDownPipeline, blurHalfDesc,
                1f / blurW, 1f / blurH, 2.3f);
        runBlurPass(cmd, blurHalfImg, blurHalfFb, blurW, blurH, kawaseUpPipeline, blurQtrDesc,
                1f / qtrW, 1f / qtrH, 2.0f);
        runBlurPass(cmd, blurQtrImg, blurQtrFb, qtrW, qtrH, kawaseDownPipeline, blurHalfDesc,
                1f / blurW, 1f / blurH, 2.8f);
        runBlurPass(cmd, blurHalfImg, blurHalfFb, blurW, blurH, kawaseUpPipeline, blurQtrDesc,
                1f / qtrW, 1f / qtrH, 2.35f);

        VkContext.cmdTransitionImage(cmd, engine.sceneColorImage, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK10.VK_ACCESS_SHADER_READ_BIT, VkContext.COLOR_ACCESS,
                VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);
    }

    private void runBlurPass(
            VkCommandBuffer cmd, long dstImg, long dstFb, int w, int h,
            long pipeline, long srcDesc, float texelX, float texelY, float offset) {
        VkContext.cmdTransitionImage(cmd, dstImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL, VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK10.VK_ACCESS_SHADER_READ_BIT, VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
                VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkRenderPassBeginInfo rbi = VkRenderPassBeginInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO)
                    .renderPass(blurRenderPass)
                    .framebuffer(dstFb);
            rbi.renderArea().offset().set(0, 0);
            rbi.renderArea().extent().set(w, h);
            VK10.vkCmdBeginRenderPass(cmd, rbi, VK10.VK_SUBPASS_CONTENTS_INLINE);

            VkViewport.Buffer vp = VkViewport.calloc(1, stack).x(0).y(0).width(w).height(h).minDepth(0).maxDepth(1);
            VK10.vkCmdSetViewport(cmd, 0, vp);
            setScissor(cmd, stack, 0, 0, w, h);

            VK10.vkCmdBindPipeline(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
            VK10.vkCmdBindDescriptorSets(cmd, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS,
                    blurPipelineLayout, 0, stack.longs(srcDesc), null);
            blurPushScratch[0] = texelX;
            blurPushScratch[1] = texelY;
            blurPushScratch[2] = offset;
            blurPushScratch[3] = 0f;
            VK10.vkCmdPushConstants(cmd, blurPipelineLayout,
                    VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT, 0, blurPushScratch);
            VK10.vkCmdDraw(cmd, 3, 1, 0, 0);
            VK10.vkCmdEndRenderPass(cmd);
        }

        VkContext.cmdTransitionImage(cmd, dstImg, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK10.VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
    }

    private void ensureAtlasUploaded(VkCommandBuffer cmd, int frameIdx, FontAtlas.Page page) {
        AtlasGpuPage gp = atlasPages.get(page.id);
        int size = FontAtlas.ATLAS_SIZE;
        boolean brandNew = false;
        if (gp == null) {
            gp = new AtlasGpuPage();
            long[] im = ctx.createImage(size, size, 1, VK10.VK_FORMAT_B8G8R8A8_UNORM,
                    VK10.VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK10.VK_IMAGE_USAGE_SAMPLED_BIT,
                    VK10.VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
            gp.image = im[0];
            gp.memory = im[1];
            gp.view = ctx.createImageView(gp.image, VK10.VK_FORMAT_B8G8R8A8_UNORM, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1);
            gp.descSet = allocateOrUpdateSamplerSet(0, gp.view);
            atlasPages.put(page.id, gp);
            brandNew = true;
        }
        page.syncPixels();
        int rev = page.revision;
        if (gp.uploadedRevision == rev) return;

        int y0;
        int y1;
        if (brandNew || gp.uploadedRevision < 0 || gp.uploadedRevision + 1 != rev) {
            y0 = 0;
            y1 = Math.max(1, Math.min(size, page.maxUsedY));
        } else {
            y0 = Math.max(0, Math.min(size - 1, page.lastSyncY0));
            y1 = Math.max(y0 + 1, Math.min(size, page.lastSyncY1));
        }
        int rowCount = y1 - y0;
        int stripPixels = rowCount * size;
        int stripBytes = stripPixels * 4;
        boolean copyCornerTexel = brandNew || gp.uploadedRevision < 0 || y1 < size;

        int oldLayout = gp.uploadedRevision < 0 ? VK10.VK_IMAGE_LAYOUT_UNDEFINED : VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        VkContext.cmdTransitionImage(cmd, gp.image, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                oldLayout, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                gp.uploadedRevision < 0 ? 0 : VK10.VK_ACCESS_SHADER_READ_BIT, VK10.VK_ACCESS_TRANSFER_WRITE_BIT,
                gp.uploadedRevision < 0 ? VK10.VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT : VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT);

        try (MemoryStack stack = MemoryStack.stackPush()) {
            if (brandNew || gp.uploadedRevision < 0) {
                // Zero-staging GPU clear to transparent pure-white RGB (1,1,1,0) so unused texels have zero dark halo
                VkClearColorValue clearVal = VkClearColorValue.calloc(stack);
                clearVal.float32(0, 1.0f).float32(1, 1.0f).float32(2, 1.0f).float32(3, 0.0f);
                VkImageSubresourceRange range = VkImageSubresourceRange.calloc(stack)
                        .aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT)
                        .baseMipLevel(0).levelCount(1).baseArrayLayer(0).layerCount(1);
                VK10.vkCmdClearColorImage(cmd, gp.image, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, clearVal, range);
                VkContext.orderTransferWrites(cmd, gp.image, 1);
            }

            int[] pixels = page.pixels;
            VkStagingRing.Slice stg = engine.ring.allocStaging(frameIdx, stripBytes + (copyCornerTexel ? 16 : 0), 16L);
            long dst = stg.address;
            int srcOff = y0 * size;
            java.nio.IntBuffer dstInts = MemoryUtil.memIntBuffer(dst, stripPixels);
            dstInts.put(pixels, srcOff, stripPixels);

            if (copyCornerTexel) {
                MemoryUtil.memPutInt(dst + stripBytes, 0xFFFFFFFF);
                VkBufferImageCopy.Buffer regions = VkBufferImageCopy.calloc(2, stack);
                regions.get(0).bufferOffset(stg.offset)
                        .imageSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
                regions.get(0).imageOffset().set(0, y0, 0);
                regions.get(0).imageExtent().set(size, rowCount, 1);

                regions.get(1).bufferOffset(stg.offset + stripBytes)
                        .imageSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
                regions.get(1).imageOffset().set(size - 1, size - 1, 0);
                regions.get(1).imageExtent().set(1, 1, 1);
                VK10.vkCmdCopyBufferToImage(cmd, stg.buffer, gp.image, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, regions);
            } else {
                VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack).bufferOffset(stg.offset);
                region.imageSubresource().aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);
                region.imageOffset().set(0, y0, 0);
                region.imageExtent().set(size, rowCount, 1);
                VK10.vkCmdCopyBufferToImage(cmd, stg.buffer, gp.image, VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, region);
            }
        }
        VkContext.cmdTransitionImage(cmd, gp.image, VK10.VK_IMAGE_ASPECT_COLOR_BIT, 1,
                VK10.VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK10.VK_ACCESS_TRANSFER_WRITE_BIT, VK10.VK_ACCESS_SHADER_READ_BIT,
                VK10.VK_PIPELINE_STAGE_TRANSFER_BIT, VK10.VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT);
        gp.uploadedRevision = rev;
    }

    private long resolveTextureDescriptor(Object tex) {
        if (tex instanceof FontAtlas.Page) {
            AtlasGpuPage gp = atlasPages.get(((FontAtlas.Page) tex).id);
            return gp != null ? gp.descSet : VK10.VK_NULL_HANDLE;
        }
        if (tex instanceof ResourceLocation) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.getTextureManager() != null) {
                ResourceLocation rl = (ResourceLocation) tex;
                mc.getTextureManager().bindTexture(rl);
                ITextureObject obj = mc.getTextureManager().getTexture(rl);
                if (obj != null) {
                    return textureDescriptor(engine.textures.getValidTextureOrWhite(obj.getGlTextureId()));
                }
            }
        }
        return VK10.VK_NULL_HANDLE;
    }

    long textureDescriptor(VkTextureManager.Texture texture) {
        Long existing = externalViewDescs.get(texture.storageSerial);
        if (existing != null) return existing;
        long set = allocateOrUpdateSamplerSet(0, texture.imageView, nearestSampler);
        externalViewDescs.put(texture.storageSerial, set);
        return set;
    }

    private static void writeSdfInstance(long addr, UiDrawList.Cmd c) {
        if (c.op == UiDrawList.OP_LINE) {
            MemoryUtil.memPutFloat(addr, c.x);
            MemoryUtil.memPutFloat(addr + 4, c.y);
            MemoryUtil.memPutFloat(addr + 8, c.w);
            MemoryUtil.memPutFloat(addr + 12, c.h);
            MemoryUtil.memPutFloat(addr + 16, 0f);
            MemoryUtil.memPutFloat(addr + 20, 0f);
            MemoryUtil.memPutFloat(addr + 24, 0f);
            MemoryUtil.memPutFloat(addr + 28, 0f);
            MemoryUtil.memPutFloat(addr + 32, Math.max(0.5f, c.param));
            MemoryUtil.memPutFloat(addr + 36, 0f);
            MemoryUtil.memPutFloat(addr + 40, 0f);
            MemoryUtil.memPutFloat(addr + 44, 2f);
            MemoryUtil.memPutInt(addr + 48, c.cTL);
            MemoryUtil.memPutInt(addr + 52, c.cTR);
            MemoryUtil.memPutInt(addr + 56, c.cTR);
            MemoryUtil.memPutInt(addr + 60, c.cTL);
            return;
        }
        float stroke = (c.op == UiDrawList.OP_SDF_RECT && c.param < 0f) ? -c.param : 0f;
        float softness = (c.op == UiDrawList.OP_SDF_RECT && c.param > 0f) ? c.param : 0f;
        MemoryUtil.memPutFloat(addr, c.x);
        MemoryUtil.memPutFloat(addr + 4, c.y);
        MemoryUtil.memPutFloat(addr + 8, c.w);
        MemoryUtil.memPutFloat(addr + 12, c.h);
        MemoryUtil.memPutFloat(addr + 16, c.rTL);
        MemoryUtil.memPutFloat(addr + 20, c.rTR);
        MemoryUtil.memPutFloat(addr + 24, c.rBR);
        MemoryUtil.memPutFloat(addr + 28, c.rBL);
        MemoryUtil.memPutFloat(addr + 32, stroke);
        MemoryUtil.memPutFloat(addr + 36, softness);
        MemoryUtil.memPutFloat(addr + 40, 0f);
        MemoryUtil.memPutFloat(addr + 44, c.op == UiDrawList.OP_BLUR_RECT ? 1f : 0f);
        MemoryUtil.memPutInt(addr + 48, c.cTL);
        MemoryUtil.memPutInt(addr + 52, c.cTR);
        MemoryUtil.memPutInt(addr + 56, c.cBR);
        MemoryUtil.memPutInt(addr + 60, c.cBL);
    }

    private static void writeTexInstance(long addr, UiDrawList.Cmd c) {
        MemoryUtil.memPutFloat(addr, c.x);
        MemoryUtil.memPutFloat(addr + 4, c.y);
        MemoryUtil.memPutFloat(addr + 8, c.w);
        MemoryUtil.memPutFloat(addr + 12, c.h);
        MemoryUtil.memPutFloat(addr + 16, c.u0);
        MemoryUtil.memPutFloat(addr + 20, c.v0);
        MemoryUtil.memPutFloat(addr + 24, c.u1);
        MemoryUtil.memPutFloat(addr + 28, c.v1);
        MemoryUtil.memPutFloat(addr + 32, c.rTL);
        MemoryUtil.memPutFloat(addr + 36, c.rTR);
        MemoryUtil.memPutFloat(addr + 40, c.rBR);
        MemoryUtil.memPutFloat(addr + 44, c.rBL);
        MemoryUtil.memPutInt(addr + 48, c.cTL);
        MemoryUtil.memPutInt(addr + 52, 0);
        MemoryUtil.memPutInt(addr + 56, 0);
        MemoryUtil.memPutInt(addr + 60, 0);
    }

    private static void setScissor(VkCommandBuffer cmd, MemoryStack stack, int x, int y, int w, int h) {
        VkRect2D.Buffer sc = VkRect2D.calloc(1, stack);
        sc.offset().set(x, y);
        sc.extent().set(w, h);
        VK10.vkCmdSetScissor(cmd, 0, sc);
    }

    private long createSamplerDescLayout() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer b = VkDescriptorSetLayoutBinding.calloc(1, stack)
                    .binding(0)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .descriptorCount(1)
                    .stageFlags(VK10.VK_SHADER_STAGE_FRAGMENT_BIT);
            VkDescriptorSetLayoutCreateInfo ci = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO)
                    .pBindings(b);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateDescriptorSetLayout(ctx.device, ci, null, p), "uiDescLayout");
            return p.get(0);
        }
    }

    private long allocateSamplerSet(MemoryStack stack, long layout, int descriptorCount) {
        // Each layout uses at least one sampler. The descriptor budget also bounds the set count.
        if (remainingDescriptors < descriptorCount) {
            descriptorPools.add(createDescPool());
            remainingDescriptors = DESCRIPTORS_PER_POOL;
        }
        VkDescriptorSetAllocateInfo ai = VkDescriptorSetAllocateInfo.calloc(stack)
                .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO)
                .descriptorPool(descriptorPools.get(descriptorPools.size() - 1))
                .pSetLayouts(stack.longs(layout));
        LongBuffer p = stack.mallocLong(1);
        VkContext.check(VK10.vkAllocateDescriptorSets(ctx.device, ai, p), "allocUiSamplerSet");
        remainingDescriptors -= descriptorCount;
        return p.get(0);
    }

    private long createDescPool() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorPoolSize.Buffer sz = VkDescriptorPoolSize.calloc(1, stack)
                    .type(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .descriptorCount(DESCRIPTORS_PER_POOL);
            VkDescriptorPoolCreateInfo ci = VkDescriptorPoolCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO)
                    .maxSets(DESCRIPTORS_PER_POOL)
                    .pPoolSizes(sz);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateDescriptorPool(ctx.device, ci, null, p), "uiDescPool");
            return p.get(0);
        }
    }

    private long createSampler(int filter) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSamplerCreateInfo ci = VkSamplerCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO)
                    .minFilter(filter)
                    .magFilter(filter)
                    .mipmapMode(VK10.VK_SAMPLER_MIPMAP_MODE_NEAREST)
                    .addressModeU(VK10.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                    .addressModeV(VK10.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
                    .addressModeW(VK10.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateSampler(ctx.device, ci, null, p), "uiSampler");
            return p.get(0);
        }
    }

    private long allocateOrUpdateSamplerSet(long existingSet, long imageView) {
        return allocateOrUpdateSamplerSet(existingSet, imageView, linearSampler);
    }

    private long allocateOrUpdateSamplerSet(long existingSet, long imageView, long sampler) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long set = existingSet;
            if (set == VK10.VK_NULL_HANDLE && !freeSamplerSets.isEmpty()) {
                set = freeSamplerSets.removeFirst();
            }
            if (set == VK10.VK_NULL_HANDLE) {
                set = allocateSamplerSet(stack, samplerDescLayout, 1);
            }
            VkDescriptorImageInfo.Buffer img = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(sampler)
                    .imageView(imageView)
                    .imageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkWriteDescriptorSet.Buffer w = VkWriteDescriptorSet.calloc(1, stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                    .dstSet(set)
                    .dstBinding(0)
                    .descriptorCount(1)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .pImageInfo(img);
            VK10.vkUpdateDescriptorSets(ctx.device, w, null);
            return set;
        }
    }

    private long createBlurRenderPass() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkAttachmentDescription.Buffer att = VkAttachmentDescription.calloc(1, stack)
                    .format(VK10.VK_FORMAT_R8G8B8A8_UNORM)
                    .samples(VK10.VK_SAMPLE_COUNT_1_BIT)
                    .loadOp(VK10.VK_ATTACHMENT_LOAD_OP_DONT_CARE)
                    .storeOp(VK10.VK_ATTACHMENT_STORE_OP_STORE)
                    .stencilLoadOp(VK10.VK_ATTACHMENT_LOAD_OP_DONT_CARE)
                    .stencilStoreOp(VK10.VK_ATTACHMENT_STORE_OP_DONT_CARE)
                    .initialLayout(VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL)
                    .finalLayout(VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            VkAttachmentReference.Buffer ref = VkAttachmentReference.calloc(1, stack)
                    .attachment(0)
                    .layout(VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
            VkSubpassDescription.Buffer sp = VkSubpassDescription.calloc(1, stack)
                    .pipelineBindPoint(VK10.VK_PIPELINE_BIND_POINT_GRAPHICS)
                    .colorAttachmentCount(1)
                    .pColorAttachments(ref);
            VkRenderPassCreateInfo ci = VkRenderPassCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO)
                    .pAttachments(att)
                    .pSubpasses(sp);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateRenderPass(ctx.device, ci, null, p), "createBlurRp");
            return p.get(0);
        }
    }

    private long createBlurFramebuffer(long view, int w, int h) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkFramebufferCreateInfo ci = VkFramebufferCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO)
                    .renderPass(blurRenderPass)
                    .pAttachments(stack.longs(view))
                    .width(w).height(h).layers(1);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateFramebuffer(ctx.device, ci, null, p), "createBlurFb");
            return p.get(0);
        }
    }

    private long createPipelineLayout(long descLayout, int pushBytes) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPushConstantRange.Buffer pc = VkPushConstantRange.calloc(1, stack)
                    .stageFlags(VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT)
                    .offset(0)
                    .size(pushBytes);
            VkPipelineLayoutCreateInfo ci = VkPipelineLayoutCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO)
                    .pSetLayouts(stack.longs(descLayout))
                    .pPushConstantRanges(pc);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreatePipelineLayout(ctx.device, ci, null, p), "uiPipeLayout");
            return p.get(0);
        }
    }

    private long createDualSamplerDescLayout() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer b = VkDescriptorSetLayoutBinding.calloc(2, stack);
            b.get(0).binding(0).descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .descriptorCount(1).stageFlags(VK10.VK_SHADER_STAGE_FRAGMENT_BIT);
            b.get(1).binding(1).descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .descriptorCount(1).stageFlags(VK10.VK_SHADER_STAGE_FRAGMENT_BIT);
            VkDescriptorSetLayoutCreateInfo ci = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO)
                    .pBindings(b);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateDescriptorSetLayout(ctx.device, ci, null, p), "postDescLayout");
            return p.get(0);
        }
    }

    private long createTriSamplerDescLayout() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer b = VkDescriptorSetLayoutBinding.calloc(3, stack);
            for (int i = 0; i < 3; i++) {
                b.get(i).binding(i).descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                        .descriptorCount(1).stageFlags(VK10.VK_SHADER_STAGE_FRAGMENT_BIT);
            }
            VkDescriptorSetLayoutCreateInfo ci = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO)
                    .pBindings(b);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateDescriptorSetLayout(ctx.device, ci, null, p), "triDescLayout");
            return p.get(0);
        }
    }

    private long allocateOrUpdateTriSamplerSet(long existingSet, long view0, long view1, long depthView) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long set = existingSet;
            if (set == VK10.VK_NULL_HANDLE) {
                set = allocateSamplerSet(stack, shaderCompDescLayout, 3);
            }
            VkDescriptorImageInfo.Buffer i0 = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(linearSampler).imageView(view0).imageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkDescriptorImageInfo.Buffer i1 = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(linearSampler).imageView(view1).imageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkDescriptorImageInfo.Buffer i2 = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(nearestSampler).imageView(depthView).imageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkWriteDescriptorSet.Buffer w = VkWriteDescriptorSet.calloc(3, stack);
            w.get(0).sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET).dstSet(set).dstBinding(0)
                    .descriptorCount(1).descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(i0);
            w.get(1).sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET).dstSet(set).dstBinding(1)
                    .descriptorCount(1).descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(i1);
            w.get(2).sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET).dstSet(set).dstBinding(2)
                    .descriptorCount(1).descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(i2);
            VK10.vkUpdateDescriptorSets(ctx.device, w, null);
            return set;
        }
    }

    private long allocateOrUpdateDualSamplerSet(long existingSet, long view0, long view1) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long set = existingSet;
            if (set == VK10.VK_NULL_HANDLE) {
                set = allocateSamplerSet(stack, postDescLayout, 2);
            }
            VkDescriptorImageInfo.Buffer i0 = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(linearSampler).imageView(view0).imageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkDescriptorImageInfo.Buffer i1 = VkDescriptorImageInfo.calloc(1, stack)
                    .sampler(linearSampler).imageView(view1).imageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            VkWriteDescriptorSet.Buffer w = VkWriteDescriptorSet.calloc(2, stack);
            w.get(0).sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET).dstSet(set).dstBinding(0)
                    .descriptorCount(1).descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(i0);
            w.get(1).sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET).dstSet(set).dstBinding(1)
                    .descriptorCount(1).descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).pImageInfo(i1);
            VK10.vkUpdateDescriptorSets(ctx.device, w, null);
            return set;
        }
    }

    private long createFullscreenPipeline(long rp, long layout, long vertMod, long fragMod,
                                          boolean hasDepthAttachment, boolean alphaBlend) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
            stages.get(0).sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                    .stage(VK10.VK_SHADER_STAGE_VERTEX_BIT).module(vertMod).pName(stack.UTF8("main"));
            stages.get(1).sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                    .stage(VK10.VK_SHADER_STAGE_FRAGMENT_BIT).module(fragMod).pName(stack.UTF8("main"));

            VkPipelineVertexInputStateCreateInfo vi = VkPipelineVertexInputStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO);
            VkPipelineInputAssemblyStateCreateInfo ia = VkPipelineInputAssemblyStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO)
                    .topology(VK10.VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST);
            VkPipelineViewportStateCreateInfo vp = VkPipelineViewportStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO)
                    .viewportCount(1).scissorCount(1);
            VkPipelineRasterizationStateCreateInfo rs = VkPipelineRasterizationStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO)
                    .polygonMode(VK10.VK_POLYGON_MODE_FILL).cullMode(VK10.VK_CULL_MODE_NONE).lineWidth(1f);
            VkPipelineMultisampleStateCreateInfo ms = VkPipelineMultisampleStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO)
                    .rasterizationSamples(VK10.VK_SAMPLE_COUNT_1_BIT);
            VkPipelineDepthStencilStateCreateInfo ds = hasDepthAttachment
                    ? VkPipelineDepthStencilStateCreateInfo.calloc(stack)
                            .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO)
                            .depthTestEnable(false).depthWriteEnable(false)
                    : null;
            VkPipelineColorBlendAttachmentState.Buffer cba = VkPipelineColorBlendAttachmentState.calloc(1, stack)
                    .blendEnable(alphaBlend)
                    .srcColorBlendFactor(VK10.VK_BLEND_FACTOR_SRC_ALPHA)
                    .dstColorBlendFactor(VK10.VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA)
                    .colorBlendOp(VK10.VK_BLEND_OP_ADD)
                    .srcAlphaBlendFactor(VK10.VK_BLEND_FACTOR_ONE)
                    .dstAlphaBlendFactor(VK10.VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA)
                    .alphaBlendOp(VK10.VK_BLEND_OP_ADD)
                    .colorWriteMask(0xF);
            VkPipelineColorBlendStateCreateInfo cb = VkPipelineColorBlendStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO).pAttachments(cba);
            VkPipelineDynamicStateCreateInfo dyn = VkPipelineDynamicStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO)
                    .pDynamicStates(stack.ints(VK10.VK_DYNAMIC_STATE_VIEWPORT, VK10.VK_DYNAMIC_STATE_SCISSOR));

            VkGraphicsPipelineCreateInfo.Buffer pci = VkGraphicsPipelineCreateInfo.calloc(1, stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO)
                    .pStages(stages).pVertexInputState(vi).pInputAssemblyState(ia).pViewportState(vp)
                    .pRasterizationState(rs).pMultisampleState(ms).pColorBlendState(cb).pDynamicState(dyn)
                    .layout(layout).renderPass(rp).subpass(0);
            if (ds != null) pci.pDepthStencilState(ds);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateGraphicsPipelines(ctx.device, VK10.VK_NULL_HANDLE, pci, null, p), "blurPipeline");
            return p.get(0);
        }
    }

    private long createInstancedUiPipeline(long rp, long layout, long vertMod, long fragMod) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
            stages.get(0).sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                    .stage(VK10.VK_SHADER_STAGE_VERTEX_BIT).module(vertMod).pName(stack.UTF8("main"));
            stages.get(1).sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                    .stage(VK10.VK_SHADER_STAGE_FRAGMENT_BIT).module(fragMod).pName(stack.UTF8("main"));

            VkVertexInputBindingDescription.Buffer bind = VkVertexInputBindingDescription.calloc(1, stack)
                    .binding(0).stride(INSTANCE_STRIDE).inputRate(VK10.VK_VERTEX_INPUT_RATE_INSTANCE);
            VkVertexInputAttributeDescription.Buffer attrs = VkVertexInputAttributeDescription.calloc(4, stack);
            attrs.get(0).binding(0).location(0).format(VK10.VK_FORMAT_R32G32B32A32_SFLOAT).offset(0);
            attrs.get(1).binding(0).location(1).format(VK10.VK_FORMAT_R32G32B32A32_SFLOAT).offset(16);
            attrs.get(2).binding(0).location(2).format(VK10.VK_FORMAT_R32G32B32A32_SFLOAT).offset(32);
            attrs.get(3).binding(0).location(3).format(VK10.VK_FORMAT_R32G32B32A32_UINT).offset(48);

            VkPipelineVertexInputStateCreateInfo vi = VkPipelineVertexInputStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO)
                    .pVertexBindingDescriptions(bind).pVertexAttributeDescriptions(attrs);
            VkPipelineInputAssemblyStateCreateInfo ia = VkPipelineInputAssemblyStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO)
                    .topology(VK10.VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST);
            VkPipelineViewportStateCreateInfo vp = VkPipelineViewportStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO)
                    .viewportCount(1).scissorCount(1);
            VkPipelineRasterizationStateCreateInfo rs = VkPipelineRasterizationStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO)
                    .polygonMode(VK10.VK_POLYGON_MODE_FILL).cullMode(VK10.VK_CULL_MODE_NONE).lineWidth(1f);
            VkPipelineMultisampleStateCreateInfo ms = VkPipelineMultisampleStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO)
                    .rasterizationSamples(VK10.VK_SAMPLE_COUNT_1_BIT);
            VkPipelineDepthStencilStateCreateInfo ds = VkPipelineDepthStencilStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO)
                    .depthTestEnable(false).depthWriteEnable(false);
            VkPipelineColorBlendAttachmentState.Buffer cba = VkPipelineColorBlendAttachmentState.calloc(1, stack)
                    .blendEnable(true)
                    .srcColorBlendFactor(VK10.VK_BLEND_FACTOR_SRC_ALPHA)
                    .dstColorBlendFactor(VK10.VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA)
                    .colorBlendOp(VK10.VK_BLEND_OP_ADD)
                    .srcAlphaBlendFactor(VK10.VK_BLEND_FACTOR_ONE)
                    .dstAlphaBlendFactor(VK10.VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA)
                    .alphaBlendOp(VK10.VK_BLEND_OP_ADD)
                    .colorWriteMask(0xF);
            VkPipelineColorBlendStateCreateInfo cb = VkPipelineColorBlendStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO).pAttachments(cba);
            VkPipelineDynamicStateCreateInfo dyn = VkPipelineDynamicStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO)
                    .pDynamicStates(stack.ints(VK10.VK_DYNAMIC_STATE_VIEWPORT, VK10.VK_DYNAMIC_STATE_SCISSOR));

            VkGraphicsPipelineCreateInfo.Buffer pci = VkGraphicsPipelineCreateInfo.calloc(1, stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO)
                    .pStages(stages).pVertexInputState(vi).pInputAssemblyState(ia).pViewportState(vp)
                    .pRasterizationState(rs).pMultisampleState(ms).pDepthStencilState(ds)
                    .pColorBlendState(cb).pDynamicState(dyn)
                    .layout(layout).renderPass(rp).subpass(0);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateGraphicsPipelines(ctx.device, VK10.VK_NULL_HANDLE, pci, null, p), "uiPipeline");
            return p.get(0);
        }
    }

    private void destroyBlurTargets() {
        if (sceneColorOnlyFb != VK10.VK_NULL_HANDLE) { VK10.vkDestroyFramebuffer(ctx.device, sceneColorOnlyFb, null); sceneColorOnlyFb = 0; }
        if (blurHalfFb != VK10.VK_NULL_HANDLE) { VK10.vkDestroyFramebuffer(ctx.device, blurHalfFb, null); blurHalfFb = 0; }
        if (blurHalfView != VK10.VK_NULL_HANDLE) { VK10.vkDestroyImageView(ctx.device, blurHalfView, null); blurHalfView = 0; }
        if (blurHalfImg != VK10.VK_NULL_HANDLE) { VK10.vkDestroyImage(ctx.device, blurHalfImg, null); VK10.vkFreeMemory(ctx.device, blurHalfMem, null); blurHalfImg = blurHalfMem = 0; }
        if (blurQtrFb != VK10.VK_NULL_HANDLE) { VK10.vkDestroyFramebuffer(ctx.device, blurQtrFb, null); blurQtrFb = 0; }
        if (blurQtrView != VK10.VK_NULL_HANDLE) { VK10.vkDestroyImageView(ctx.device, blurQtrView, null); blurQtrView = 0; }
        if (blurQtrImg != VK10.VK_NULL_HANDLE) { VK10.vkDestroyImage(ctx.device, blurQtrImg, null); VK10.vkFreeMemory(ctx.device, blurQtrMem, null); blurQtrImg = blurQtrMem = 0; }
    }

    public void destroy() {
        destroyBlurTargets();
        destroyPostCopyTarget();
        destroyMotionAccumTarget();
        if (customShaderCompositePipeline != VK10.VK_NULL_HANDLE) {
            VK10.vkDestroyPipeline(ctx.device, customShaderCompositePipeline, null);
            customShaderCompositePipeline = VK10.VK_NULL_HANDLE;
        }
        for (AtlasGpuPage p : atlasPages.values()) {
            VK10.vkDestroyImageView(ctx.device, p.view, null);
            VK10.vkDestroyImage(ctx.device, p.image, null);
            VK10.vkFreeMemory(ctx.device, p.memory, null);
        }
        atlasPages.clear();
        for (RetiredAtlasPage p : retiredAtlasPages) {
            if (p.view != VK10.VK_NULL_HANDLE) VK10.vkDestroyImageView(ctx.device, p.view, null);
            if (p.image != VK10.VK_NULL_HANDLE) VK10.vkDestroyImage(ctx.device, p.image, null);
            if (p.memory != VK10.VK_NULL_HANDLE) VK10.vkFreeMemory(ctx.device, p.memory, null);
        }
        retiredAtlasPages.clear();
        freeSamplerSets.clear();
        billboardAtlasTexIds.clear();
        billboardAtlasRevs.clear();
        externalViewDescs.clear();
        VK10.vkDestroyPipeline(ctx.device, sdfPipeline, null);
        VK10.vkDestroyPipeline(ctx.device, texPipeline, null);
        VK10.vkDestroyPipeline(ctx.device, kawaseDownPipeline, null);
        VK10.vkDestroyPipeline(ctx.device, kawaseUpPipeline, null);
        VK10.vkDestroyPipeline(ctx.device, bloomExtractPipeline, null);
        VK10.vkDestroyPipeline(ctx.device, postCompositePipeline, null);
        VK10.vkDestroyPipeline(ctx.device, motionBlurPipeline, null);
        VK10.vkDestroyPipeline(ctx.device, shaderCompositePipeline, null);
        VK10.vkDestroyPipeline(ctx.device, silhouetteGlowPipeline, null);
        VK10.vkDestroyPipelineLayout(ctx.device, uiPipelineLayout, null);
        VK10.vkDestroyPipelineLayout(ctx.device, postPipelineLayout, null);
        VK10.vkDestroyPipelineLayout(ctx.device, shaderCompPipelineLayout, null);
        VK10.vkDestroyPipelineLayout(ctx.device, glowPipelineLayout, null);
        VK10.vkDestroyDescriptorSetLayout(ctx.device, postDescLayout, null);
        VK10.vkDestroyDescriptorSetLayout(ctx.device, shaderCompDescLayout, null);
        VK10.vkDestroyPipelineLayout(ctx.device, blurPipelineLayout, null);
        VK10.vkDestroyRenderPass(ctx.device, blurRenderPass, null);
        VK10.vkDestroySampler(ctx.device, linearSampler, null);
        VK10.vkDestroySampler(ctx.device, nearestSampler, null);
        for (long pool : descriptorPools) VK10.vkDestroyDescriptorPool(ctx.device, pool, null);
        descriptorPools.clear();
        VK10.vkDestroyDescriptorSetLayout(ctx.device, samplerDescLayout, null);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
