package cn.sux1ng.client.render.vulkan;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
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
import org.lwjgl.vulkan.VkVertexInputAttributeDescription;
import org.lwjgl.vulkan.VkVertexInputBindingDescription;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Compiles and caches Vulkan graphics pipelines for:
 * <ul>
 *   <li>Specialized 28-byte packed terrain chunks (with PBR relief, foliage SSS, Gerstner water, 12-tap Vogel PCF shadows)</li>
 *   <li>Universal 48-byte entity/character (YSM/MMD/vanilla)/item/sky/particle/GUI geometry (with shadow receiving, rim light &amp; dynamic lights)</li>
 *   <li>2048x2048 depth-only solid terrain, alpha-tested dappled foliage cutout, and animated character/entity shadow pipelines</li>
 * </ul>
 */
public final class VkPipelineCache {
    public static final int FMT_WORLD = 0; // 48-byte universal vertex
    public static final int FMT_CHUNK = 1; // 28-byte DefaultVertexFormats.BLOCK

    public static final int WORLD_UBO_SIZE = 320; // 3 mat4 (192) + 8 vec4 (128) = 320 bytes

    private static final String SHADOW_LIGHT_UBO_DECL =
            "  mat4 uShadowVP;\n"
          + "  vec4 uShadowParams;\n"
          + "  vec4 uDynLightPos[4];\n"
          + "  vec4 uDynLightCol[4];\n"
          + "  mat4 uCameraInv;\n"
          + "  vec4 uSunWorld;\n"
          + "  vec4 uShaderExtra;\n"
          + "  vec4 uSkyAmbient;\n";

    // 1. Solid chunk depth-only shadow vertex shader (MDI fast path)
    private static final String MC_SHADOW_VERT =
            "#version 450\n"
          + "layout(location = 0) in vec3 inPos;\n"
          + "layout(push_constant) uniform ChunkPC { vec4 chunkOffset; } pc;\n"
          + "layout(set = 0, binding = 0) readonly buffer ChunkOffsets {\n"
          + "  vec4 offsets[];\n"
          + "} chunkData;\n"
          + "layout(set = 0, binding = 2) uniform ShadowLightUBO {\n"
          + SHADOW_LIGHT_UBO_DECL
          + "};\n"
          + "void main() {\n"
          + "  vec3 off = (pc.chunkOffset.w > 0.5) ? chunkData.offsets[gl_InstanceIndex].xyz : pc.chunkOffset.xyz;\n"
          + "  vec3 worldRel = inPos + off;\n"
          + "  vec4 clip = uShadowVP * vec4(worldRel, 1.0);\n"
          + "  clip.z = (clip.z + clip.w) * 0.5;\n"
          + "  gl_Position = clip;\n"
          + "}\n";

    // 2. Cutout foliage/leaves chunk shadow shaders (alpha-tested dappled sunlight!)
    private static final String MC_SHADOW_CUTOUT_VERT =
            "#version 450\n"
          + "layout(location = 0) in vec3 inPos;\n"
          + "layout(location = 2) in vec2 inUv0;\n"
          + "layout(push_constant) uniform ChunkPC { vec4 chunkOffset; } pc;\n"
          + "layout(set = 1, binding = 0) readonly buffer ChunkOffsets {\n"
          + "  vec4 offsets[];\n"
          + "} chunkData;\n"
          + "layout(set = 1, binding = 2) uniform ShadowLightUBO {\n"
          + SHADOW_LIGHT_UBO_DECL
          + "};\n"
          + "layout(location = 0) out vec2 vUv0;\n"
          + "void main() {\n"
          + "  vec3 off = (pc.chunkOffset.w > 0.5) ? chunkData.offsets[gl_InstanceIndex].xyz : pc.chunkOffset.xyz;\n"
          + "  vec3 worldRel = inPos + off;\n"
          + "  vec4 clip = uShadowVP * vec4(worldRel, 1.0);\n"
          + "  clip.z = (clip.z + clip.w) * 0.5;\n"
          + "  gl_Position = clip;\n"
          + "  vUv0 = inUv0;\n"
          + "}\n";

    private static final String MC_SHADOW_CUTOUT_FRAG =
            "#version 450\n"
          + "layout(location = 0) in vec2 vUv0;\n"
          + "layout(set = 0, binding = 1) uniform sampler2D uTex0;\n"
          + "void main() {\n"
          + "  if (texture(uTex0, vUv0).a <= 0.35) discard;\n"
          + "}\n";

    // 3. Animated Character (YSM / MMD / Vanilla Player) & Entity shadow shaders (48-byte universal format)
    private static final String MC_ENTITY_SHADOW_VERT =
            "#version 450\n"
          + "layout(location = 0) in vec3 inPos;\n"
          + "layout(location = 1) in vec4 inColor;\n"
          + "layout(location = 2) in vec2 inUv0;\n"
          + "layout(set = 0, binding = 0) uniform FrameUBO {\n"
          + "  mat4 uMV;\n"
          + "  mat4 uProj;\n"
          + "  mat4 uTexMat;\n"
          + "  vec4 uColorMod;\n"
          + "  vec4 uFogColor;\n"
          + "  vec4 uFogParams;\n"
          + "  vec4 uAlphaParams;\n"
          + "  vec4 uLight0Dir;\n"
          + "  vec4 uLight1Dir;\n"
          + "  vec4 uLightParams;\n"
          + "  vec4 uOverlayColor;\n"
          + "};\n"
          + "layout(set = 1, binding = 2) uniform ShadowLightUBO {\n"
          + SHADOW_LIGHT_UBO_DECL
          + "};\n"
          + "layout(location = 0) out vec2 vUv0;\n"
          + "layout(location = 1) out float vAlpha;\n"
          + "void main() {\n"
          + "  vec4 worldRel = uMV * vec4(inPos, 1.0);\n"
          + "  vec4 clip = uShadowVP * worldRel;\n"
          + "  clip.z = (clip.z + clip.w) * 0.5;\n"
          + "  gl_Position = clip;\n"
          + "  vUv0 = (uTexMat * vec4(inUv0, 0.0, 1.0)).xy;\n"
          + "  vAlpha = inColor.a * uColorMod.a;\n"
          + "}\n";

    private static final String MC_ENTITY_SHADOW_FRAG =
            "#version 450\n"
          + "layout(location = 0) in vec2 vUv0;\n"
          + "layout(location = 1) in float vAlpha;\n"
          + "layout(set = 0, binding = 0) uniform FrameUBO {\n"
          + "  mat4 uMV;\n"
          + "  mat4 uProj;\n"
          + "  mat4 uTexMat;\n"
          + "  vec4 uColorMod;\n"
          + "  vec4 uFogColor;\n"
          + "  vec4 uFogParams;\n"
          + "  vec4 uAlphaParams;\n"
          + "  vec4 uLight0Dir;\n"
          + "  vec4 uLight1Dir;\n"
          + "  vec4 uLightParams;\n"
          + "  vec4 uOverlayColor;\n"
          + "};\n"
          + "layout(set = 0, binding = 1) uniform sampler2D uTex0;\n"
          + "void main() {\n"
          + "  float a = vAlpha;\n"
          + "  if (uAlphaParams.z > 0.5) {\n"
          + "    a *= texture(uTex0, vUv0).a;\n"
          + "  }\n"
          + "  if (a <= 0.25) discard;\n"
          + "}\n";

    // 4. Terrain chunk vertex shader (waving leaves/foliage & gentle water waves)
    private static final String MC_CHUNK_VERT =
            "#version 450\n"
          + "layout(location = 0) in vec3 inPos;\n"
          + "layout(location = 1) in vec4 inColor;\n"
          + "layout(location = 2) in vec2 inUv0;\n"
          + "layout(location = 3) in ivec2 inUv1;\n"
          + "layout(push_constant) uniform ChunkPC { vec4 chunkOffset; } pc;\n"
          + "layout(set = 0, binding = 0) uniform FrameUBO {\n"
          + "  mat4 uMV;\n"
          + "  mat4 uProj;\n"
          + "  mat4 uTexMat;\n"
          + "  vec4 uColorMod;\n"
          + "  vec4 uFogColor;\n"
          + "  vec4 uFogParams;\n"
          + "  vec4 uAlphaParams;\n"
          + "  vec4 uLight0Dir;    // sunDir.xyz, sunElevation\n"
          + "  vec4 uLight1Dir;    // timeSec, rainStrength, layerCode, waterReflect\n"
          + "  vec4 uLightParams;  // shaderEnabled, sunIntensity, emissiveGlow, wavingFoliage\n"
          + "  vec4 uOverlayColor; // ambientWarmth, skyBounce, rainWetness, shadowContrast\n"
          + "};\n"
          + "layout(set = 1, binding = 0) readonly buffer ChunkOffsets {\n"
          + "  vec4 offsets[];\n"
          + "} chunkData;\n"
          + "layout(location = 0) out vec4 vColor;\n"
          + "layout(location = 1) out vec2 vUv0;\n"
          + "layout(location = 2) out vec2 vUv1;\n"
          + "layout(location = 3) out float vFogDist;\n"
          + "layout(location = 4) out vec3 vWorldRel;\n"
          + "void main() {\n"
          + "  vec3 off = (pc.chunkOffset.w > 0.5) ? chunkData.offsets[gl_InstanceIndex].xyz : pc.chunkOffset.xyz;\n"
          + "  vec3 worldRel = inPos + off;\n"
          + "  if (uLightParams.x > 0.5) {\n"
          + "    float t = uLight1Dir.x;\n"
          + "    float layer = uLight1Dir.z;\n"
          + "    if (uLightParams.w > 0.01 && layer > 0.5 && layer < 2.5) {\n"
          + "      float sky = clamp((float(inUv1.y) + 8.0) / 256.0, 0.0, 1.0);\n"
          + "      float wind = (0.024 + 0.022 * uLight1Dir.y) * uLightParams.w * smoothstep(0.32, 0.90, sky);\n"
          + "      float ph = inPos.x * 1.15 + inPos.z * 0.95 + inPos.y * 0.45 + t * 2.25;\n"
          + "      worldRel.x += sin(ph) * wind + sin(ph * 2.3 + 1.1) * wind * 0.25;\n"
          + "      worldRel.z += cos(ph * 0.87 + 0.6) * wind;\n"
          + "    } else if (layer > 2.5 && uLight1Dir.w > 0.01) {\n"
          + "      float w1 = sin(inPos.x * 1.5 + inPos.z * 0.7 + t * 2.3) * 0.020;\n"
          + "      float w2 = cos(inPos.x * 0.8 - inPos.z * 1.7 - t * 1.85) * 0.014;\n"
          + "      worldRel.y += (w1 + w2) * uLight1Dir.w;\n"
          + "    }\n"
          + "  }\n"
          + "  vec4 viewPos = uMV * vec4(worldRel, 1.0);\n"
          + "  vec4 clip = uProj * viewPos;\n"
          + "  clip.z = (clip.z + clip.w) * 0.5;\n"
          + "  gl_Position = clip;\n"
          + "  vColor = inColor * uColorMod;\n"
          + "  vUv0 = inUv0;\n"
          + "  vUv1 = (vec2(inUv1) + 8.0) / 256.0;\n"
          + "  vFogDist = length(viewPos.xyz);\n"
          + "  vWorldRel = worldRel;\n"
          + "}\n";

    // 5. Next-Gen Terrain Fragment Shader:
    //    - 2048x2048 12-tap Rotated Vogel Disk PCF Soft Shadows (with Interleaved Gradient Noise!)
    //    - Automatic Procedural PBR Surface Normal Relief & GGX Sun Specular Micro-Sheen
    //    - Foliage Subsurface Scattering (SSS) on leaves & tall grass
    //    - 4-Layer Gerstner Water Waves + Underwater Caustics + Horizon Cloud Fresnel Reflection
    //    - Glossy Rain Puddles & Dynamic Point Lights
    private static final String MC_CHUNK_FRAG =
            "#version 450\n"
          + "layout(location = 0) in vec4 vColor;\n"
          + "layout(location = 1) in vec2 vUv0;\n"
          + "layout(location = 2) in vec2 vUv1;\n"
          + "layout(location = 3) in float vFogDist;\n"
          + "layout(location = 4) in vec3 vWorldRel;\n"
          + "layout(set = 0, binding = 0) uniform FrameUBO {\n"
          + "  mat4 uMV;\n"
          + "  mat4 uProj;\n"
          + "  mat4 uTexMat;\n"
          + "  vec4 uColorMod;\n"
          + "  vec4 uFogColor;\n"
          + "  vec4 uFogParams;\n"
          + "  vec4 uAlphaParams;\n"
          + "  vec4 uLight0Dir;\n"
          + "  vec4 uLight1Dir;\n"
          + "  vec4 uLightParams;\n"
          + "  vec4 uOverlayColor;\n"
          + "};\n"
          + "layout(set = 0, binding = 1) uniform sampler2D uTex0;\n"
          + "layout(set = 0, binding = 2) uniform sampler2D uTex1;\n"
          + "layout(set = 1, binding = 1) uniform sampler2D uShadowMap;\n"
          + "layout(set = 1, binding = 2) uniform ShadowLightUBO {\n"
          + SHADOW_LIGHT_UBO_DECL
          + "};\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "float ign(vec2 p) {\n"
          + "  return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));\n"
          + "}\n"
          + "float hash21(vec2 p) {\n"
          + "  p = fract(p * vec2(123.34, 456.21));\n"
          + "  p += dot(p, p + 45.32);\n"
          + "  return fract(p.x * p.y);\n"
          + "}\n"
          + "float vnoise(vec2 p) {\n"
          + "  vec2 i = floor(p);\n"
          + "  vec2 f = fract(p);\n"
          + "  f = f * f * (3.0 - 2.0 * f);\n"
          + "  float a = hash21(i);\n"
          + "  float b = hash21(i + vec2(1.0, 0.0));\n"
          + "  float c = hash21(i + vec2(0.0, 1.0));\n"
          + "  float d = hash21(i + vec2(1.0, 1.0));\n"
          + "  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);\n"
          + "}\n"
          + "float sampleShadow12(vec3 worldPos, vec3 N, vec3 sunDir, float ndl) {\n"
          + "  vec3 sp = worldPos + N * 0.055 + sunDir * 0.032;\n"
          + "  vec4 sc = uShadowVP * vec4(sp, 1.0);\n"
          + "  vec3 proj = sc.xyz / max(1e-5, sc.w);\n"
          + "  vec2 suv = proj.xy * 0.5 + 0.5;\n"
          + "  float curD = proj.z * 0.5 + 0.5;\n"
          + "  if (suv.x <= 0.003 || suv.x >= 0.997 || suv.y <= 0.003 || suv.y >= 0.997 || curD <= 0.0004 || curD >= 0.9996) {\n"
          + "    return 1.0;\n"
          + "  }\n"
          + "  float baseAngle = ign(gl_FragCoord.xy) * 6.2831853;\n"
          + "  float rad = 1.95 / " + VkEngine.SHADOW_MAP_SIZE + ".0;\n"
          + "  float bias = 0.00095 + 0.00145 * (1.0 - ndl);\n"
          + "  float lit = 0.0;\n"
          + "  for (int i = 0; i < 12; i++) {\n"
          + "    float fi = float(i);\n"
          + "    float r = sqrt((fi + 0.5) / 12.0) * rad;\n"
          + "    float a = fi * 2.39996323 + baseAngle;\n"
          + "    vec2 off = vec2(cos(a), sin(a)) * r;\n"
          + "    float mapD = texture(uShadowMap, suv + off).r;\n"
          + "    lit += (curD - bias <= mapD) ? 1.0 : 0.0;\n"
          + "  }\n"
          + "  lit *= (1.0 / 12.0);\n"
          + "  float horizDist = length(worldPos.xz);\n"
          + "  float edgeFade = 1.0 - smoothstep(uShadowParams.z * 0.78, uShadowParams.z, horizDist);\n"
          + "  return mix(1.0, lit, edgeFade * clamp(uShadowParams.y, 0.0, 1.0));\n"
          + "}\n"
          + "vec2 gerstnerGrad(vec2 p, float t) {\n"
          + "  vec2 g = vec2(0.0);\n"
          + "  float p1 = dot(p, vec2(1.45, 0.85)) + t * 2.15;\n"
          + "  g += vec2(1.45, 0.85) * cos(p1) * 0.095;\n"
          + "  float p2 = dot(p, vec2(-1.10, 1.75)) + t * 2.65;\n"
          + "  g += vec2(-1.10, 1.75) * cos(p2) * 0.068;\n"
          + "  float p3 = dot(p, vec2(2.85, -2.10)) + t * 3.40;\n"
          + "  g += vec2(2.85, -2.10) * cos(p3) * 0.036;\n"
          + "  float p4 = dot(p, vec2(-3.90, -3.20)) + t * 4.25;\n"
          + "  g += vec2(-3.90, -3.20) * cos(p4) * 0.020;\n"
          + "  float wn = vnoise(p * 3.2 + vec2(t * 0.7, -t * 0.5)) - vnoise(p * 3.2 - vec2(t * 0.5, t * 0.8));\n"
          + "  g += vec2(wn, -wn) * 0.14;\n"
          + "  return g;\n"
          + "}\n"
          + "void main() {\n"
          + "  vec4 tex = texture(uTex0, vUv0);\n"
          + "  vec2 lmUv = clamp(vUv1, vec2(0.03125), vec2(0.96875));\n"
          + "  vec4 lm = texture(uTex1, lmUv);\n"
          + "  vec4 col = tex * vColor * lm;\n"
          + "  if (uAlphaParams.x > 0.5 && col.a <= uAlphaParams.y) discard;\n"
          + "  vec3 N = vec3(0.0, 1.0, 0.0);\n"
          + "  vec3 dpx = vec3(1.0, 0.0, 0.0);\n"
          + "  vec3 dpy = vec3(0.0, 0.0, 1.0);\n"
          + "  if (uLightParams.x > 0.5 || uShadowParams.w > 0.5) {\n"
          + "    dpx = dFdx(vWorldRel);\n"
          + "    dpy = dFdy(vWorldRel);\n"
          + "    N = cross(dpy, dpx);\n"
          + "    float nLen = length(N);\n"
          + "    N = nLen > 1e-5 ? (N / nLen) : vec3(0.0, 1.0, 0.0);\n"
          + "    vec3 Vchk = normalize(-vWorldRel);\n"
          + "    if (dot(N, Vchk) < -0.02) N = -N;\n"
          + "  }\n"
          + "  if (uLightParams.x > 0.5) {\n"
          + "    vec3 V = normalize(-vWorldRel);\n"
          + "    vec3 sunDir = normalize(uLight0Dir.xyz);\n"
          + "    float sunElev = uLight0Dir.w;\n"
          + "    float t = uLight1Dir.x;\n"
          + "    float rain = uLight1Dir.y;\n"
          + "    float layer = uLight1Dir.z;\n"
          + "    float waterRefl = uLight1Dir.w;\n"
          + "    float sunInt = uLightParams.y;\n"
          + "    float emissiveAmt = uLightParams.z;\n"
          + "    float warmAmt = uOverlayColor.x;\n"
          + "    float skyBounce = uOverlayColor.y;\n"
          + "    float rainWet = uOverlayColor.z;\n"
          + "    float shadowCon = uOverlayColor.w;\n"
          + "    float pbrOn = uShaderExtra.w;\n"
          + "    float skyVis = smoothstep(0.16, 0.92, vUv1.y);\n"
          + "    float blockEmit = smoothstep(0.54, 0.96, vUv1.x);\n"
          + "    bool isFoliage = (layer > 0.5 && layer < 2.5);\n"
          + "    bool isWater = (layer > 2.5) && (col.a < 0.94) && (tex.b >= tex.r * 0.80);\n"
          + "    // Procedural zero-pack PBR micro-normal relief from texture luminance gradient\n"
          + "    vec3 shadeN = N;\n"
          + "    float texLuma = dot(tex.rgb, vec3(0.299, 0.587, 0.114));\n"
          + "    if (pbrOn > 0.5 && !isWater && vFogDist < 42.0) {\n"
          + "      float dlx = dFdx(texLuma);\n"
          + "      float dly = dFdy(texLuma);\n"
          + "      float distAttn = (1.0 - smoothstep(18.0, 42.0, vFogDist)) * (isFoliage ? 0.18 : 0.42);\n"
          + "      float lxLen = length(dpx), lyLen = length(dpy);\n"
          + "      if (lxLen > 1e-4 && lyLen > 1e-4) {\n"
          + "        vec3 tX = dpx / lxLen;\n"
          + "        vec3 tY = dpy / lyLen;\n"
          + "        vec3 bump = (tX * clamp(dlx * 6.5, -1.0, 1.0) + tY * clamp(dly * 6.5, -1.0, 1.0)) * distAttn;\n"
          + "        shadeN = normalize(N - bump);\n"
          + "      }\n"
          + "    }\n"
          + "    float ndlGeom = max(0.0, dot(N, sunDir));\n"
          + "    float ndl = isFoliage ? max(ndlGeom, 0.42) : max(0.0, dot(shadeN, sunDir));\n"
          + "    float sunMask = skyVis * (1.0 - rain * 0.65) * smoothstep(0.05, 0.34, sunElev);\n"
          + "    float shadowVis = 1.0;\n"
          + "    if (uShadowParams.x > 0.5 && sunMask > 0.01 && (ndlGeom > 0.005 || isFoliage)) {\n"
          + "      shadowVis = sampleShadow12(vWorldRel, N, sunDir, max(ndlGeom, 0.25));\n"
          + "    }\n"
          + "    float sunVis = ndl * sunMask * shadowVis;\n"
          + "    // Rich golden-hour sunrise/sunset vs crisp daylight vs cool sky-blue shadow contrast\n"
          + "    float golden = 1.0 - smoothstep(0.10, 0.56, sunElev);\n"
          + "    vec3 sunTint = mix(vec3(1.12, 1.06, 0.96), vec3(1.36, 0.84, 0.50), golden);\n"
          + "    sunTint = mix(vec3(1.0), sunTint, clamp(0.62 + warmAmt, 0.0, 1.0));\n"
          + "    vec3 shadowTint = mix(vec3(0.56, 0.70, 0.94), vec3(0.70, 0.76, 0.86), rain);\n"
          + "    shadowTint = mix(shadowTint, vec3(0.95, 0.86, 0.74), blockEmit * 0.75);\n"
          + "    float shadowFloor = mix(1.0 - shadowCon * 0.68, 0.94, blockEmit * 0.75);\n"
          + "    float directLight = mix(shadowFloor, 0.88 + 0.30 * sunInt, sunVis);\n"
          + "    float hemi = 0.82 + 0.20 * (shadeN.y * 0.5 + 0.5) * skyBounce;\n"
          + "    vec3 lightColor = mix(shadowTint, sunTint, clamp(sunVis * 1.25, 0.0, 1.0));\n"
          + "    col.rgb *= directLight * hemi * lightColor;\n"
          + "    // Foliage Subsurface Scattering (lush sunlit emerald translucency on leaves & grass)\n"
          + "    if (pbrOn > 0.5 && isFoliage && sunMask > 0.02) {\n"
          + "      float backScatter = pow(clamp(dot(V, -sunDir), 0.0, 1.0), 2.8) * 0.65 + 0.28;\n"
          + "      col.rgb += tex.rgb * vColor.rgb * sunTint * (backScatter * sunMask * shadowVis * 0.34);\n"
          + "    }\n"
          + "    // Subtle GGX/Blinn sun specular sheen on sunlit solid materials (bright/smooth stones, snow, ores)\n"
          + "    if (pbrOn > 0.5 && !isWater && !isFoliage && sunVis > 0.04) {\n"
          + "      float smoothness = smoothstep(0.28, 0.85, texLuma) * (0.35 + 0.55 * rain);\n"
          + "      vec3 H = normalize(sunDir + V);\n"
          + "      float spec = pow(max(0.0, dot(shadeN, H)), mix(24.0, 72.0, smoothness)) * smoothness;\n"
          + "      float fres = pow(1.0 - max(0.0, dot(shadeN, V)), 4.0) * 0.14 * smoothness;\n"
          + "      col.rgb += sunTint * (spec * 0.28 + fres) * sunVis;\n"
          + "    }\n"
          + "    // Warm golden torch / glowstone / lantern emission\n"
          + "    if (blockEmit > 0.01 && emissiveAmt > 0.01) {\n"
          + "      vec3 torchWarm = vec3(1.24, 0.80, 0.38);\n"
          + "      col.rgb += tex.rgb * vColor.rgb * torchWarm * (blockEmit * blockEmit * 0.50 * emissiveAmt);\n"
          + "    }\n"
          + "    // Next-Gen Gerstner Reflective Water with Caustics & Sky/Cloud Fresnel\n"
          + "    if (isWater && waterRefl > 0.01) {\n"
          + "      vec2 wp = vWorldRel.xz;\n"
          + "      vec2 wg = gerstnerGrad(wp, t);\n"
          + "      vec3 wn = normalize(N + vec3(wg.x, 0.0, wg.y));\n"
          + "      float ndv = clamp(dot(wn, V), 0.0, 1.0);\n"
          + "      float fresnel = (0.04 + 0.96 * pow(1.0 - ndv, 4.6)) * waterRefl;\n"
          + "      vec3 R = reflect(-V, wn);\n"
          + "      float skyGrad = clamp(R.y * 0.90 + 0.20, 0.0, 1.0);\n"
          + "      vec3 zenith = mix(uSkyAmbient.rgb * vec3(0.55, 0.78, 1.18), vec3(0.28, 0.34, 0.44), rain);\n"
          + "      vec3 horizon = mix(uFogColor.rgb * 1.18 + vec3(0.10, 0.08, 0.05) * golden, vec3(0.54, 0.62, 0.72), rain);\n"
          + "      float cloudRefl = smoothstep(0.52, 0.80, vnoise(R.xz / max(0.12, abs(R.y) + 0.15) * 1.6 + vec2(t * 0.04, 0.0)));\n"
          + "      vec3 skyRefl = mix(horizon, zenith, skyGrad);\n"
          + "      skyRefl = mix(skyRefl, vec3(1.0, 0.96, 0.92) * (1.0 - rain * 0.4), cloudRefl * 0.34 * skyGrad);\n"
          + "      skyRefl *= (0.42 + 0.82 * skyVis);\n"
          + "      // Crisp GGX solar glitter column on water waves\n"
          + "      vec3 H = normalize(sunDir + V);\n"
          + "      float sunSpecWide = pow(max(0.0, dot(wn, H)), 38.0) * 0.45;\n"
          + "      float sunSpecSharp = pow(max(0.0, dot(wn, H)), 240.0) * 2.60;\n"
          + "      // Subtle turquoise absorption + animated dancing caustic shimmer\n"
          + "      float caust = pow(clamp(vnoise(wp * 2.8 + wg * 2.2 + vec2(t * 0.65, -t * 0.5)) * 1.12, 0.0, 1.0), 3.0);\n"
          + "      vec3 deepWater = col.rgb * vec3(0.46, 0.86, 0.98) + vec3(0.10, 0.28, 0.32) * caust * sunMask * shadowVis;\n"
          + "      col.rgb = mix(deepWater, skyRefl, clamp(fresnel * 0.90, 0.0, 0.92)) + sunTint * (sunSpecWide + sunSpecSharp) * sunMask * shadowVis;\n"
          + "      col.a = clamp(mix(col.a, 0.94, fresnel * 0.62), 0.36, 0.96);\n"
          + "    } else if (rain > 0.02 && rainWet > 0.01 && N.y > 0.65 && skyVis > 0.55) {\n"
          + "      // Glossy rain-wet surface puddles & concentric raindrop ripples\n"
          + "      vec2 rp = vWorldRel.xz;\n"
          + "      float puddle = smoothstep(0.30, 0.70, vnoise(rp * 0.55)) * rain * rainWet;\n"
          + "      float cellDist = length(fract(rp * 1.65) - 0.5);\n"
          + "      float ringRipple = sin(cellDist * 30.0 - t * 10.5) * exp(-cellDist * 5.0) * 0.045 * puddle;\n"
          + "      vec3 wn = normalize(N + vec3(ringRipple, 0.0, -ringRipple));\n"
          + "      float ndv = clamp(dot(wn, V), 0.0, 1.0);\n"
          + "      float wetFres = (0.06 + 0.92 * pow(1.0 - ndv, 3.4)) * puddle * 0.74;\n"
          + "      vec3 wetSky = mix(uFogColor.rgb * 1.08 + vec3(0.10), vec3(0.50, 0.58, 0.70), 0.5);\n"
          + "      col.rgb = mix(col.rgb * (1.0 - puddle * 0.20), wetSky, clamp(wetFres, 0.0, 0.70));\n"
          + "    }\n"
          + "  }\n"
          + "  // Real-time Dynamic Point Lights (held torches, glowstone, lava, burning mobs)\n"
          + "  if (uShadowParams.w > 0.5) {\n"
          + "    vec3 dynAccum = vec3(0.0);\n"
          + "    for (int li = 0; li < 4; li++) {\n"
          + "      if (float(li) < uShadowParams.w) {\n"
          + "        vec4 lp = uDynLightPos[li];\n"
          + "        vec4 lc = uDynLightCol[li];\n"
          + "        vec3 toL = lp.xyz - vWorldRel;\n"
          + "        float dist = length(toL);\n"
          + "        float rad = max(1.0, lp.w);\n"
          + "        if (dist < rad) {\n"
          + "          float atten = 1.0 - dist / rad;\n"
          + "          atten *= atten;\n"
          + "          float ndlPt = 0.55 + 0.45 * max(0.0, dot(N, toL / max(0.001, dist)));\n"
          + "          dynAccum += lc.rgb * (lc.w * atten * ndlPt);\n"
          + "        }\n"
          + "      }\n"
          + "    }\n"
          + "    col.rgb += tex.rgb * vColor.rgb * dynAccum * 0.86;\n"
          + "  }\n"
          + "  // Soft filmic highlight shoulder prevents 8-bit UNORM clipping on bright snow/stone/sand while keeping shadows deep\n"
          + "  if (uLightParams.x > 0.5) {\n"
          + "    vec3 over = max(vec3(0.0), col.rgb - vec3(0.76));\n"
          + "    col.rgb = min(col.rgb, vec3(0.76)) + over / (1.0 + over * 1.35);\n"
          + "  }\n"
          + "  if (uFogParams.w > 0.5) {\n"
          + "    float f = 1.0;\n"
          + "    if (uFogParams.w < 1.5) {\n"
          + "      f = clamp((uFogParams.y - vFogDist) / max(0.0001, uFogParams.y - uFogParams.x), 0.0, 1.0);\n"
          + "    } else if (uFogParams.w < 2.5) {\n"
          + "      f = clamp(exp(-uFogParams.z * vFogDist), 0.0, 1.0);\n"
          + "    } else {\n"
          + "      float d = uFogParams.z * vFogDist;\n"
          + "      f = clamp(exp(-d * d), 0.0, 1.0);\n"
          + "    }\n"
          + "    col.rgb = mix(uFogColor.rgb, col.rgb, f);\n"
          + "  }\n"
          + "  outColor = col;\n"
          + "}\n";

    // 6. Universal 48-byte World / Entity / YSM / MMD Vertex Shader
    //    Reconstructs worldRel & worldNormal when uLight1Dir.w > 0.5 (entity shader pass!)
    private static final String MC_WORLD_VERT =
            "#version 450\n"
          + "layout(location = 0) in vec3 inPos;\n"
          + "layout(location = 1) in vec4 inColor;\n"
          + "layout(location = 2) in vec2 inUv0;\n"
          + "layout(location = 3) in vec2 inUv1;\n"
          + "layout(location = 4) in vec3 inNormal;\n"
          + "layout(location = 5) in float inFlags;\n"
          + "layout(set = 0, binding = 0) uniform FrameUBO {\n"
          + "  mat4 uMV;\n"
          + "  mat4 uProj;\n"
          + "  mat4 uTexMat;\n"
          + "  vec4 uColorMod;\n"
          + "  vec4 uFogColor;\n"
          + "  vec4 uFogParams;\n"
          + "  vec4 uAlphaParams;\n"
          + "  vec4 uLight0Dir;\n"
          + "  vec4 uLight1Dir;\n"
          + "  vec4 uLightParams;\n"
          + "  vec4 uOverlayColor;\n"
          + "};\n"
          + "layout(set = 1, binding = 2) uniform ShadowLightUBO {\n"
          + SHADOW_LIGHT_UBO_DECL
          + "};\n"
          + "layout(location = 0) out vec4 vColor;\n"
          + "layout(location = 1) out vec2 vUv0;\n"
          + "layout(location = 2) out vec2 vUv1;\n"
          + "layout(location = 3) out float vFogDist;\n"
          + "layout(location = 4) out vec3 vSpec;\n"
          + "layout(location = 5) out vec3 vWorldRel;\n"
          + "layout(location = 6) out vec3 vWorldNorm;\n"
          + "void main() {\n"
          + "  vec4 viewPos = uMV * vec4(inPos, 1.0);\n"
          + "  vec4 clip = uProj * viewPos;\n"
          + "  clip.z = (clip.z + clip.w) * 0.5;\n"
          + "  gl_Position = clip;\n"
          + "  vec4 col = inColor * uColorMod;\n"
          + "  vec3 specOut = vec3(0.0);\n"
          + "  vec3 nEye = mat3(uMV) * inNormal;\n"
          + "  float nEyeLen = length(nEye);\n"
          + "  if (nEyeLen > 1e-5) nEye /= nEyeLen;\n"
          + "  else nEye = vec3(0.0, 1.0, 0.0);\n"
          + "  if (inFlags > 0.01) {\n"
          + "    vec3 V = normalize(-viewPos.xyz);\n"
          + "    vec3 L0 = normalize(vec3(0.42, 0.78, 0.46));\n"
          + "    vec3 L1 = normalize(vec3(-0.62, 0.36, 0.70));\n"
          + "    float diff = 0.46 + 0.56 * max(0.0, dot(nEye, L0)) + 0.28 * max(0.0, dot(nEye, L1));\n"
          + "    col.rgb *= clamp(diff, 0.42, 1.15);\n"
          + "    float metal = clamp((inFlags - 0.05) / 0.95, 0.0, 1.0);\n"
          + "    if (metal > 0.01) {\n"
          + "      vec3 H0 = normalize(L0 + V);\n"
          + "      vec3 H1 = normalize(L1 + V);\n"
          + "      float s0 = pow(max(0.0, dot(nEye, H0)), 34.0) * 0.85;\n"
          + "      float s1 = pow(max(0.0, dot(nEye, H1)), 18.0) * 0.36;\n"
          + "      float fres = pow(1.0 - max(0.0, abs(dot(nEye, V))), 3.0) * 0.24;\n"
          + "      specOut = vec3((s0 + s1 + fres) * metal) * uColorMod.rgb;\n"
          + "    }\n"
          + "  } else if (uLightParams.w > 0.5) {\n"
          + "    float shade = uLightParams.x;\n"
          + "    if (uLightParams.y > 0.0) shade += max(0.0, dot(nEye, uLight0Dir.xyz)) * uLightParams.y;\n"
          + "    if (uLightParams.z > 0.0) shade += max(0.0, dot(nEye, uLight1Dir.xyz)) * uLightParams.z;\n"
          + "    col.rgb *= min(1.0, shade);\n"
          + "  }\n"
          + "  vColor = col;\n"
          + "  vUv0 = (uTexMat * vec4(inUv0, 0.0, 1.0)).xy;\n"
          + "  vUv1 = inUv1;\n"
          + "  vFogDist = length(viewPos.xyz);\n"
          + "  vSpec = specOut;\n"
          + "  if (uLight1Dir.w > 0.5) {\n"
          + "    vWorldRel = (uCameraInv * viewPos).xyz;\n"
          + "    vec3 wn = mat3(uCameraInv) * nEye;\n"
          + "    float wLen = length(wn);\n"
          + "    vWorldNorm = wLen > 1e-5 ? (wn / wLen) : vec3(0.0, 1.0, 0.0);\n"
          + "  } else {\n"
          + "    vWorldRel = viewPos.xyz;\n"
          + "    vWorldNorm = vec3(0.0, 1.0, 0.0);\n"
          + "  }\n"
          + "}\n";

    // 7. Universal World / Entity / YSM / MMD Fragment Shader
    //    When entity shader pass is active (uLight1Dir.w > 0.5) and shader pack is active:
    //    samples 2048x2048 shadow map, applies warm time-of-day sunlight, anime rim-light & dynamic point lights!
    private static final String MC_WORLD_FRAG =
            "#version 450\n"
          + "layout(location = 0) in vec4 vColor;\n"
          + "layout(location = 1) in vec2 vUv0;\n"
          + "layout(location = 2) in vec2 vUv1;\n"
          + "layout(location = 3) in float vFogDist;\n"
          + "layout(location = 4) in vec3 vSpec;\n"
          + "layout(location = 5) in vec3 vWorldRel;\n"
          + "layout(location = 6) in vec3 vWorldNorm;\n"
          + "layout(set = 0, binding = 0) uniform FrameUBO {\n"
          + "  mat4 uMV;\n"
          + "  mat4 uProj;\n"
          + "  mat4 uTexMat;\n"
          + "  vec4 uColorMod;\n"
          + "  vec4 uFogColor;\n"
          + "  vec4 uFogParams;\n"
          + "  vec4 uAlphaParams;\n"
          + "  vec4 uLight0Dir;\n"
          + "  vec4 uLight1Dir;\n"
          + "  vec4 uLightParams;\n"
          + "  vec4 uOverlayColor;\n"
          + "};\n"
          + "layout(set = 0, binding = 1) uniform sampler2D uTex0;\n"
          + "layout(set = 0, binding = 2) uniform sampler2D uTex1;\n"
          + "layout(set = 1, binding = 1) uniform sampler2D uShadowMap;\n"
          + "layout(set = 1, binding = 2) uniform ShadowLightUBO {\n"
          + SHADOW_LIGHT_UBO_DECL
          + "};\n"
          + "layout(location = 0) out vec4 outColor;\n"
          + "float ignEnt(vec2 p) {\n"
          + "  return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));\n"
          + "}\n"
          + "float sampleEntityShadow(vec3 worldPos, vec3 N, vec3 sunDir) {\n"
          + "  // Slightly wider normal/sun offset prevents self-shadow acne on delicate anime faces/hair\n"
          + "  vec3 sp = worldPos + N * 0.10 + sunDir * 0.08;\n"
          + "  vec4 sc = uShadowVP * vec4(sp, 1.0);\n"
          + "  vec3 proj = sc.xyz / max(1e-5, sc.w);\n"
          + "  vec2 suv = proj.xy * 0.5 + 0.5;\n"
          + "  float curD = proj.z * 0.5 + 0.5;\n"
          + "  if (suv.x <= 0.003 || suv.x >= 0.997 || suv.y <= 0.003 || suv.y >= 0.997 || curD <= 0.0004 || curD >= 0.9996) {\n"
          + "    return 1.0;\n"
          + "  }\n"
          + "  float baseAngle = ignEnt(gl_FragCoord.xy) * 6.2831853;\n"
          + "  float rad = 2.15 / " + VkEngine.SHADOW_MAP_SIZE + ".0;\n"
          + "  float bias = 0.0022;\n"
          + "  float lit = 0.0;\n"
          + "  for (int i = 0; i < 8; i++) {\n"
          + "    float fi = float(i);\n"
          + "    float r = sqrt((fi + 0.5) / 8.0) * rad;\n"
          + "    float a = fi * 2.39996323 + baseAngle;\n"
          + "    float mapD = texture(uShadowMap, suv + vec2(cos(a), sin(a)) * r).r;\n"
          + "    lit += (curD - bias <= mapD) ? 1.0 : 0.0;\n"
          + "  }\n"
          + "  lit *= 0.125;\n"
          + "  float horizDist = length(worldPos.xz);\n"
          + "  float edgeFade = 1.0 - smoothstep(uShadowParams.z * 0.78, uShadowParams.z, horizDist);\n"
          + "  return mix(1.0, lit, edgeFade * clamp(uShadowParams.y, 0.0, 1.0));\n"
          + "}\n"
          + "void main() {\n"
          + "  vec4 col = vColor;\n"
          + "  vec3 texRgb = vec3(1.0);\n"
          + "  if (uAlphaParams.z > 0.5) {\n"
          + "    vec4 t0 = texture(uTex0, vUv0);\n"
          + "    texRgb = t0.rgb;\n"
          + "    col *= t0;\n"
          + "  }\n"
          + "  vec3 lmRgb = vec3(1.0);\n"
          + "  if (uAlphaParams.w > 0.5) {\n"
          + "    vec4 t1 = texture(uTex1, clamp(vUv1, vec2(0.03125), vec2(0.96875)));\n"
          + "    lmRgb = t1.rgb;\n"
          + "    col *= t1;\n"
          + "  }\n"
          + "  if (vSpec.x > 0.001) {\n"
          + "    col.rgb += vSpec * mix(vec3(1.0), texRgb, 0.55) * lmRgb;\n"
          + "  }\n"
          + "  if (uOverlayColor.a > 1.5) {\n"
          + "    if (uAlphaParams.x > 0.5) {\n"
          + "      int fn = int(uAlphaParams.x + 0.1);\n"
          + "      float ref = uAlphaParams.y;\n"
          + "      if ((fn == 1 && !(col.a > ref)) || (fn == 2 && !(col.a >= ref)) || (fn == 3 && !(col.a < ref))) discard;\n"
          + "    }\n"
          + "    if (col.a <= 0.05) discard;\n"
          + "    outColor = vec4(uOverlayColor.rgb, 1.0);\n"
          + "    return;\n"
          + "  }\n"
          + "  if (uAlphaParams.x > 0.5) {\n"
          + "    int fn = int(uAlphaParams.x + 0.1);\n"
          + "    float ref = uAlphaParams.y;\n"
          + "    if ((fn == 1 && !(col.a > ref)) || (fn == 2 && !(col.a >= ref)) || (fn == 3 && !(col.a < ref))) discard;\n"
          + "  }\n"
          + "  // Entity / Character (YSM / MMD / Vanilla) shader lighting + shadow receiving + dynamic point lights\n"
          + "  if (uLight1Dir.w > 0.5 && uShaderExtra.x > 0.5) {\n"
          + "    vec3 N = normalize(vWorldNorm);\n"
          + "    vec3 V = normalize(-vWorldRel);\n"
          + "    vec3 sunDir = normalize(uSunWorld.xyz);\n"
          + "    float sunElev = uSunWorld.w;\n"
          + "    float rain = uSkyAmbient.w;\n"
          + "    float shadowCon = uShaderExtra.y;\n"
          + "    float sunInt = uShaderExtra.z;\n"
          + "    float skyVis = (uAlphaParams.w > 0.5) ? smoothstep(0.16, 0.92, vUv1.y) : 1.0;\n"
          + "    float blockEmit = (uAlphaParams.w > 0.5) ? smoothstep(0.55, 0.96, vUv1.x) : 0.0;\n"
          + "    float sunMask = skyVis * (1.0 - rain * 0.60) * smoothstep(0.05, 0.34, sunElev);\n"
          + "    float shVis = (uShadowParams.x > 0.5 && sunMask > 0.02) ? sampleEntityShadow(vWorldRel, N, sunDir) : 1.0;\n"
          + "    // Soft half-Lambert wrap so anime faces/outfits stay clean & vibrant while responding smoothly to sunlight\n"
          + "    float ndl = clamp(dot(N, sunDir) * 0.50 + 0.50, 0.0, 1.0);\n"
          + "    float sunVis = ndl * sunMask * shVis;\n"
          + "    float golden = 1.0 - smoothstep(0.10, 0.56, sunElev);\n"
          + "    vec3 sunTint = mix(vec3(1.04, 1.01, 0.97), vec3(1.18, 0.90, 0.68), golden);\n"
          + "    vec3 shTint = mix(vec3(0.68, 0.78, 0.95), vec3(0.76, 0.80, 0.88), rain);\n"
          + "    float direct = mix(1.0 - shadowCon * 0.42 * (1.0 - blockEmit * 0.72), 0.88 + 0.14 * sunInt, sunVis);\n"
          + "    col.rgb *= direct * mix(shTint, sunTint, clamp(sunVis * 1.2, 0.0, 1.0));\n"
          + "    // Subtle sunlit anime rim backlight\n"
          + "    float rim = pow(1.0 - clamp(dot(N, V), 0.0, 1.0), 3.4) * sunMask * shVis;\n"
          + "    col.rgb += sunTint * (rim * 0.12);\n"
          + "    // Soft highlight shoulder preserves delicate anime skin/blush shading without clipping to pure white\n"
          + "    vec3 entOver = max(vec3(0.0), col.rgb - vec3(0.78));\n"
          + "    col.rgb = min(col.rgb, vec3(0.78)) + entOver / (1.0 + entOver * 1.65);\n"
          + "    if (uShadowParams.w > 0.5) {\n"
          + "      vec3 dyn = vec3(0.0);\n"
          + "      for (int li = 0; li < 4; li++) {\n"
          + "        if (float(li) < uShadowParams.w) {\n"
          + "          vec4 lp = uDynLightPos[li];\n"
          + "          vec4 lc = uDynLightCol[li];\n"
          + "          vec3 toL = lp.xyz - vWorldRel;\n"
          + "          float dist = length(toL);\n"
          + "          float rad = max(1.0, lp.w);\n"
          + "          if (dist < rad) {\n"
          + "            float att = 1.0 - dist / rad;\n"
          + "            dyn += lc.rgb * (lc.w * att * att * 0.72);\n"
          + "          }\n"
          + "        }\n"
          + "      }\n"
          + "      col.rgb += texRgb * vColor.rgb * dyn * 0.65;\n"
          + "    }\n"
          + "  }\n"
          + "  if (uOverlayColor.a > 0.001) {\n"
          + "    col.rgb = mix(col.rgb, uOverlayColor.rgb, uOverlayColor.a);\n"
          + "  }\n"
          + "  if (uFogParams.w > 0.5) {\n"
          + "    float f = 1.0;\n"
          + "    if (uFogParams.w < 1.5) {\n"
          + "      f = clamp((uFogParams.y - vFogDist) / max(0.0001, uFogParams.y - uFogParams.x), 0.0, 1.0);\n"
          + "    } else if (uFogParams.w < 2.5) {\n"
          + "      f = clamp(exp(-uFogParams.z * vFogDist), 0.0, 1.0);\n"
          + "    } else {\n"
          + "      float d = uFogParams.z * vFogDist;\n"
          + "      f = clamp(exp(-d * d), 0.0, 1.0);\n"
          + "    }\n"
          + "    col.rgb = mix(uFogColor.rgb, col.rgb, f);\n"
          + "  }\n"
          + "  outColor = col;\n"
          + "}\n";

    private final VkContext ctx;
    public final long worldPipelineLayout;
    public final long chunkPipelineLayout;
    public final long shadowPipelineLayout;
    public final long shadowCutoutPipelineLayout;
    public final long entityShadowPipelineLayout;
    public final long shadowPipeline;
    public final long shadowCutoutPipeline;
    public final long entityShadowTriPipeline;
    private final long chunkSsboDescLayout;
    private final long shadowDescLayout;
    private final long chunkSsboPool;
    private final long[] chunkSsboSets = new long[VkContext.MAX_FRAMES_IN_FLIGHT];
    private final long[] shadowPassSets = new long[VkContext.MAX_FRAMES_IN_FLIGHT];
    private final long worldVertMod;
    private final long worldFragMod;
    private final long chunkVertMod;
    private final long chunkFragMod;
    private final long shadowVertMod;
    private final long shadowCutoutVertMod;
    private final long shadowCutoutFragMod;
    private final long entityShadowVertMod;
    private final long entityShadowFragMod;
    private final Map<Long, Long> pipelines = new HashMap<>();
    private long lastPipeKey = Long.MIN_VALUE;
    private long lastPipeHandle = VK10.VK_NULL_HANDLE;

    public VkPipelineCache(VkContext ctx, long descriptorSetLayout, VkStagingRing ring,
                           long shadowDepthView, long shadowSampler, long shadowRenderPass) {
        this.ctx = ctx;
        this.worldVertMod = VkSpirvCompiler.createShaderModule(ctx.device, "mc_world.vert", MC_WORLD_VERT, Shaderc.shaderc_glsl_vertex_shader);
        this.worldFragMod = VkSpirvCompiler.createShaderModule(ctx.device, "mc_world.frag", MC_WORLD_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        this.chunkVertMod = VkSpirvCompiler.createShaderModule(ctx.device, "mc_chunk.vert", MC_CHUNK_VERT, Shaderc.shaderc_glsl_vertex_shader);
        this.chunkFragMod = VkSpirvCompiler.createShaderModule(ctx.device, "mc_chunk.frag", MC_CHUNK_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        this.shadowVertMod = VkSpirvCompiler.createShaderModule(ctx.device, "mc_shadow.vert", MC_SHADOW_VERT, Shaderc.shaderc_glsl_vertex_shader);
        this.shadowCutoutVertMod = VkSpirvCompiler.createShaderModule(ctx.device, "mc_shadow_cutout.vert", MC_SHADOW_CUTOUT_VERT, Shaderc.shaderc_glsl_vertex_shader);
        this.shadowCutoutFragMod = VkSpirvCompiler.createShaderModule(ctx.device, "mc_shadow_cutout.frag", MC_SHADOW_CUTOUT_FRAG, Shaderc.shaderc_glsl_fragment_shader);
        this.entityShadowVertMod = VkSpirvCompiler.createShaderModule(ctx.device, "mc_entity_shadow.vert", MC_ENTITY_SHADOW_VERT, Shaderc.shaderc_glsl_vertex_shader);
        this.entityShadowFragMod = VkSpirvCompiler.createShaderModule(ctx.device, "mc_entity_shadow.frag", MC_ENTITY_SHADOW_FRAG, Shaderc.shaderc_glsl_fragment_shader);

        this.chunkSsboDescLayout = createChunkSsboDescLayout();
        this.shadowDescLayout = createShadowDescLayout();
        this.chunkSsboPool = createChunkSsboPool(ring, shadowDepthView, shadowSampler);
        this.worldPipelineLayout = createLayout(new long[]{descriptorSetLayout, chunkSsboDescLayout}, 0);
        this.chunkPipelineLayout = createLayout(new long[]{descriptorSetLayout, chunkSsboDescLayout}, 16);
        this.shadowPipelineLayout = createLayout(new long[]{shadowDescLayout}, 16);
        this.shadowCutoutPipelineLayout = createLayout(new long[]{descriptorSetLayout, shadowDescLayout}, 16);
        this.entityShadowPipelineLayout = createLayout(new long[]{descriptorSetLayout, shadowDescLayout}, 0);

        this.shadowPipeline = createShadowPipeline(shadowRenderPass, false);
        this.shadowCutoutPipeline = createShadowPipeline(shadowRenderPass, true);
        this.entityShadowTriPipeline = createEntityShadowPipeline(shadowRenderPass);
    }

    public long chunkSsboSet(int frameIndex) {
        return chunkSsboSets[frameIndex];
    }

    public long shadowPassSet(int frameIndex) {
        return shadowPassSets[frameIndex];
    }

    private long createChunkSsboDescLayout() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer b = VkDescriptorSetLayoutBinding.calloc(3, stack);
            b.get(0)
                    .binding(0)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                    .descriptorCount(1)
                    .stageFlags(VK10.VK_SHADER_STAGE_VERTEX_BIT);
            b.get(1)
                    .binding(1)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .descriptorCount(1)
                    .stageFlags(VK10.VK_SHADER_STAGE_FRAGMENT_BIT);
            b.get(2)
                    .binding(2)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER)
                    .descriptorCount(1)
                    .stageFlags(VK10.VK_SHADER_STAGE_VERTEX_BIT | VK10.VK_SHADER_STAGE_FRAGMENT_BIT);
            VkDescriptorSetLayoutCreateInfo ci = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO)
                    .pBindings(b);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateDescriptorSetLayout(ctx.device, ci, null, p), "chunkSsboLayout");
            return p.get(0);
        }
    }

    private long createShadowDescLayout() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer b = VkDescriptorSetLayoutBinding.calloc(2, stack);
            b.get(0)
                    .binding(0)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                    .descriptorCount(1)
                    .stageFlags(VK10.VK_SHADER_STAGE_VERTEX_BIT);
            b.get(1)
                    .binding(2)
                    .descriptorType(VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER)
                    .descriptorCount(1)
                    .stageFlags(VK10.VK_SHADER_STAGE_VERTEX_BIT);
            VkDescriptorSetLayoutCreateInfo ci = VkDescriptorSetLayoutCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO)
                    .pBindings(b);
            LongBuffer p = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateDescriptorSetLayout(ctx.device, ci, null, p), "shadowDescLayout");
            return p.get(0);
        }
    }

    private long createChunkSsboPool(VkStagingRing ring, long shadowDepthView, long shadowSampler) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            int n = VkContext.MAX_FRAMES_IN_FLIGHT;
            VkDescriptorPoolSize.Buffer sz = VkDescriptorPoolSize.calloc(3, stack);
            sz.get(0).type(VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(n * 2);
            sz.get(1).type(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(n);
            sz.get(2).type(VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(n * 2);
            VkDescriptorPoolCreateInfo pi = VkDescriptorPoolCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO)
                    .maxSets(n * 2)
                    .pPoolSizes(sz);
            LongBuffer pPool = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateDescriptorPool(ctx.device, pi, null, pPool), "chunkSsboPool");
            long pool = pPool.get(0);

            LongBuffer layouts = stack.mallocLong(n * 2);
            for (int i = 0; i < n; i++) layouts.put(i, chunkSsboDescLayout);
            for (int i = 0; i < n; i++) layouts.put(n + i, shadowDescLayout);
            VkDescriptorSetAllocateInfo ai = VkDescriptorSetAllocateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO)
                    .descriptorPool(pool)
                    .pSetLayouts(layouts);
            LongBuffer sets = stack.mallocLong(n * 2);
            VkContext.check(VK10.vkAllocateDescriptorSets(ctx.device, ai, sets), "allocChunkSsboSets");

            for (int i = 0; i < n; i++) {
                chunkSsboSets[i] = sets.get(i);
                shadowPassSets[i] = sets.get(n + i);
                VkDescriptorBufferInfo.Buffer bi0 = VkDescriptorBufferInfo.calloc(1, stack)
                        .buffer(ring.chunkSsboBuffer(i))
                        .offset(0L)
                        .range(VkStagingRing.CHUNK_SSBO_BYTES);
                VkDescriptorImageInfo.Buffer ii1 = VkDescriptorImageInfo.calloc(1, stack)
                        .sampler(shadowSampler)
                        .imageView(shadowDepthView)
                        .imageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
                VkDescriptorBufferInfo.Buffer bi2 = VkDescriptorBufferInfo.calloc(1, stack)
                        .buffer(ring.shadowUboBuffer(i))
                        .offset(0L)
                        .range(VkStagingRing.SHADOW_UBO_BYTES);
                VkWriteDescriptorSet.Buffer w = VkWriteDescriptorSet.calloc(5, stack);
                w.get(0)
                        .sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                        .dstSet(chunkSsboSets[i])
                        .dstBinding(0)
                        .descriptorCount(1)
                        .descriptorType(VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                        .pBufferInfo(bi0);
                w.get(1)
                        .sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                        .dstSet(chunkSsboSets[i])
                        .dstBinding(1)
                        .descriptorCount(1)
                        .descriptorType(VK10.VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                        .pImageInfo(ii1);
                w.get(2)
                        .sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                        .dstSet(chunkSsboSets[i])
                        .dstBinding(2)
                        .descriptorCount(1)
                        .descriptorType(VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER)
                        .pBufferInfo(bi2);
                w.get(3)
                        .sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                        .dstSet(shadowPassSets[i])
                        .dstBinding(0)
                        .descriptorCount(1)
                        .descriptorType(VK10.VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                        .pBufferInfo(bi0);
                w.get(4)
                        .sType(VK10.VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET)
                        .dstSet(shadowPassSets[i])
                        .dstBinding(2)
                        .descriptorCount(1)
                        .descriptorType(VK10.VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER)
                        .pBufferInfo(bi2);
                VK10.vkUpdateDescriptorSets(ctx.device, w, null);
            }
            return pool;
        }
    }

    private long createShadowPipeline(long shadowRenderPass, boolean cutoutAlpha) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(cutoutAlpha ? 2 : 1, stack);
            stages.get(0)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                    .stage(VK10.VK_SHADER_STAGE_VERTEX_BIT)
                    .module(cutoutAlpha ? shadowCutoutVertMod : shadowVertMod)
                    .pName(stack.UTF8("main"));
            if (cutoutAlpha) {
                stages.get(1)
                        .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                        .stage(VK10.VK_SHADER_STAGE_FRAGMENT_BIT)
                        .module(shadowCutoutFragMod)
                        .pName(stack.UTF8("main"));
            }

            VkVertexInputBindingDescription.Buffer binding = VkVertexInputBindingDescription.calloc(1, stack)
                    .binding(0)
                    .stride(28)
                    .inputRate(VK10.VK_VERTEX_INPUT_RATE_VERTEX);
            VkVertexInputAttributeDescription.Buffer attrs = VkVertexInputAttributeDescription.calloc(cutoutAlpha ? 2 : 1, stack);
            attrs.get(0).binding(0).location(0).format(VK10.VK_FORMAT_R32G32B32_SFLOAT).offset(0);
            if (cutoutAlpha) {
                attrs.get(1).binding(0).location(2).format(VK10.VK_FORMAT_R32G32_SFLOAT).offset(16);
            }

            VkPipelineVertexInputStateCreateInfo vi = VkPipelineVertexInputStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO)
                    .pVertexBindingDescriptions(binding)
                    .pVertexAttributeDescriptions(attrs);
            VkPipelineInputAssemblyStateCreateInfo ia = VkPipelineInputAssemblyStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO)
                    .topology(VK10.VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST)
                    .primitiveRestartEnable(false);
            VkPipelineViewportStateCreateInfo vp = VkPipelineViewportStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO)
                    .viewportCount(1)
                    .scissorCount(1);
            VkPipelineRasterizationStateCreateInfo rs = VkPipelineRasterizationStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO)
                    .polygonMode(VK10.VK_POLYGON_MODE_FILL)
                    .cullMode(VK10.VK_CULL_MODE_NONE)
                    .frontFace(VK10.VK_FRONT_FACE_COUNTER_CLOCKWISE)
                    .depthBiasEnable(true)
                    .lineWidth(1.0f);
            VkPipelineMultisampleStateCreateInfo ms = VkPipelineMultisampleStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO)
                    .rasterizationSamples(VK10.VK_SAMPLE_COUNT_1_BIT);
            VkPipelineDepthStencilStateCreateInfo ds = VkPipelineDepthStencilStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO)
                    .depthTestEnable(true)
                    .depthWriteEnable(true)
                    .depthCompareOp(VK10.VK_COMPARE_OP_LESS_OR_EQUAL)
                    .depthBoundsTestEnable(false)
                    .stencilTestEnable(false);
            VkPipelineDynamicStateCreateInfo dyn = VkPipelineDynamicStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO)
                    .pDynamicStates(stack.ints(
                            VK10.VK_DYNAMIC_STATE_VIEWPORT,
                            VK10.VK_DYNAMIC_STATE_SCISSOR,
                            VK10.VK_DYNAMIC_STATE_DEPTH_BIAS));

            VkGraphicsPipelineCreateInfo.Buffer pci = VkGraphicsPipelineCreateInfo.calloc(1, stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO)
                    .pStages(stages)
                    .pVertexInputState(vi)
                    .pInputAssemblyState(ia)
                    .pViewportState(vp)
                    .pRasterizationState(rs)
                    .pMultisampleState(ms)
                    .pDepthStencilState(ds)
                    .pDynamicState(dyn)
                    .layout(cutoutAlpha ? shadowCutoutPipelineLayout : shadowPipelineLayout)
                    .renderPass(shadowRenderPass)
                    .subpass(0);

            LongBuffer pPipe = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateGraphicsPipelines(ctx.device, VK10.VK_NULL_HANDLE, pci, null, pPipe), "createShadowPipeline");
            return pPipe.get(0);
        }
    }

    private long createEntityShadowPipeline(long shadowRenderPass) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
            stages.get(0)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                    .stage(VK10.VK_SHADER_STAGE_VERTEX_BIT)
                    .module(entityShadowVertMod)
                    .pName(stack.UTF8("main"));
            stages.get(1)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                    .stage(VK10.VK_SHADER_STAGE_FRAGMENT_BIT)
                    .module(entityShadowFragMod)
                    .pName(stack.UTF8("main"));

            VkVertexInputBindingDescription.Buffer binding = VkVertexInputBindingDescription.calloc(1, stack)
                    .binding(0)
                    .stride(48)
                    .inputRate(VK10.VK_VERTEX_INPUT_RATE_VERTEX);
            VkVertexInputAttributeDescription.Buffer attrs = VkVertexInputAttributeDescription.calloc(3, stack);
            attrs.get(0).binding(0).location(0).format(VK10.VK_FORMAT_R32G32B32_SFLOAT).offset(0);
            attrs.get(1).binding(0).location(1).format(VK10.VK_FORMAT_R8G8B8A8_UNORM).offset(12);
            attrs.get(2).binding(0).location(2).format(VK10.VK_FORMAT_R32G32_SFLOAT).offset(16);

            VkPipelineVertexInputStateCreateInfo vi = VkPipelineVertexInputStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO)
                    .pVertexBindingDescriptions(binding)
                    .pVertexAttributeDescriptions(attrs);
            VkPipelineInputAssemblyStateCreateInfo ia = VkPipelineInputAssemblyStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO)
                    .topology(VK10.VK_PRIMITIVE_TOPOLOGY_TRIANGLE_LIST)
                    .primitiveRestartEnable(false);
            VkPipelineViewportStateCreateInfo vp = VkPipelineViewportStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO)
                    .viewportCount(1)
                    .scissorCount(1);
            VkPipelineRasterizationStateCreateInfo rs = VkPipelineRasterizationStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO)
                    .polygonMode(VK10.VK_POLYGON_MODE_FILL)
                    .cullMode(VK10.VK_CULL_MODE_NONE)
                    .frontFace(VK10.VK_FRONT_FACE_COUNTER_CLOCKWISE)
                    .depthBiasEnable(true)
                    .lineWidth(1.0f);
            VkPipelineMultisampleStateCreateInfo ms = VkPipelineMultisampleStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO)
                    .rasterizationSamples(VK10.VK_SAMPLE_COUNT_1_BIT);
            VkPipelineDepthStencilStateCreateInfo ds = VkPipelineDepthStencilStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO)
                    .depthTestEnable(true)
                    .depthWriteEnable(true)
                    .depthCompareOp(VK10.VK_COMPARE_OP_LESS_OR_EQUAL)
                    .depthBoundsTestEnable(false)
                    .stencilTestEnable(false);
            VkPipelineDynamicStateCreateInfo dyn = VkPipelineDynamicStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO)
                    .pDynamicStates(stack.ints(
                            VK10.VK_DYNAMIC_STATE_VIEWPORT,
                            VK10.VK_DYNAMIC_STATE_SCISSOR,
                            VK10.VK_DYNAMIC_STATE_DEPTH_BIAS));

            VkGraphicsPipelineCreateInfo.Buffer pci = VkGraphicsPipelineCreateInfo.calloc(1, stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO)
                    .pStages(stages)
                    .pVertexInputState(vi)
                    .pInputAssemblyState(ia)
                    .pViewportState(vp)
                    .pRasterizationState(rs)
                    .pMultisampleState(ms)
                    .pDepthStencilState(ds)
                    .pDynamicState(dyn)
                    .layout(entityShadowPipelineLayout)
                    .renderPass(shadowRenderPass)
                    .subpass(0);

            LongBuffer pPipe = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateGraphicsPipelines(ctx.device, VK10.VK_NULL_HANDLE, pci, null, pPipe), "createEntityShadowPipeline");
            return pPipe.get(0);
        }
    }

    private long createLayout(long[] setLayouts, int pushConstantBytes) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPipelineLayoutCreateInfo ci = VkPipelineLayoutCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO)
                    .pSetLayouts(stack.longs(setLayouts));
            if (pushConstantBytes > 0) {
                VkPushConstantRange.Buffer pc = VkPushConstantRange.calloc(1, stack)
                        .stageFlags(VK10.VK_SHADER_STAGE_VERTEX_BIT)
                        .offset(0)
                        .size(pushConstantBytes);
                ci.pPushConstantRanges(pc);
            }
            LongBuffer pLayout = stack.mallocLong(1);
            VkContext.check(VK10.vkCreatePipelineLayout(ctx.device, ci, null, pLayout), "createPipelineLayout");
            return pLayout.get(0);
        }
    }

    public long getOrCreate(long renderPass, int format, int vkTopology, VkRenderState st) {
        long key = buildKey(format, vkTopology, st);
        if (key == lastPipeKey && lastPipeHandle != VK10.VK_NULL_HANDLE) {
            return lastPipeHandle;
        }
        Long existing = pipelines.get(key);
        if (existing != null) {
            lastPipeKey = key;
            lastPipeHandle = existing;
            return existing;
        }
        long pipe = createPipeline(renderPass, format, vkTopology, st);
        pipelines.put(key, pipe);
        lastPipeKey = key;
        lastPipeHandle = pipe;
        return pipe;
    }

    public int cachedPipelineCount() {
        return pipelines.size();
    }

    public void clearPipelines() {
        for (long p : pipelines.values()) {
            VK10.vkDestroyPipeline(ctx.device, p, null);
        }
        pipelines.clear();
        lastPipeKey = Long.MIN_VALUE;
        lastPipeHandle = VK10.VK_NULL_HANDLE;
    }

    private static long buildKey(int format, int vkTopology, VkRenderState st) {
        int mask = (st.maskR ? 1 : 0) | (st.maskG ? 2 : 0) | (st.maskB ? 4 : 0) | (st.maskA ? 8 : 0);
        int cull = st.cullEnabled ? (st.cullFace == VkRenderState.GL_FRONT ? 2 : (st.cullFace == VkRenderState.GL_FRONT_AND_BACK ? 3 : 1)) : 0;
        int dFunc = mapCompareOp(st.depthFunc);
        int sRgb = st.blendEnabled ? mapBlendFactor(st.blendSrcRgb) : 0;
        int dRgb = st.blendEnabled ? mapBlendFactor(st.blendDstRgb) : 0;
        int sA = st.blendEnabled ? mapBlendFactor(st.blendSrcAlpha) : 0;
        int dA = st.blendEnabled ? mapBlendFactor(st.blendDstAlpha) : 0;

        long k = (format & 0x3L);
        k |= ((long) (vkTopology & 0xFL)) << 2;
        k |= (st.blendEnabled ? 1L : 0L) << 6;
        k |= (st.depthTestEnabled ? 1L : 0L) << 7;
        k |= (st.depthMask ? 1L : 0L) << 8;
        k |= ((long) (dFunc & 0x7)) << 9;
        k |= ((long) (cull & 0x3)) << 12;
        k |= (st.polygonOffsetEnabled ? 1L : 0L) << 14;
        k |= ((long) (mask & 0xF)) << 15;
        k |= ((long) (sRgb & 0xF)) << 20;
        k |= ((long) (dRgb & 0xF)) << 24;
        k |= ((long) (sA & 0xF)) << 28;
        k |= ((long) (dA & 0xF)) << 32;
        return k;
    }

    private long createPipeline(long renderPass, int format, int vkTopology, VkRenderState st) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            boolean isChunk = (format == FMT_CHUNK);
            VkPipelineShaderStageCreateInfo.Buffer stages = VkPipelineShaderStageCreateInfo.calloc(2, stack);
            stages.get(0)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                    .stage(VK10.VK_SHADER_STAGE_VERTEX_BIT)
                    .module(isChunk ? chunkVertMod : worldVertMod)
                    .pName(stack.UTF8("main"));
            stages.get(1)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO)
                    .stage(VK10.VK_SHADER_STAGE_FRAGMENT_BIT)
                    .module(isChunk ? chunkFragMod : worldFragMod)
                    .pName(stack.UTF8("main"));

            VkVertexInputBindingDescription.Buffer binding = VkVertexInputBindingDescription.calloc(1, stack)
                    .binding(0)
                    .stride(isChunk ? 28 : 48)
                    .inputRate(VK10.VK_VERTEX_INPUT_RATE_VERTEX);

            VkVertexInputAttributeDescription.Buffer attrs;
            if (isChunk) {
                attrs = VkVertexInputAttributeDescription.calloc(4, stack);
                attrs.get(0).binding(0).location(0).format(VK10.VK_FORMAT_R32G32B32_SFLOAT).offset(0);
                attrs.get(1).binding(0).location(1).format(VK10.VK_FORMAT_R8G8B8A8_UNORM).offset(12);
                attrs.get(2).binding(0).location(2).format(VK10.VK_FORMAT_R32G32_SFLOAT).offset(16);
                attrs.get(3).binding(0).location(3).format(VK10.VK_FORMAT_R16G16_SINT).offset(24);
            } else {
                attrs = VkVertexInputAttributeDescription.calloc(6, stack);
                attrs.get(0).binding(0).location(0).format(VK10.VK_FORMAT_R32G32B32_SFLOAT).offset(0);
                attrs.get(1).binding(0).location(1).format(VK10.VK_FORMAT_R8G8B8A8_UNORM).offset(12);
                attrs.get(2).binding(0).location(2).format(VK10.VK_FORMAT_R32G32_SFLOAT).offset(16);
                attrs.get(3).binding(0).location(3).format(VK10.VK_FORMAT_R32G32_SFLOAT).offset(24);
                attrs.get(4).binding(0).location(4).format(VK10.VK_FORMAT_R32G32B32_SFLOAT).offset(32);
                attrs.get(5).binding(0).location(5).format(VK10.VK_FORMAT_R32_SFLOAT).offset(44);
            }

            VkPipelineVertexInputStateCreateInfo vi = VkPipelineVertexInputStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO)
                    .pVertexBindingDescriptions(binding)
                    .pVertexAttributeDescriptions(attrs);

            VkPipelineInputAssemblyStateCreateInfo ia = VkPipelineInputAssemblyStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO)
                    .topology(vkTopology)
                    .primitiveRestartEnable(false);

            VkPipelineViewportStateCreateInfo vp = VkPipelineViewportStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO)
                    .viewportCount(1)
                    .scissorCount(1);

            int cullMode = VK10.VK_CULL_MODE_NONE;
            if (st.cullEnabled) {
                if (st.cullFace == VkRenderState.GL_FRONT) cullMode = VK10.VK_CULL_MODE_FRONT_BIT;
                else if (st.cullFace == VkRenderState.GL_FRONT_AND_BACK) cullMode = VK10.VK_CULL_MODE_FRONT_AND_BACK;
                else cullMode = VK10.VK_CULL_MODE_BACK_BIT;
            }

            VkPipelineRasterizationStateCreateInfo rs = VkPipelineRasterizationStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO)
                    .polygonMode(VK10.VK_POLYGON_MODE_FILL)
                    .cullMode(cullMode)
                    .frontFace(VK10.VK_FRONT_FACE_COUNTER_CLOCKWISE)
                    .depthBiasEnable(st.polygonOffsetEnabled)
                    .lineWidth(1.0f);

            VkPipelineMultisampleStateCreateInfo ms = VkPipelineMultisampleStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO)
                    .rasterizationSamples(VK10.VK_SAMPLE_COUNT_1_BIT);

            VkPipelineDepthStencilStateCreateInfo ds = VkPipelineDepthStencilStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_DEPTH_STENCIL_STATE_CREATE_INFO)
                    .depthTestEnable(st.depthTestEnabled)
                    .depthWriteEnable(st.depthMask)
                    .depthCompareOp(mapCompareOp(st.depthFunc))
                    .depthBoundsTestEnable(false)
                    .stencilTestEnable(false);

            int colorMask = (st.maskR ? VK10.VK_COLOR_COMPONENT_R_BIT : 0)
                    | (st.maskG ? VK10.VK_COLOR_COMPONENT_G_BIT : 0)
                    | (st.maskB ? VK10.VK_COLOR_COMPONENT_B_BIT : 0)
                    | (st.maskA ? VK10.VK_COLOR_COMPONENT_A_BIT : 0);

            VkPipelineColorBlendAttachmentState.Buffer cba = VkPipelineColorBlendAttachmentState.calloc(1, stack)
                    .blendEnable(st.blendEnabled)
                    .srcColorBlendFactor(mapBlendFactor(st.blendSrcRgb))
                    .dstColorBlendFactor(mapBlendFactor(st.blendDstRgb))
                    .colorBlendOp(VK10.VK_BLEND_OP_ADD)
                    .srcAlphaBlendFactor(mapBlendFactor(st.blendSrcAlpha))
                    .dstAlphaBlendFactor(mapBlendFactor(st.blendDstAlpha))
                    .alphaBlendOp(VK10.VK_BLEND_OP_ADD)
                    .colorWriteMask(colorMask);

            VkPipelineColorBlendStateCreateInfo cb = VkPipelineColorBlendStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO)
                    .pAttachments(cba);

            VkPipelineDynamicStateCreateInfo dyn = VkPipelineDynamicStateCreateInfo.calloc(stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO)
                    .pDynamicStates(stack.ints(
                            VK10.VK_DYNAMIC_STATE_VIEWPORT,
                            VK10.VK_DYNAMIC_STATE_SCISSOR,
                            VK10.VK_DYNAMIC_STATE_LINE_WIDTH,
                            VK10.VK_DYNAMIC_STATE_DEPTH_BIAS));

            VkGraphicsPipelineCreateInfo.Buffer pci = VkGraphicsPipelineCreateInfo.calloc(1, stack)
                    .sType(VK10.VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO)
                    .pStages(stages)
                    .pVertexInputState(vi)
                    .pInputAssemblyState(ia)
                    .pViewportState(vp)
                    .pRasterizationState(rs)
                    .pMultisampleState(ms)
                    .pDepthStencilState(ds)
                    .pColorBlendState(cb)
                    .pDynamicState(dyn)
                    .layout(isChunk ? chunkPipelineLayout : worldPipelineLayout)
                    .renderPass(renderPass)
                    .subpass(0);

            LongBuffer pPipe = stack.mallocLong(1);
            VkContext.check(VK10.vkCreateGraphicsPipelines(ctx.device, VK10.VK_NULL_HANDLE, pci, null, pPipe), "createGraphicsPipeline");
            return pPipe.get(0);
        }
    }

    private static int mapCompareOp(int glFunc) {
        switch (glFunc) {
            case VkRenderState.GL_NEVER: return VK10.VK_COMPARE_OP_NEVER;
            case VkRenderState.GL_LESS: return VK10.VK_COMPARE_OP_LESS;
            case VkRenderState.GL_EQUAL: return VK10.VK_COMPARE_OP_EQUAL;
            case VkRenderState.GL_LEQUAL: return VK10.VK_COMPARE_OP_LESS_OR_EQUAL;
            case VkRenderState.GL_GREATER: return VK10.VK_COMPARE_OP_GREATER;
            case VkRenderState.GL_NOTEQUAL: return VK10.VK_COMPARE_OP_NOT_EQUAL;
            case VkRenderState.GL_GEQUAL: return VK10.VK_COMPARE_OP_GREATER_OR_EQUAL;
            case VkRenderState.GL_ALWAYS: return VK10.VK_COMPARE_OP_ALWAYS;
            default: return VK10.VK_COMPARE_OP_LESS_OR_EQUAL;
        }
    }

    private static int mapBlendFactor(int glFactor) {
        switch (glFactor) {
            case VkRenderState.GL_ZERO: return VK10.VK_BLEND_FACTOR_ZERO;
            case VkRenderState.GL_ONE: return VK10.VK_BLEND_FACTOR_ONE;
            case VkRenderState.GL_SRC_COLOR: return VK10.VK_BLEND_FACTOR_SRC_COLOR;
            case VkRenderState.GL_ONE_MINUS_SRC_COLOR: return VK10.VK_BLEND_FACTOR_ONE_MINUS_SRC_COLOR;
            case VkRenderState.GL_DST_COLOR: return VK10.VK_BLEND_FACTOR_DST_COLOR;
            case VkRenderState.GL_ONE_MINUS_DST_COLOR: return VK10.VK_BLEND_FACTOR_ONE_MINUS_DST_COLOR;
            case VkRenderState.GL_SRC_ALPHA: return VK10.VK_BLEND_FACTOR_SRC_ALPHA;
            case VkRenderState.GL_ONE_MINUS_SRC_ALPHA: return VK10.VK_BLEND_FACTOR_ONE_MINUS_SRC_ALPHA;
            case VkRenderState.GL_DST_ALPHA: return VK10.VK_BLEND_FACTOR_DST_ALPHA;
            case VkRenderState.GL_ONE_MINUS_DST_ALPHA: return VK10.VK_BLEND_FACTOR_ONE_MINUS_DST_ALPHA;
            default: return VK10.VK_BLEND_FACTOR_ONE;
        }
    }

    public void destroy() {
        clearPipelines();
        if (shadowPipeline != VK10.VK_NULL_HANDLE) VK10.vkDestroyPipeline(ctx.device, shadowPipeline, null);
        if (shadowCutoutPipeline != VK10.VK_NULL_HANDLE) VK10.vkDestroyPipeline(ctx.device, shadowCutoutPipeline, null);
        if (entityShadowTriPipeline != VK10.VK_NULL_HANDLE) VK10.vkDestroyPipeline(ctx.device, entityShadowTriPipeline, null);
        VK10.vkDestroyPipelineLayout(ctx.device, shadowPipelineLayout, null);
        VK10.vkDestroyPipelineLayout(ctx.device, shadowCutoutPipelineLayout, null);
        VK10.vkDestroyPipelineLayout(ctx.device, entityShadowPipelineLayout, null);
        VK10.vkDestroyPipelineLayout(ctx.device, worldPipelineLayout, null);
        VK10.vkDestroyPipelineLayout(ctx.device, chunkPipelineLayout, null);
        VK10.vkDestroyDescriptorPool(ctx.device, chunkSsboPool, null);
        VK10.vkDestroyDescriptorSetLayout(ctx.device, shadowDescLayout, null);
        VK10.vkDestroyDescriptorSetLayout(ctx.device, chunkSsboDescLayout, null);
        VK10.vkDestroyShaderModule(ctx.device, worldVertMod, null);
        VK10.vkDestroyShaderModule(ctx.device, worldFragMod, null);
        VK10.vkDestroyShaderModule(ctx.device, chunkVertMod, null);
        VK10.vkDestroyShaderModule(ctx.device, chunkFragMod, null);
        VK10.vkDestroyShaderModule(ctx.device, shadowVertMod, null);
        VK10.vkDestroyShaderModule(ctx.device, shadowCutoutVertMod, null);
        VK10.vkDestroyShaderModule(ctx.device, shadowCutoutFragMod, null);
        VK10.vkDestroyShaderModule(ctx.device, entityShadowVertMod, null);
        VK10.vkDestroyShaderModule(ctx.device, entityShadowFragMod, null);
    }
}
