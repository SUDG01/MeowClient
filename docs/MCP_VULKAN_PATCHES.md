# MeowClient-Reborn — `src/net/minecraft` 补丁与钩子总览

> 由于 MCP 1.8.9 原版反编译源码 (`src/net/minecraft/**`) 在 `.gitignore` 中被忽略，本文档完整记录了所有相对原版 MCP 1.8.9 的修改位置、目的与精确行号，便于跨机迁移、重新反编译 MCP 或生成补丁时零遗漏还原。

---

## 一、核心 Vulkan 渲染管线接管补丁（8 个文件）

客户端通过纯 **LWJGL 3.3.6 + GLFW (`GLFW_NO_API`) + Vulkan 1.1+** 运行，底层桥接位于受 Git 追踪的 `src/org/lwjgl/**` 与 `src/cn/sux1ng/client/render/vulkan/**`。以下 8 个 MCP 文件用于把原版 OpenGL 顶点/区块/帧缓冲管线直接接入 `VkEngine`：

| MCP 文件 | 关键行号 | 修改内容与目的 |
|---|---|---|
| `src/net/minecraft/client/renderer/WorldVertexBufferUploader.java` | L3, L11 | `draw(WorldRenderer)` 跳过原版 `GL11.glDrawArrays` / ClientState，直接转发至 `VkEngine.get().drawWorldRenderer(wr)` 并 `wr.reset()`。 |
| `src/net/minecraft/client/renderer/vertex/VertexBuffer.java` | L1–L117 | 重写为原生 Vulkan 缓冲：28 字节地形区块 (`DefaultVertexFormats.BLOCK`) 直接上传至 `DEVICE_LOCAL` 显存池 `VkChunkArena`；天空/星辰等辅助网格打包为直接 `ByteBuffer`（48 字节/顶点）供 `VkEngine.drawPacked48Buffer` 零拷贝提交。 |
| `src/net/minecraft/client/renderer/ChunkRenderContainer.java` | L26–L37 | 配合 `VboRenderList` 保留视野偏移 (`viewEntityX/Y/Z`) 与渲染区块列表，供 Vulkan 区块合批器计算每区块 16 字节相对偏移 Push Constant。 |
| `src/net/minecraft/client/renderer/VboRenderList.java` | L1–L50 | 高 FPS 区块 Multi-Draw Indirect 快路径：`renderChunkLayer` 每渲染层仅绑定一次管线/图集/光照图/SSBO/共享 Quad 索引缓冲，将同 Slab 的全部可见区块合并为单次 `vkCmdDrawIndexedIndirect`（`endChunkLayerBatch()` 统一提交，不支持 Indirect 的设备自动回退单区块绘制）。 |
| `src/net/minecraft/client/renderer/OpenGlHelper.java` | L629 (`useVbo`), L916 (`isFramebufferEnabled`) | 强制 `useVbo() = true`（确保所有地形走 `VboRenderList` + `VkChunkArena`）；强制 `isFramebufferEnabled() = false` 与 `shadersSupported = false`（消除每帧多余的 Vanilla FBO 二次拷贝，由 `VkEngine` 的原生 `sceneColor/sceneDepth` 直接承担截图与 Dual Kawase 模糊）。 |
| `src/net/minecraft/client/renderer/chunk/ChunkRenderDispatcher.java` | L40–L48 | 将默认 2 个区块网格线程动态扩展为 `Math.max(2, Math.min(8, cores - 2))`，对应增大 `RegionRenderCacheBuilder` 池（`workers * 2 + 2`）与重建队列容量（256），消除加载区块时的掉帧卡顿。 |
| `src/net/minecraft/client/gui/GuiOverlayDebug.java` | L177 | F3 右侧信息栏保持简洁，显示分辨率与 GPU 信息（隐藏 Vulkan 统计文本）。 |
| `src/net/minecraft/client/audio/SoundManager.java` | L35, L78–L83 | 将声音库从已移除的 LWJGL 2 `LibraryLWJGLOpenAL` 切换为纯 Java 标准音频 `LibraryJavaSound`（`lib/libraryjavasound-20101123.jar`），彻底解除对 LWJGL 2 OpenAL 原生库的依赖。 |

---

## 二、帧率、输入、窗口与启动生命周期补丁（2 个核心文件）

### 1. `src/net/minecraft/client/Minecraft.java`
- **启动/停止生命周期**：
  - `L3–L4`：导入 `MeowClient`、`ClickEvent`。
  - `L584`：`startGame()` 末尾调用 `MeowClient.start()`。
  - `L612`：`createDisplay()` 设置窗口标题 `MeowClient.NAME`。
  - `L1086`：`shutdownMinecraftApplet()` 调用 `MeowClient.stop()` 释放高回报率输入并落盘配置。
- **帧率与渲染循环优化**：
  - `L201`：`enableGLErrorChecking = false`（关闭逐帧 `glGetError` 轮询）。
  - `L1117`：`runGameLoop()` 帧首调用 `HighPollingInput.beginFrame(this)`，在 Tick 和视角计算前提前拉取 GLFW 事件并同步原始鼠标捕获状态。
  - `L1229`：`this.debug` 保持简洁原版 FPS/区块格式（不附加 `vulkan` 后缀）。
  - `L1286–L1294`：`getLimitFramerate()` 解除原版主菜单 30 FPS 硬限，提升为 `Math.max(144, limitFramerate)`，并在设为 `Unlimited` (`260`) 时跳过 `Display.sync()`；移除了帧末多余的 `Thread.yield()`。
  - `L2869`：`addServerTypeToSnooper()` 上报 `"renderer" = "MeowVulkan"`。
- **交互事件钩子与按键修复**：
  - `L1559–L1561`：左键点击触发 `ClickEvent(LEFT)` + `CriticalsMod.deferClick(objectMouseOver)`。
  - `L1612` / `L2201`：右键 / 中键触发 `ClickEvent(RIGHT / MIDDLE)`。
  - `L1970–L1971` / `L2113`：键盘按下/松开发送至 `MeowClient.modManager.onKey / onKeyRelease`。
  - `L3049`：`dispatchKeypresses()` 补齐 `+ 256`（`Keyboard.getEventKey() == 0 ? Keyboard.getEventCharacter() + 256 : Keyboard.getEventKey()`），与 `runTick()` L1941 一致，彻底修复在 GLFW 下按 `Shift+W`（字符 `'W' == 87 == KEY_F11`）误触全屏/窗口缩放的 Bug。

### 2. `src/net/minecraft/client/settings/GameSettings.java`
- `L88`：默认关闭垂直同步 `public boolean enableVsync = false;`（避免在 144/240 Hz 显示器上默认走 `VK_PRESENT_MODE_FIFO_KHR` 锁帧）。
- `L262–L270`：在 `setOptionFloatValue(FRAMERATE_LIMIT, v)` 中，当玩家将帧率滑块拉满至 `Unlimited` (`>= 260`) 且 `enableVsync` 仍开启时，自动关闭 VSync 并即时调用 `Display.setVSyncEnabled(false)` 切换至无锁 `MAILBOX`。

---

## 三、客户端事件总线与模块钩子（18 个文件）

| MCP 文件 | 关键行号 | 接入的事件或模块钩子 |
|---|---|---|
| `src/net/minecraft/client/renderer/EntityRenderer.java` | L426–L447, L469, L506, L671–L740, L883–L884, L953, L1133–L1158, L1181, L1513, L1939 | `ReachMod` 与 `HitBoxMod` 实体射线与碰撞箱扩展钩子；`ViewClipMod` 第三人称无穿墙与自定义相机距离；`FreeLookMod` 360° 自由相机旋转；`HandOverlayMod.shouldHideVanillaHand()` 暮蝶第一人称手部覆盖时隐藏原版右手；`FullBrightMod`；`CameraEvent`；`VkEngine.applyWorldPostProcess(PostProcessMod)` 3D 世界后处理通道；3D 阶段调用启用模块 `mod.render(partialTicks)`。 |
| `src/net/minecraft/client/renderer/ActiveRenderInfo.java` | L64–L65 | `FreeLookMod.getCameraPitch/Yaw` 同步自由视角下的公告牌/粒子相机朝向。 |
| `src/net/minecraft/client/renderer/entity/RenderManager.java` | L258–L261 | `FreeLookMod` 同步实体名牌与 3D 公告牌朝向 (`playerViewX/Y`)。 |
| `src/net/minecraft/client/renderer/RenderGlobal.java` | L1890 | `BlockOverlayMod.renderSelectionBox(selBox)` 以毛玻璃主题半透明发光盒替换原版黑色方块线框。 |
| `src/net/minecraft/network/NetworkManager.java` | L153–L161, L182–L190, L209–L216 | `PacketReceiveEvent`（Netty 线程收包拦截/替换）与 `PacketSendEvent`（双 `sendPacket` 重载发包拦截/替换），均带 `EventManager.hasListeners` 零分配快路径。 |
| `src/net/minecraft/client/gui/GuiIngame.java` | L233, L356 | 调用 `HudLayout::render` 渲染所有启用 HUD 模块（含 `Keystrokes`、`PotionHUD`），随后触发 `EventRender2D(partialTicks)`（`MeowClient.onRender2D` 以 `EventPriority.LOWEST` 保证通知在最上层）。 |
| `src/net/minecraft/client/entity/EntityPlayerSP.java` | L173, L198–L206, L312–L320, L337, L352, L668, L689, L843–L850, L862–L888, L897, L916 | `Mod::update`、`EventUpdate` (PRE/POST)、`MotionEvent` (PRE/POST)、`JumpEvent`、聊天指令 `CommandManager.run`、`ChestStealerMod.tryInterceptSilentChest` 静默免界面取箱拦截、`MovementInputEvent`、`RotationController.shouldPreserveSprint/effectiveSprintForward` 静默 MoveFix 疾跑保护、`SprintMod.permitsOmniSprint` 全向疾跑放行、`ItemSlowdownEvent`、`FlyMod` 飞行控制。 |
| `src/net/minecraft/entity/Entity.java` | L590–L597, L625, L1225–L1234 | `MoveEvent` + `TargetStrafeMod.redirectMovement`；`ScaffoldMod.shouldSafeWalk(this)` 无潜行减速边缘防坠；`StrafeEvent` + `RotationController.resolveMovementYaw`（静默转向移动方向修正 MoveFix）。 |
| `src/net/minecraft/entity/EntityLivingBase.java` | L1567 | `jump()` 疾跑起跳方向接入 `RotationController.resolveJumpYaw`，保证 MoveFix 背向搭桥起跳时冲量沿玩家预期行进方向而非倒推。 |
| `src/net/minecraft/entity/player/EntityPlayer.java` | L1360, L1801 | `KeepSprintMod.handleAttackSlowdown`、`FlyMod.movementSpeed`。 |
| `src/net/minecraft/client/multiplayer/PlayerControllerMP.java` | L342, L496, L504 | `ReachMod.blockDistance` 方块交互距离钩子、`CriticalsMod.beforeAttack`、`AttackEvent`。 |
| `src/net/minecraft/client/network/NetHandlerPlayClient.java` | L509, L857, L960, L1094, L1220, L1325 | `VelocityMod` 实体击退/爆炸击退拦截、`EventPacket`（`AutoGG` 等）、`TimeChangerMod` 时间覆盖、`ChestStealerMod.onWindowItemsLoaded/handleSilentServerClose` 静默箱子物品就绪触发与无闪屏关闭。 |
| `src/net/minecraft/client/network/NetworkPlayerInfo.java` | L115 | `CapeManager.getOptiFineCape` 披风解析。 |
| `src/net/minecraft/client/entity/AbstractClientPlayer.java` & `.../layers/LayerCape.java` | `AbstractClientPlayer` L3; `LayerCape` L21–L26 | `CustomCape` / OptiFine / 本地 PNG/JPG 披风支持（无服务器披风时也可渲染自定义披风）。 |
| `src/net/minecraft/client/renderer/ItemRenderer.java` | L333–L335, L347 | `KarambitMod.renderFirstPerson(...)` CS2 3D 爪子刀与 52 骨骼运动手套手臂第一人称渲染钩子；`AnimationsMod` 1.7 / 平滑格挡挥手动作钩子。 |
| `src/net/minecraft/client/renderer/entity/layers/LayerHeldItem.java` | L66–L69 | `KarambitMod.renderThirdPerson(...)` 第三人称手持 3D CS2 爪子刀（含拔刀/F 键转刀自转）钩子。 |
| `src/net/minecraft/client/model/ModelBiped.java` | L244 | `KarambitMod.applyThirdPersonModel(...)` 第三人称玩家上身/双臂（含护甲层）CS2 持刀待机、挥砍、重刺与检视动作驱动钩子。 |
| `src/net/minecraft/client/renderer/entity/RendererLivingEntity.java` | L171–L175, L561 | `ESPMod.beginChams/endChams` 穿墙透视染色渲染；`NameTagMod` 启用时屏蔽原版头顶名牌避免重叠。 |
| `src/net/minecraft/client/gui/GuiMainMenu.java` | L88, L174–L190, L517–L535 | 委托至 `MeowMainMenuView` 与 `MenuWallpaperManager`，实现原生 Vulkan 双通道毛玻璃主菜单、6 张北部玄驹高清壁纸轮播、原生 GIF 动图支持与实时 GPU/FPS 状态胶囊。 |

---

## 四、OptiFine 1.8.9 HD U M5 纯 Vulkan 核心无损集成

客户端已完整内置标准 MCP 源码级 **OptiFine 1.8.9 HD U M5** 核心能力（`src/net/optifine/**`、`src/net/minecraft/src/Config.java`、`resources/assets/minecraft/optifine/**` 32 国语言与 `resources/assets/minecraft/mcpatcher/ctm/default/**` 804 张默认 CTM 玻璃/书架/砂岩贴图），并与纯 Vulkan 渲染管线深度适配：

- **无损启用的核心特性**：
  - 完整 OptiFine 视频设置界面（Details / Quality / Performance / Animations / Other，支持最大 32–64 区块视距、`optionsof.txt` 持久化、`zh_CN.lang` 中文翻译）。
  - 全套资源包生态：CTM 无缝连接纹理（含默认原版玻璃/染色玻璃/书架/砂岩 804 张贴图）、Custom Sky（自定义天空）、CIT（自定义物品）、CEM（自定义实体模型）、Random Entities、Custom Colors / 光照图、Emissive Textures（自发光纹理）、Better Grass / Better Snow、Clear Water、Natural Textures、Smart Leaves、Smart Animations、Texture Animations、Custom Fonts / GUIs / Loading Screens。
  - Dynamic Lights（动态光源，手持火把/萤石/岩浆桶实时照亮周围方块）、Fast Math（快速三角函数查表）、Zoom 变焦（与 MeowClient 线性动画 `ZoomMod` 自动协调防冲突）、Smooth FPS / 雾效细项控制。
  - **真 Vulkan 硬件各向异性过滤（最高 16x）与 Mipmap**：`VkContext` 提升各向异性上限至 16x，`TextureMap.loadTextureAtlas` 在单图集分配后直接调用 `TextureUtils.applyAnisotropicLevel()` 写入 `VkTextureManager` 硬件采样器（`samplerAnisotropy`），保持单 Draw Call MDI 合批零性能损失（实测 RTX 4060 3D 世界 **867 FPS**）。
- **纯 Vulkan 安全锁定（保护 `VkChunkArena` + MDI 管线）**：
  - `Config.isShaders()`、`isFastRender()`、`isRenderRegions()`、`isAntialiasing()`、`isMultiTexture()` 统一锁定为 `false`，`OpenGlHelper.useVbo()` 锁定为 `true`，`GameSettings` 在加载 `optionsof.txt` 与 UI 点击时同样强制钳位。
  - `DefaultVertexFormats.BLOCK` 始终维持 28 字节布局，与 `VkChunkArena` 显存池二进制兼容。
  - 外部 OpenGL GLSL 光影包入口（`Shaders.startup/loadShaderPack/init`）安全短路，点击“光影 / Shaders...”打开中英双语纯 Vulkan 说明页（`GuiShaders.java`），引导用户使用原生 Vulkan `PostProcessMod`。

---

## 五、重新拉取 MCP / 换机还原检查清单

1. **依赖检查 (`lib/`)**：确认不存在 `lwjgl-2.9.4*.jar`，仅保留 `lwjgl-3.3.6`、`lwjgl-glfw-3.3.6`、`lwjgl-vulkan-3.3.6`、`lwjgl-shaderc-3.3.6` 及其 `-natives-windows.jar`，以及 `libraryjavasound-20101123.jar`。
2. **还原上述三节 MCP 补丁**：优先恢复第一、二节（10 个文件）使客户端能直接以纯 Vulkan 启动，再恢复第三节（16 个文件）接入全部事件与模块钩子。
3. **验证命令**：
   - 全量无头 + Vulkan 离屏渲染回归测试：
     ```powershell
     .\test\Run-R8Checks.ps1 -JdkPath 'C:\Program Files\Java\jdk1.8.0_202' -Render -NativePath 'jars\versions\1.8.8\1.8.8-natives'
     ```
   - 编译并直接启动纯 Vulkan 客户端：
     ```powershell
     .\Run-VulkanClient.ps1
     ```
