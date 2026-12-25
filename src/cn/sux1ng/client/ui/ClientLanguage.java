package cn.sux1ng.client.ui;

import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.value.ModeValue;
import cn.sux1ng.client.value.Value;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Curated display names. Internal names and saved config keys stay in English. */
public final class ClientLanguage {
    private static final Map<String, String> MODULES = pairs(
            "AutoClicker", "自动点击", "KillAura", "自动攻击", "Aimbot", "瞄准辅助", "ClickSound", "点击音效",
            "NoClickDelay", "无点击间隔", "Velocity", "击退调节", "Criticals", "暴击辅助", "Sprint", "自动疾跑", "Speed", "速度增强",
            "TargetStrafe", "环绕目标", "Fly", "飞行", "KeepSprint", "攻击保持疾跑",
            "NoSlow", "使用无减速", "NoJumpDelay", "无跳跃延迟", "CustomCape", "自定义披风",
            "Animations", "手部动作", "Derp", "摇头", "SkinDerp", "皮肤闪烁",
            "Twerk", "自动蹲起", "ESP", "实体高亮", "NameTag", "姓名标签",
            "FullBright", "全亮", "Zoom", "缩放", "Tracers", "追踪线",
            "Breadcrumbs", "移动轨迹", "JumpEffect", "跳跃光环", "HitParticles", "命中特效",
            "DamageParticles", "伤害数字", "AutoTool", "自动工具", "Eagle", "边缘潜行",
            "FastPlace", "快速放置", "FastBreak", "快速挖掘", "FastUse", "快速使用", "TimeChanger", "时间天气", "AutoGG", "自动发送 GG",
            "InventoryManager", "背包管理", "AutoArmor", "自动穿甲", "Scaffold", "自动搭桥",
            "InventoryCleaner", "背包清理", "ChestStealer", "自动取箱",
            "AntiVoid", "虚空保护", "NoFall", "摔落保护", "InventoryMove", "背包移动", "HitSound", "命中音效", "SelfTag", "自身名牌",
            "ArrayList", "功能列表", "InfoHUD", "信息面板", "TargetHUD", "目标面板",
            "ArmorHUD", "装备面板", "Tab", "键盘菜单", "Logo", "标识",
            "ClickGUI", "功能界面", "Blatant", "高风险模式", "Target", "目标筛选", "AntiBot", "机器人过滤", "Disabler", "协议调整", "BetterFont", "自定义字体",
            "Trajectories", "弹道预览", "TNTTimer", "TNT 倒计时", "DamageIndicator", "受击方向",
            "BlockOverlay", "方块高亮", "StorageESP", "容器透视", "ItemESP", "掉落物透视",
            "FreeLook", "自由视角", "ViewClip", "第三人称穿墙", "Keystrokes", "按键显示", "PotionHUD", "药水面板",
            "PostProcess", "后处理着色", "AutoPot", "自动投药", "AutoGapple", "自动金苹果",
            "AutoClutch", "自动落地水", "Blink", "瞬移缓冲", "BedNuker", "自动挖床",
            "Reach", "攻击距离", "HitBox", "碰撞箱扩展", "WTap", "自动连击卡距",
            "KillEffect", "击杀与胜利特效", "SlashEffect", "斩击特效",
            "Cs2Knife", "CS2 刀具", "ValorantKnife", "无畏契约刀具",
            "HandOutline", "手部轮廓发光",
            "Notifications", "提示通知", "TargetESP", "索敌特效", "ChunkAnimation", "地形加载动画",
            "Meteors", "流星轨迹", "Shaders", "Vulkan 光影", "YSM", "YSM 角色模型",
            "Hotbar", "底部物品栏", "ScoreboardHUD", "计分板美化", "BetterChat", "聊天栏美化",
            "Crosshair", "自定义准星", "MotionBlur", "动态模糊", "CustomSky", "极光天穹",
            "FloatingChest", "悬浮容器界面", "LyricCard", "歌词卡片", "Indicators", "威胁方位指示",
            "WhiteDrizzle", "微风白雨", "WarpTransition", "空间跃迁转场", "ModelModifier", "角色模型修改");

    private static final Map<String, String> VALUES = pairs(
            "OnlyWhileAttacking", "仅攻击时", "Target", "目标模式", "Range", "距离",
            "FOV", "视角范围", "MinCPS", "最低点击率", "MaxCPS", "最高点击率",
            "Rotation", "视角调整", "MaxTurnSpeed", "最大转向速度", "Smoothness", "平滑程度",
            "ReactionDelay", "目标反应延迟", "SwitchDelay", "目标保持时间", "AimVariation", "瞄准位置变化",
            "AimPoint", "瞄准位置", "ResponseTime", "平滑响应时间", "HorizontalSpeed", "水平辅助速度",
            "VerticalSpeed", "垂直辅助速度", "Strength", "辅助强度", "DeadZone", "停止修正范围",
            "ClickOnly", "仅按住攻击时", "WeaponOnly", "仅手持武器", "MousePriority", "鼠标操作优先",
            "StopOnTarget", "准星命中后停止修正", "IgnoreTeams", "忽略队友",
            "Players", "玩家", "Animals", "动物", "Mobs", "怪物", "Invisibles", "隐身目标",
            "Friendlies", "友善生物", "TabCheck", "检查玩家列表", "ProfileCheck", "检查档案一致性",
            "DuplicateCheck", "检查重复身份", "GroundCheck", "要求落地记录", "HideBots", "隐藏疑似机器人",
            "SpawnDelay", "生成观察时间", "CheckDelay", "识别观察时间",
            "Boost", "起跳增速倍率", "JumpHeight", "起跳高度", "AutoSprint", "自动疾跑",
            "PauseUsingItem", "使用物品时暂停", "PauseOnCorrection", "回弹后暂停", "RecoveryTime", "恢复等待时间",
            "Swords", "剑格挡", "Consume", "吃喝物品", "Bows", "拉弓", "PulseDelay", "缓冲周期",
            "PacketDelay", "回应延迟", "QueueLimit", "队列上限", "DelayTransactions", "延迟确认回应",
            "DelayKeepAlive", "延迟心跳回应", "Deduplicate", "清理重复状态", "IdlePackets", "减少静止移动包",
            "GrimPlace", "方块交互兼容",
            "AutoBlock", "自动格挡", "Mode", "模式", "Volume", "音量", "Variation", "音调浮动",
            "CPS", "点击率", "BlockHit", "格挡攻击", "Amount", "补偿强度",
            "KeepSprint", "攻击时保持疾跑", "Style", "样式", "Theme", "主题", "ThemeColor", "跟随主题",
            "OrbitRadius", "环绕半径", "JumpOnly", "仅按住跳跃时", "FlightSpeed", "飞行速度 (%)", "KeepMomentum", "保留水平速度",
            "RemoveDelay", "移除延迟", "Speed", "速度", "ColorMode", "配色",
            "Background", "背景", "Sidebar", "侧边条", "StaticColor", "固定颜色",
            "Hat", "帽子", "Jacket", "外套", "Sleeve", "袖子", "Pants", "裤子",
            "Cape", "披风", "ShowHeld", "显示手持物", "SwordProtect", "保护剑",
            "EatProtect", "使用物品时保护", "PreferSilkTouch", "优先精准采集",
            "MinImprovement", "最小效率提升", "Length", "轨迹长度", "FadeTime", "淡出时间",
            "Color", "颜色", "AccentColor", "强调色", "BackgroundColor", "背景色",
            "Scale", "缩放", "Rainbow", "彩虹色", "FPS", "FPS", "BPS", "BPS", "XYZ", "XYZ",
            "Time", "时间", "Weather", "天气", "SneakDelay", "潜行延迟",
            "OnlyOnGround", "仅地面", "Message", "消息", "CustomMsg", "自定义消息",
            "AutoSend", "自动发送", "ShowOptiFine", "其他玩家的 OptiFine 披风", "CapeFile", "披风文件名",
            "CapeColor", "披风颜色", "Delay", "放置间隔", "Size", "大小", "Title", "自定义标题",
            "Duration", "持续时间", "VisibleColor", "可见颜色", "InvisibleColor", "遮挡颜色",
            "Armor", "装备", "Gamma", "亮度", "Effect", "效果", "Count", "数量",
            "Rings", "光环数量", "Height", "高度", "Opacity", "不透明度",
            "Width", "轨迹宽度", "LineWidth", "线条粗细", "Title", "自定义标题",
            "IdleBow", "持弓预览满弦", "Landing", "落点标记", "Radius", "提示半径", "InferMelee", "推断近战来源",
            "HitSoundStyle", "命中音色", "HotbarWeaponSlot", "武器栏位", "HotbarBowSlot", "弓栏位", "HotbarBlockSlot", "方块栏位", "ProtectSpecialItems", "保护特殊物品", "InventoryOnly", "仅打开背包时", "InventoryDelay", "背包操作间隔", "ExpandDistance", "前探距离",
            "AutoSelectBlocks", "自动选择方块", "OnlyMoving", "仅移动时",
            "Filter", "物品筛选", "IncludeNamedChests", "处理自定义箱名", "AutoClose", "自动关闭", "StealDelay", "取物间隔", "Silent", "静默免界面", "TellyTicks", "跳搭滞空刻数",
            "ScanDepth", "地面扫描深度", "EdgeDistance", "边缘距离", "Warn", "显示警告", "ThirdPersonOnly", "仅第三人称",
            "VelocityGroundFilter", "生效条件", "HorizontalVelocity", "水平击退 (%)",
            "VerticalVelocity", "垂直击退 (%)", "AffectExplosions", "调整爆炸击退",
            "ZoomFOV", "缩放视角", "X", "X", "Y", "Y", "Z", "Z",
            "Jump", "允许跳跃", "Sneak", "允许潜行", "Sprint", "疾跑控制", "AllowClickGUI", "允许界面内移动",
            "MinFall", "触发高度", "VoidCheck", "虚空检测",
            "SwitchMode", "切方块模式", "Swing", "挥手方式", "SafeWalk", "防坠边缘", "KeepY", "锁定高度",
            "MoveFix", "移动方向修正", "BlockCounter", "方块计数条",
            "SortMode", "目标排序", "ThroughWalls", "穿墙攻击", "HurtTime", "受击冷却阈值",
            "SprintReset", "连击重置疾跑", "AutoBlockMode", "格挡方式",
            "GlideSpeed", "滑翔下落速度", "AntiKick", "防滞空踢出", "StopOnDisable", "关闭时刹停",
            "ViewBobbing", "飞行视角晃动", "AllowSprint", "允许疾跑", "RenderRing", "显示环绕光环",
            "MotionFactor", "保留倍率", "AirOnly", "仅空中生效", "Vignette", "缩放暗角",
            "Fill", "填充面", "Outline", "线框描边", "Chests", "箱子", "EnderChests", "末影箱",
            "Furnaces", "熔炉与漏斗", "Beds", "床高亮", "BedRange", "床搜索距离", "ShowNames", "显示物品名",
            "InvertPitch", "反转垂直视角", "Distance", "相机距离",
            "MouseButtons", "显示鼠标按键", "ShowCPS", "显示实时 CPS", "Spacebar", "显示空格键",
            "Bloom", "辉光泛光", "BloomStrength", "泛光强度", "BloomThreshold", "泛光阈值",
            "Vibrance", "色彩鲜艳度", "Contrast", "对比度", "Warmth", "色温调节", "UnderwaterTint", "水下柔和折射",
            "TowerMode", "垫高模式", "PlaceEvent", "放置时机", "Downwards", "潜行下搭",
            "KeepRotations", "保持搭桥视角", "AutoRefill", "自动补货",
            "Health", "触发血量", "Healing", "瞬间治疗", "Regen", "生命恢复", "SpeedBuff", "速度药水",
            "SwitchBack", "自动切回原槽位", "WaterBucket", "落地水桶", "AutoPickup", "自动收水", "BlockClutch", "紧急方块自救",
            "Pulse", "周期脉冲释放", "ShowAnchor", "显示锚点方框", "AutoTool", "自动切工具",
            "CombatReach", "攻击距离", "BlockReach", "方块交互距离", "Expand", "扩展量", "Chance", "触发概率 (%)",
            "Palette", "配色风格", "FinisherTrigger", "终结触发时机", "Sound", "击杀音效", "KillBanner", "底部击杀徽章",
            "ShowText", "显示下方文字", "AutoReset", "自动重置连杀",
            "BannerY", "徽章垂直位置 (%)", "Finisher3D", "3D 终结光效", "Trigger", "触发时机",
            "Shockwave", "冲击波与火花", "ScreenFlash", "边缘击杀闪光",
            "ChatDetect", "聊天击杀识别", "StreakWindow", "连杀计时 (秒)",
            "KillAnim", "击杀手部动作", "HideVanillaHand", "隐藏原版右手", "AttackSwing", "攻击挥刀动画",
            "AutoInspect", "待机自动转刀", "NeonOutline", "动态流光描边", "OutlineColor", "描边配色",
            "ShowSuffix", "显示模式后缀", "BoundOnly", "仅显示已绑定",
            "Skin", "涂装皮肤", "Hands", "手臂模式", "Gloves", "手套皮肤", "Items", "生效物品", "InspectKey", "检视按键",
            "ThirdPerson", "第三人称显示", "ThirdPersonAnim", "第三人称动作", "OffsetX", "X 轴偏移", "OffsetY", "Y 轴偏移", "OffsetZ", "Z 轴偏移",
            "OutlineGlow", "轮廓发光", "GlowTheme", "发光跟随主题", "GlowColor", "发光颜色",
            "GlowWidth", "轮廓粗细", "GlowStrength", "发光强度", "GlowRadius", "泛光半径",
            "OutlineWidth", "描边宽度", "AuroraFlow", "极光流彩", "InnerFill", "内部微光填充",
            "IncludeKarambit", "作用于自定义刀具", "SecondColor", "辅助渐变色",
            "Knife", "刀型", "Chroma", "炫彩配色", "ChampAura", "冠军光效", "WeaponVfx", "刀身与检视特效", "FoxfireGlow", "灵火流光",
            "AutoScale", "距离自动缩放", "Frosted", "毛玻璃模糊", "GlassOpacity", "毛玻璃浓度", "ShowHealth", "显示血量",
            "ShowPing", "显示延迟", "ShowDistance", "显示距离", "ShowItems", "显示装备栏",
            "ShowRank", "显示阵营/威胁", "RenderSelf", "第三人称自身",
            "SmoothCamera", "平滑电影视角", "ProgressBar", "倒计时进度条", "ModuleToggles", "模块开关提示",
            "ToggleSound", "开关音效", "SoundStyle", "音效风格", "Pitch", "音调倍率",
            "HoverPreview", "准星预览特效", "Glow", "辉光强度", "Start", "起始高度", "Easing", "缓动曲线", "SkipNearby", "跳过近处区块",
            "Preset", "光影预设", "WaterReflect", "水体菲涅尔反射", "RainReflections", "雨天地面水洼反射",
            "VolumetricMist", "体积大气雾效", "WavingFoliage", "树叶草丛摇曳",
            "Model", "角色模型", "TextureIndex", "材质切换", "FirstPersonArm", "第一人称 YSM 手臂", "YsmShadow", "YSM 阴影模型",
            "MusicIsland", "音乐灵动岛", "IslandLyrics", "灵动岛歌词",
            "SmoothSlide", "平滑滑块", "SlotNumbers", "栏位编号", "ModernExpBar", "现代经验条",
            "HideNumbers", "隐藏右侧数字", "Rounded", "圆角半径",
            "StackDuplicates", "重复刷屏折叠", "NoBackground", "透明无背景",
            "CrosshairStyle", "准星样式", "Thickness", "线条厚度", "Gap", "中心间隙",
            "CenterDot", "中心圆点", "DynamicSpread", "动态扩散", "HitFeedback", "命中变红反馈",
            "RealShadows", "实时太阳阴影", "EntityShadows", "角色与实体影子", "SSAO", "环境光遮蔽 (SSAO)", "PbrDetail", "材质凹凸高光 (PBR)", "DynamicLights", "手持动态光源",
            "SmartTurn", "转头智能模糊",
            "SkyStyle", "天空风格", "Stars", "闪烁星空", "SkyParticles", "飘落粒子",
            "ParticleCount", "粒子密度", "AuroraSpeed", "极光流速",
            "EmoteKey", "动作轮盘按键", "AutoThirdPerson", "动作自动切第三人称",
            "SlowDown", "放慢挥动速度", "SlowStrength", "挥动减速强度", "AlwaysTranslate", "始终应用位移",
            "HitColor", "受击变色 (HitColor)", "HitColorMode", "变色模式", "HitColorRGB", "自定义受击色",
            "HitAlpha", "变色浓度", "HitFade", "受击平滑淡出", "ArmorHitColor", "护甲同步变色 (1.7)",
            "PunchWhileUsing", "1.7 边用边挥", "SmoothSneak", "1.7 平滑潜行视角", "OldBowRod", "1.7 弓与鱼竿握姿",
            "OldThirdPersonBlock", "1.7 第三人称格挡", "NoHeartFlash", "1.7 血条不白闪",
            "HurtCamScale", "受击镜头晃动", "NoEquipReset", "切槽不重置举手",
            "BlockRange", "提前防砍距离",
            "AllEntities", "对所有生物生效", "Packets", "每刻发包数", "Timer", "计时倍率", "StartTick", "启动刻数",
            "Food", "食物", "Potions", "药水与牛奶", "Bow", "拉弓蓄力",
            "BreakPercent", "提前破坏阈值", "NoDelay", "移除挖掘间隔", "Creative", "创造模式去延迟",
            "ShowGiant", "血月巨人幻象", "Debug", "击杀调试触发", "FloatingChest", "3D 悬浮取箱卡片",
            "VictoryEffect", "冠军胜利特效", "VictoryMode", "胜利特效样式", "VictorySound", "冠军胜利配乐", "VictoryDebug", "击杀触发胜利特效",
            "Inventory", "背包界面", "OtherContainers", "工作台/熔炉等容器", "ProjectOnChest", "3D 箱盖悬浮投影",
            "Animation", "弹出过渡动画", "BlurScrim", "柔和背景压暗",
            "Lines", "显示行数", "ShowHeader", "显示歌名标题", "AlwaysShow", "常驻显示",
            "BreakSurrounding", "自动破除掩体 (Hypixel)", "MaintainGroundSpeed", "保持地面挖掘速度",
            "OnlyRotateOnAction", "仅动作时转头", "ShowSwing", "显示挥手动作", "ColorByProgress", "按进度渐变高亮",
            "Fireballs", "烈焰弹预警", "EnderPearls", "末影珍珠预警", "Arrows", "飞箭预警",
            "ArrowStyle", "箭头样式", "MaxDistance", "最大探测距离", "ItemColors", "按物品类型着色",
            "OnlyThreats", "仅预警飞向自身", "Density", "雨丝密度", "Breeze", "微风斜角",
            "MinDistance", "最小触发距离", "DimensionChange", "跨维度与重生触发",
            "SelfBaby", "自身迷你婴儿体型", "SelfRiding", "自身骑乘坐姿", "SelfHideArmor", "隐藏自身护甲",
            "OthersBaby", "他人迷你婴儿体型", "OthersRiding", "他人骑乘坐姿", "OthersHideArmor", "隐藏他人护甲",
            "FireScale", "火焰缩放比例");

    private static final Map<String, String> OPTIONS = pairs(
            "Corners", "边角", "Petals", "花瓣", "Stars", "星芒", "Ring", "圆环", "Assist", "轻辅助", "Track", "平滑跟随", "Closest", "贴近准星", "Body", "躯干", "Head", "头部",
            "Single", "单目标", "Switch", "切换目标", "Lock", "锁定", "Smooth", "平滑",
            "Silent", "静默", "None", "无", "Normal", "标准", "Jitter", "抖动",
            "Double", "双击", "Fixed", "固定", "Legit", "自然", "Vanilla", "原版",
            "NCP", "NCP", "Grim", "Grim", "Basic", "基础", "AutoJump", "自动跳跃", "Omni", "全向",
            "Ground", "地面", "Air", "空中", "Strafe", "转向跟随", "BHop", "连续跳跃", "LowHop", "低跳",
            "Adaptive", "自适应", "SwitchItem", "切换物品",
            "Dropdown", "面板式", "CSGO", "窗口式", "MeowClient", "MeowClient", "DynamicIsland", "灵动岛",
            "Skeet", "简洁", "Light", "浅色", "Rainbow", "彩虹", "Astolfo", "柔彩",
            "Pulse", "呼吸", "Static", "固定", "Spin", "旋转", "Backward", "反向",
            "1.7", "1.7", "Exhibition", "展示", "Old", "经典", "Chill", "舒缓",
            "Horizontal", "横向", "Vertical", "纵向", "Clear", "清爽", "Rain", "下雨",
            "Thunder", "雷暴", "Custom", "自定义", "Meow", "喵系",
            "OptiFine", "OptiFine", "Minecon", "Minecon", "2D", "2D", "Box3D", "3D 方框",
            "Gamma", "伽马亮度", "NightVision", "夜视", "Heart", "爱心", "Flame", "火焰",
            "Crit", "暴击", "Slime", "史莱姆", "Portal", "传送门", "Smoke", "烟雾",
            "Neon", "霓虹", "Simple", "简洁", "Outline", "描边", "Rect", "方框",
            "No nearby ground below", "下方未检测到可站立地面", "Warning", "警告", "Edge", "边缘保护",
            "DynamicIsland", "灵动岛", "SortOnly", "仅整理", "SkyWars", "空岛战争", "All", "全部", "JunkOnly", "仅杂物", "Duplicates", "杂物和较弱装备", "Thorough", "彻底清理",
            "Chime", "铃音", "Tap", "轻响", "Hop", "小跳", "Packet", "发包", "FullSpeed", "全速",
            "FillOnly", "只补空位", "Protection", "综合防护", "Projectile", "弹射物防护",
            "Bridge", "脚下搭桥", "Expand", "前探搭桥", "Tower", "跳跃垫高",
            "Scale", "比例缩放", "HorizontalOnly", "仅水平", "Cancel", "忽略冲量",
            "Always", "不限", "OnGround", "仅地面", "InAir", "仅空中", "JumpTiming", "下落择时",
            "CSGO(Gamesense)", "边框", "Sense", "简约",
            "Spoof", "地面伪装", "NoGround", "空中标记", "Blink", "缓冲延迟", "Motion", "减速缓冲",
            "Snap", "瞬时转向", "Backwards", "背向搭桥", "Hold", "持续手持", "SwitchBack", "放完切回",
            "Allow", "允许疾跑", "Deny", "禁止疾跑", "GroundOnly", "仅地面疾跑",
            "Distance", "距离最近", "Health", "血量最低", "Angle", "角度最近", "HurtTime", "受击优先",
            "Fake", "视觉格挡", "Interact", "交互格挡",
            "Glide", "滑翔", "AirWalk", "空中漫步", "Boost", "冲刺飞行", "Creative", "创造飞行",
            "Glow", "辉光轮廓", "Chams", "透视染色",
            "KeepY", "锁高连跳", "Telly", "跳搭", "SpeedTelly", "极速跳搭", "Novoline", "Novoline 风格", "Watchdog", "严控适配",
            "Off", "关闭", "Pre", "发包前", "Post", "发包后", "Strict", "严格8向", "Pullback", "拉回地面", "Flag", "触发回弹",
            "WTap", "W 键重置", "STap", "S 键后撤",
            "Valorant", "无畏契约", "Mystbloom", "千灵华绽", "DarkRose", "暗夜玫瑰",
            "Classic", "经典猩红", "Prime", "耀金青岚", "Reaver", "掠夺印象",
            "Ayakashi", "胧夜月华", "Kuronami", "塑水宗", "Singularity", "奇点", "Elderflame", "至尊龙炎",
            "Standard", "默认原色", "Red", "绯红", "Karambit", "爪子刀",
            "Pink", "樱粉", "Blue", "冰蓝", "Orange", "落日橘", "Purple", "幽紫",
            "LastKill", "仅最后击杀/结束", "LastOrAce", "最后击杀或五杀", "EveryKill", "每次击杀",
            "AlwaysReplace", "常驻替代右手", "KillOnly", "仅击杀触发",
            "CrimsonX", "猩红双斩", "Cyber", "赛博青紫", "HitAndKill", "命中与击杀", "CritAndKill", "暴击与击杀",
            "AutoCycle", "智能轮换", "Meddle", "暮蝶紫球", "Onimaru", "鬼丸斩击", "Butterfly", "蝴蝶刀转刀", "Ult", "暮蝶大招",
            "NeonCycle", "青紫流光", "Cyan", "赛博冰青",
            "Theme", "跟随主题",
            "Length", "按长度", "Alphabetical", "按字母", "Category", "按分类",
            "Lore", "传说", "Autotronic", "自动化", "BlackLaminate", "黑色层压板",
            "DopplerRuby", "红宝石多普勒", "DopplerSapphire", "蓝宝石多普勒",
            "Emerald", "绿宝石多普勒", "Fade", "渐变之色", "TigerTooth", "虎牙",
            "SwordsOnly", "仅剑类", "AllMelee", "剑与斧",
            "CS2Arms", "CS2 手套手臂", "JettArms", "捷风 1P 手臂", "OmenArms", "幽影 1P 手臂", "MCBoth", "MC 双臂", "MCRight", "MC 单右臂",
            "Champions2024", "24冠军直刀", "Kogitsune", "稚狐夜刃",
            "GoldAura", "冠军金裂", "Crystal", "紫金星河", "Dynamic", "动态演变",
            "Vice", "迈阿密风云", "Pandora", "潘多拉之盒", "HedgeMaze", "树篱迷宫",
            "Slingshot", "弹弓", "Superconductor", "超导体", "Nocts", "夜行衣",
            "F", "F 键", "R", "R 键", "G", "G 键", "V", "V 键", "X", "X 键",
            "NeoRaven", "NeoRaven 极简",
            "Pill", "毛玻璃胶囊", "Card", "经典卡片",
            "Crystals", "3D 飞晶环绕", "Box", "脉动方框", "Bottom", "底部升起", "Middle", "中部环绕",
            "Rise", "地下升起", "Fall", "天降落位", "FlyIn", "视距飞入", "FromBottom", "虚空升起",
            "FromTop", "高空坠落", "Horizon", "地平线推入", "Side", "侧面滑入",
            "CubicOut", "三次缓出", "SineOut", "正弦缓出", "Elastic", "弹性回弹", "Linear", "线性匀速",
            "SkyGlass", "天镜玻璃反射", "AuroraFill", "极光柔光填充",
            "Celestial", "星穹清脆", "Nursultan", "空灵水滴", "Lever", "原版拉杆",
            "Strong", "重击回响", "Sweep", "横扫破风", "Knockback", "击退钝响",
            "BSL", "BSL 大气光影", "Complementary", "Complementary 通透", "MistyCinema", "云雾电影感", "SoftPastel", "柔和樱雾",
            "MeowNeko", "喵娘预设 (MeowNeko)",
            "Cross", "十字准星", "Dot", "极简圆点", "TShape", "T 型准星", "Circle", "圆形准星",
            "Aurora", "北欧极光", "SakuraDusk", "樱落黄昏", "Starlight", "深空星轨",
            "Sakura", "樱花花瓣", "Fireflies", "灵动萤火", "Snow", "冬日细雪",
            "B", "B 键", "H", "H 键", "Z", "Z 键",
            "1.8", "1.8 原版", "Slide", "滑斩 (Slide)", "XIV", "XIV 经典",
            "OldExhibition", "经典展示", "Wingy", "羽翼 (Wingy)", "Classic1.7", "经典 1.7 猩红",
            "Instant", "瞬间完成", "Timer", "计时加速",
            "Champions2023", "2023 冠军奖杯舞台", "Champions2021", "2021 血月日蚀",
            "Caret", "极简折角", "Triangle", "锐利三角", "Chevron", "双层尖标",
            "Violet", "星云紫", "Gold", "冠军金",
            "1", "1 行", "3", "3 行", "5", "5 行");

    private static final Map<String, String> UI = pairs(
            "Appearance", "外观", "Smooth font", "平滑字体", "MODULES", "功能列表", "CONFIGURATION", "功能设置", "No results", "没有匹配的功能",
            "Raw mouse input", "原始鼠标输入", "Unaccelerated relative motion", "使用原始位移，避免系统加速",
            "Standard input fallback", "当前使用标准输入",
            "HUD editor", "HUD 编辑器", "Key bindings", "按键管理", "Reset all", "全部重置",
            "Reset", "重置", "Done", "完成", "Conflict", "按键冲突", "None", "无",
            "Drag to move · Scroll to scale · Right click to toggle", "拖动调整位置 · 滚轮缩放 · 右键切换显示",
            "Search", "搜索", "Select a module", "选择功能", "Settings", "设置",
            "Key", "按键", "Bind", "触发方式", "Press key...", "请按下按键…",
            "Back", "返回", "ClientSetting", "客户端设置", "Chinese", "中文",
            "Show client controls in Chinese", "将客户端功能显示为中文",
            "ON", "开", "OFF", "关", "Enabled", "已开启", "Disabled", "已关闭",
            "Enable Blatant in Misc first", "请先在其他分类开启高风险模式",
            "Ready", "已就绪", "Help", "帮助", "Usage", "用法",
            "Module not found", "未找到功能", "Bound", "已绑定",
            "No settings", "无可调选项", "Module", "功能", "Unknown command", "未知指令",
            "Show help", "显示帮助", "Toggle module", "切换功能",
            "Bind module key", "绑定功能按键",
            "Config Profiles", "配置预设", "Profiles", "配置预设",
            "Active", "当前", "Load", "加载", "Save", "保存", "Create", "新建", "Delete", "删除",
            "Reset defaults", "恢复默认", "Profile name...", "输入预设名称…",
            "No custom profiles yet", "暂无自定义预设", "Default", "默认",
            "Saved", "已保存", "Loaded", "已加载", "Deleted", "已删除",
            "Hold Shift to grid snap", "按住 Shift 网格对齐",
            "Right click to expand", "右键展开配置",
            "Click to select · Right click to toggle", "左键选中 · 右键开关",
            "Favorites", "收藏", "Copied", "已复制", "Auto", "自动检测", "Pick", "切换",
            "ArrayList", "功能列表", "ArrayList Modules", "功能列表显示管理", "Manage Modules", "管理显示模块",
            "Test Kill Effect", "预览击杀反馈", "Test Finisher", "预览 3D 终结特效", "Test Slash", "预览斩击特效",
            "Test Victory", "预览冠军胜利特效", "Test Eclipse", "预览 2021 血月巨人", "Test Warp", "预览空间跃迁转场",
            "Drag to move · Scroll to resize", "拖动调整位置 · 滚轮缩放 · Shift+滚轮调深度 · 右键重置",
            "FakePlayer spawned", "已生成练习假人", "FakePlayer spawned (Invulnerable)", "已生成无敌练习假人",
            "FakePlayer removed", "已移除练习假人", "No active FakePlayer", "当前没有已生成的练习假人",
            "FakePlayer invulnerability: ON", "练习假人无敌模式：开启", "FakePlayer invulnerability: OFF", "练习假人无敌模式：关闭",
            "VictoryEffect stopped", "已停止冠军胜利特效",
            "Open YSM Browser", "打开 3D 模型浏览器", "Open Emote Wheel", "打开动作轮盘",
            "Singleplayer", "单人游戏", "Multiplayer", "多人游戏", "Options", "游戏设置", "Language", "语言", "Quit", "退出游戏",
            "Shown", "显示", "Hidden", "隐藏",
            "Shown in ArrayList", "功能列表：已显示（点击隐藏）", "Hidden in ArrayList", "功能列表：已隐藏（点击显示）",
            "Show all", "全选当前", "Hide all", "隐藏当前", "Hide HUD", "隐藏界面类",
            "Hide visuals", "隐藏视觉类", "Active only", "仅已开启", "All", "全部",
            "NetEase Music", "网易云音乐", "Sign in", "登录账号", "Sign out", "退出登录",
            "Guest mode", "未登录", "Search music", "搜索音乐", "Daily 30", "每日推荐",
            "My Playlists", "我的歌单", "Play all", "播放全部", "Shuffle play", "随机播放",
            "Order", "顺序播放", "Shuffle", "随机播放", "RepeatOne", "单曲循环",
            "QR Login", "扫码登录", "Cookie Login", "Cookie 登录",
            "Refresh QR", "刷新二维码", "Verify & Login", "验证并登录",
            "Search song, artist or album...", "输入歌名、歌手，回车搜索…",
            "Paste MUSIC_U or browser Cookie (Ctrl+V)", "粘贴 MUSIC_U 或完整 Cookie (Ctrl+V)",
            "Generating QR code...", "正在生成二维码…",
            "Scan with NetEase Cloud Music app", "请打开网易云音乐 App 扫码登录",
            "QR expired, click to refresh", "二维码已过期，请点击刷新",
            "Scanned! Confirm login on phone", "已扫码，请在手机端点击确认",
            "Login successful!", "登录成功！", "Logged in as", "已登录账号",
            "Please paste MUSIC_U cookie first", "请先粘贴 MUSIC_U Cookie",
            "Verifying session...", "正在验证账号会话…",
            "Invalid or expired cookie", "Cookie 无效或已过期",
            "Login failed", "登录失败", "Signed out", "已退出当前账号",
            "Failed to load playlists", "加载歌单失败", "Failed to load tracks", "加载曲目失败",
            "No songs found", "未搜索到相关歌曲", "Search failed", "搜索失败",
            "Song unavailable (VIP or copyright restricted)", "歌曲暂不可播放（需 VIP 或版权限制）",
            "Playing preview (VIP required for full song)", "当前播放试听片段（完整版需黑胶 VIP）",
            "Playback failed", "播放失败", "Network error", "网络异常",
            "Sign in to load your playlists & VIP audio", "登录网易云账号即可读取个人歌单并以用户身份畅听",
            "Loading...", "加载中…", "Not playing", "未在播放", "Select a song to play", "选择任意歌曲即可开始播放");

    private static final Map<String, String> DESC_EN = pairs(
            "AutoClicker", "Automatically clicks while attacking with randomized CPS",
            "KillAura", "Automatically attacks targets within range and FOV",
            "Aimbot", "Smoothly assists camera aim toward valid targets",
            "ClickSound", "Plays crisp custom sound feedback on mouse clicks",
            "NoClickDelay", "Removes vanilla 1.8.9 hit miss click delay",
            "Velocity", "Customizes horizontal and vertical knockback response",
            "Criticals", "Triggers critical hits when attacking opponents",
            "Sprint", "Automatically keeps sprinting without holding key",
            "Speed", "Increases movement speed with configurable hop modes",
            "TargetStrafe", "Orbits around active combat targets automatically",
            "Fly", "Allows controlled flight with adjustable speed",
            "KeepSprint", "Prevents sprint slowdown when hitting entities",
            "NoSlow", "Reduces movement penalty while blocking, eating or bowing",
            "NoJumpDelay", "Removes delay between consecutive jumps",
            "CustomCape", "Renders custom Meow or PNG/JPG capes from MeowClient/config",
            "Animations", "1.7 PvP feel & block animations (Slide, 1.7, XIV, Exhibition, Wingy), customizable HitColor (entity + armor + YSM), PunchWhileUsing, SmoothSneak, OldBowRod, OldThirdPersonBlock, NoHeartFlash, HurtCamScale and NoEquipReset",
            "Derp", "Spins player head server-side for fun",
            "SkinDerp", "Toggles outer skin layers periodically",
            "Twerk", "Rapidly crouches in rhythm",
            "ESP", "Highlights entities through terrain with 2D, 3D, Glow or Chams overlays",
            "NameTag", "NeoRaven-style 2D-projected frosted nameplates with HP, ping, distance, equipment strip and optional outline glow",
            "FullBright", "Illuminates dark areas using Gamma or NightVision",
            "Zoom", "Smoothly zooms camera FOV while holding key",
            "Tracers", "Draws directional lines from crosshair to targets",
            "Breadcrumbs", "Renders a fading glowing trail behind your path",
            "JumpEffect", "Spawns expanding shockwave rings whenever you jump",
            "HitParticles", "Emits custom petals or stars on melee hits",
            "DamageParticles", "Displays floating numeric damage indicators on hit",
            "AutoTool", "Switches to the fastest tool when mining blocks",
            "Eagle", "Auto-sneaks near block edges for safer bridging",
            "FastPlace", "Reduces right-click block placement delay",
            "TimeChanger", "Overrides client-side world time and weather",
            "AutoGG", "Automatically sends GG at the end of matches",
            "InventoryManager", "Sorts weapons, tools, blocks and cleans junk",
            "AutoArmor", "Automatically equips the strongest armor available",
            "Scaffold", "Places blocks beneath you while bridging or towering",
            "InventoryCleaner", "Drops useless items and weaker gear automatically",
            "ChestStealer", "Quickly loots chests with configurable delay and filters",
            "AntiVoid", "Detects and protects against falling into the void",
            "NoFall", "Mitigates or prevents fall damage on landing",
            "InventoryMove", "Lets you walk and jump while GUI screens are open",
            "HitSound", "Plays satisfying hit confirmation audio",
            "SelfTag", "Shows your own nameplate in third-person view",
            "ArrayList", "Displays enabled modules with custom per-module visibility and sort modes",
            "InfoHUD", "Shows live FPS, movement speed (BPS) and XYZ coordinates",
            "TargetHUD", "Shows active combat target health, armor and avatar",
            "ArmorHUD", "Displays equipped armor durability beside hotbar",
            "Tab", "Compact keyboard-driven module navigation overlay",
            "Logo", "Displays the client watermark / Dynamic Island pill",
            "ClickGUI", "Configures ClickGUI layout style (Window/Panels) and theme",
            "Blatant", "Unlocks high-risk combat and movement modules",
            "Target", "Global entity filter for Combat and Render modules",
            "AntiBot", "Filters server anticheat bots from target lists",
            "Disabler", "Adjusts protocol timing and transaction handling",
            "BetterFont", "Renders crisp anti-aliased multi-size custom typography",
            "Trajectories", "Previews live bow, pearl and snowball landing arcs",
            "TNTTimer", "Shows live countdown tags above primed TNT",
            "DamageIndicator", "Shows directional arc pointing toward incoming damage",
            "BlockOverlay", "Replaces vanilla block selection outline with translucent glow",
            "StorageESP", "Highlights chests, ender chests, furnaces and beds through walls",
            "ItemESP", "Highlights dropped items with rarity-tinted glow boxes and counts",
            "FreeLook", "Lets you look 360 degrees around without turning your movement",
            "ViewClip", "Prevents third-person camera from clipping into blocks",
            "Keystrokes", "Displays frosted WASD, Spacebar and live mouse CPS keys",
            "PotionHUD", "Shows active potion effects with smooth duration progress bars",
            "PostProcess", "Applies bloom, color grading, vignette and underwater tint",
            "AutoPot", "Automatically throws splash healing, regen and speed potions when low",
            "AutoGapple", "Switches to and eats a Golden Apple automatically below health threshold",
            "AutoClutch", "Performs automatic MLG water bucket landings and emergency block clutches",
            "Blink", "Buffers movement packets with optional pulse release and 3D anchor preview",
            "BedNuker", "Finds nearby beds and mines surrounding cover or beds automatically",
            "Reach", "Extends combat entity raycast reach and block interaction distance",
            "HitBox", "Expands valid combat entity collision borders for easier aiming",
            "WTap", "Performs automatic WTap, STap or packet sprint-resets on melee hits",
            "KillEffect", "Unified VALORANT KillBanners, 3D Finishers (8 skins) and Champions 2023 Trophy Stage / Champions 2021 Blood-Moon Eclipse + Giant Player victory cinematics with authentic Wwise & Champions audio",
            "SlashEffect", "Standalone 3D glowing X-slash blades, razor sparks and shockwaves on melee hits, crits and kills",
            "Cs2Knife", "Unified 3D CS2 Butterfly Knife (7-bone articulated flip tricks) & CS2 Karambit with 52-bone Sport Gloves arms, 9 skins, 6 gloves, AnimGraph2 draw/slash/F-inspect animations, third-person combat stances and real CS2 audio",
            "ValorantKnife", "Unified 3D VALORANT Melee module: Champions 2024 Blade (spinning Lv3 VCT turbine, molten GoldAura/Crystal blade & anthem inspect) & Kogitsune Dual Wakizashi (4 chromas), authentic 96-bone Jett/Omen 1P arms, analytic 3D motion trails, inspect VFX and Wwise SFX",
            "HandOutline", "Native Vulkan silhouette outline glow and SkyGlass sky-reflective mirror shader for first-person hand, held items, CS2 Knife and VALORANT Knife",
            "Notifications", "Toggleable NeoRaven-style bottom-right frosted pill notifications and Celestial/Nursultan/Smooth toggle sound effects",
            "TargetESP", "NeoRaven-style KillAura target lock FX with 18 hit-lunging 3D orbiting Crystals, scanning light-curtain Ring and pulsing Box",
            "ChunkAnimation", "Native Vulkan MDI terrain chunk load animation (Rise, Fall, FlyIn, Horizon, Side) with smooth easing curves",
            "Meteors", "World-space luminous shooting stars with tapered glowing trails streaking across the sky",
            "Shaders", "Native pure-Vulkan PBR lighting, real-time 2048x2048 PCF sun shadow maps, dynamic point lights, Fresnel water, volumetric mist, HDR bloom and ShaderPacks support",
            "YSM", "Native Yes Steve Model (YSM) / Bedrock 1.12.0 player models with Molang animations, built-in emote wheel (B), live 3D studio browser and MeowClient/ysm pack loading",
            "Hotbar", "Floating frosted-glass bottom hotbar dock with smooth gliding selection capsule, slot indices and sleek gradient EXP bar",
            "ScoreboardHUD", "Draggable frosted-glass rounded Scoreboard card preserving color formatting with optional hidden red numbers",
            "BetterChat", "Frosted-glass chat panel with smooth cubic slide-in animation and consecutive duplicate spam folding",
            "Crosshair", "CS2 / VALORANT-grade customizable crosshair with movement/jump dynamic spread and crimson hit-feedback marker",
            "MotionBlur", "Native Vulkan temporal and directional motion blur on the 3D scene while keeping 2D HUD razor-sharp",
            "CustomSky", "Procedural Aurora Borealis / Sakura Dusk sky dome with twinkling stars and world-space Sakura petals, Fireflies or Snow",
            "FastUse", "Accelerates eating food, drinking potions and charging bows via extra packets or timer",
            "FastBreak", "Removes post-break hit delay and accelerates or completes block mining early",
            "FloatingChest", "Standalone frosted-glass container UI for Chests (with 3D chest-lid projection), Player Inventory backpack, Crafting Tables, Furnaces and other containers",
            "LyricCard", "Draggable frosted-glass NetEase Cloud Music multi-line synced lyric HUD card with smooth scrolling and progress bar",
            "Indicators", "Screen-center orbital threat radar tracking incoming Fireballs, Ender Pearls, Arrows in flight and nearby Players with distance badges",
            "WhiteDrizzle", "Cinematic windswept white rain streaks replacing vanilla rain while strictly respecting world roofs",
            "WarpTransition", "Smooth radial glowing wave-front transition triggered on world switches, respawns and long teleports (>8m, ignoring pearls & login)",
            "ModelModifier", "Independent Self/Others Baby, Riding and HideArmor model overrides plus FireScale for low-obstruction PvP flames");

    private static final Map<String, String> DESC_ZH = pairs(
            "AutoClicker", "攻击时按设定 CPS 自动随机连点",
            "KillAura", "自动攻击射程与视角范围内的有效目标",
            "Aimbot", "平滑辅助准星跟瞄有效目标",
            "ClickSound", "点击鼠标时播放清脆自定义音效",
            "NoClickDelay", "移除原版 1.8.9 挥空后的攻击间隔",
            "Velocity", "自定义水平与垂直击退倍率",
            "Criticals", "攻击目标时自动触发暴击效果",
            "Sprint", "无需长按疾跑键自动保持疾跑",
            "Speed", "按选定模式提升移动与连跳速度",
            "TargetStrafe", "战斗时自动围绕当前目标环绕走位",
            "Fly", "启用可调速度的自由飞行模式",
            "KeepSprint", "攻击实体时保持疾跑不减速",
            "NoSlow", "格挡、吃东西或拉弓时减少移动减速",
            "NoJumpDelay", "移除连续跳跃之间的起跳延迟",
            "CustomCape", "渲染自定义喵系披风或 MeowClient/config 下的 PNG/JPG 披风",
            "Animations", "1.7 经典手感与防砍动画（Slide / 1.7 / XIV / Exhibition / Wingy）：含 1.7 攻击敌人与护甲变色（HitColor）、边用边挥、平滑潜行视角、1.7 弓竿握姿、第三人称格挡、血条去白闪、受击晃动倍率与切槽不重置",
            "Derp", "娱乐向自动旋转角色头部朝向",
            "SkinDerp", "周期性切换皮肤外层显示效果",
            "Twerk", "按节奏快速自动下蹲起立",
            "ESP", "以 2D 边角、3D 方框、辉光或透视染色高亮显示实体",
            "NameTag", "NeoRaven 风格 2D 投影毛玻璃名牌：精准悬浮于头顶，含血量/延迟/距离、装备栏与可选轮廓发光",
            "FullBright", "通过伽马或夜视效果照亮暗处画面",
            "Zoom", "按键平滑缩放相机视野便于远眺",
            "Tracers", "从准星绘制指向目标实体的追踪线",
            "Breadcrumbs", "在移动路径后绘制平滑淡出光轨",
            "JumpEffect", "每次起跳在脚下生成扩散光环特效",
            "HitParticles", "攻击命中时生成花瓣或星芒粒子",
            "DamageParticles", "目标受伤时在周围弹出伤害数值",
            "AutoTool", "挖掘方块时自动切换效率最高的工具",
            "Eagle", "接近方块边缘时自动潜行防止坠落",
            "FastPlace", "降低右键连续放置方块的间隔延迟",
            "TimeChanger", "覆盖客户端本地时间与天气显示",
            "AutoGG", "对局结束时自动发送 GG 消息",
            "InventoryManager", "自动整理武器、工具、方块并清理杂物",
            "AutoArmor", "自动穿戴背包内防护最高的装备",
            "Scaffold", "移动或垫高时自动在脚下放置方块",
            "InventoryCleaner", "自动丢弃无用杂物与较弱替换装备",
            "ChestStealer", "按延迟与过滤条件快速拿取箱内物品",
            "AntiVoid", "检测脚下虚空并在坠落前触发保护",
            "NoFall", "落地时减免或阻止摔落伤害",
            "InventoryMove", "打开背包或界面时依然可以行走跳跃",
            "HitSound", "命中目标时播放清脆的命中反馈音效",
            "SelfTag", "第三人称视角下显示自己的名牌",
            "ArrayList", "在屏幕边缘展示已开启的功能，支持自由勾选单个模块、分类过滤与排序",
            "InfoHUD", "实时显示帧率 FPS、移速 BPS 与坐标 XYZ",
            "TargetHUD", "战斗时展示目标头像、血条与装备状态",
            "ArmorHUD", "在快捷栏旁直观显示当前护甲耐久",
            "Tab", "紧凑的键盘方向键快捷模块开关菜单",
            "Logo", "在屏幕顶部展示客户端标识或灵动岛状态栏",
            "ClickGUI", "切换界面布局样式（窗口/面板）与配色主题",
            "Blatant", "解锁高风险战斗与移动类功能模块",
            "Target", "全局控制战斗与视觉类模块的实体筛选范围",
            "AntiBot", "自动过滤服务器反作弊生成的假人目标",
            "Disabler", "调整协议数据包确认与心跳时序兼容",
            "BetterFont", "启用高清晰多字号抗锯齿自定义字体渲染",
            "Trajectories", "实时预览弓箭、珍珠与雪球的抛物线落点",
            "TNTTimer", "在点燃的 TNT 上方显示实时引爆倒计时",
            "DamageIndicator", "受击时在准星周围指示攻击来源方向",
            "BlockOverlay", "以半透明主题发光面与描边替换原版方块选择框",
            "StorageESP", "透视高亮显示箱子、末影箱、熔炉与床的位置",
            "ItemESP", "按稀有度着色高亮地面掉落物并显示堆叠标签",
            "FreeLook", "按住按键自由 360° 环视周围而不改变行进方向",
            "ViewClip", "第三人称视角相机可穿透方块并自定义视距",
            "Keystrokes", "毛玻璃风格实时显示 WASD、空格与鼠标左右键 CPS",
            "PotionHUD", "毛玻璃卡片展示当前生效药水效果与剩余时间条",
            "PostProcess", "单通道画面后处理：泛光、色彩增强、暗角与水下柔和折射",
            "AutoPot", "低血量时自动静默低头投掷瞬间治疗、再生与速度喷溅药水",
            "AutoGapple", "低于设定血量时自动切出并食用金苹果，结束后切回原槽位",
            "AutoClutch", "高空坠落时自动落地水并收水，或在边缘触发紧急方块自救",
            "Blink", "缓冲移动与交互数据包并支持周期脉冲释放与 3D 锚点预览",
            "BedNuker", "自动探测附近的床，优先破除掩体并自动切换最佳工具",
            "Reach", "扩展近战实体命中距离与方块交互距离（需开启高风险模式）",
            "HitBox", "按目标规则扩展实体射线碰撞判定范围（需开启高风险模式）",
            "WTap", "攻击命中后自动执行 WTap / STap / 发包疾跑重置以增强击退连击",
            "KillEffect", "整合本机无畏契约拆包 8 套原版击杀徽章与 7 套 3D 终结特效，以及 2023 冠军奖杯全息舞台与 2021 血月日蚀巨人胜利特效，全套原版 Wwise 音效与冠军主题配乐",
            "SlashEffect", "独立 3D 发光斩击特效：支持猩红双 X 斩、千灵樱斩、赛博青紫与主题配色，命中/暴击/击杀均可自定义触发",
            "Cs2Knife", "合并本机 CS2 拆包 7 骨骼铰接蝴蝶刀与原版爪子刀 + 52 骨骼运动手套手臂：支持蝴蝶刀/爪子刀一键切换、9 款涂装、6 款经典手套、全套第一/第三人称动作与原版 CS2 音效",
            "ValorantKnife", "合并本机无畏契约拆包 3D 24 冠军直刀（Lv3 旋转 VCT 涡轮核心、冠军金裂/紫金星河直刃、冠军主题曲检视）与升级版稚狐夜刃（4 炫彩双脇差），内置 96 骨骼捷风/幽影 1P 手臂、3D 刀光拖尾、检视灵火/星芒特效与原版 Wwise 音效",
            "HandOutline", "原生 Vulkan 第一人称手臂、手持物、CS2 刀具与无畏契约刀具剪影轮廓发光，支持天镜玻璃反射（SkyGlass）与极光流彩",
            "Notifications", "可自由开关的 NeoRaven 右下角毛玻璃胶囊通知，内置星穹/空灵/平滑等原版模块开关音效",
            "TargetESP", "仿 NeoRaven 索敌锁定特效：18 枚受击突刺 3D 环绕晶石（Crystals）、光幕扫描环（Ring）与脉动锁定框",
            "ChunkAnimation", "原生 Vulkan 地形区块加载动画（地下升起/天降/视距飞入/地平线等），零额外绘制开销",
            "Meteors", "3D 世界空间流星轨迹：高空划过的明亮拖尾彗星与星辉",
            "Shaders", "纯 Vulkan 原生 PBR 光影与外部光影包引擎：实时 2048x2048 软阴影贴图、手持动态光源、水体菲涅尔反射、雨天水洼、体积雾与 ACES 色调映射",
            "YSM", "原生 Yes Steve Model（YSM）骨骼角色模型：内置 MeowNeko 及 6 组表情动作、快捷动作轮盘（B 键）、交互式 3D 模型浏览器与外部模型包热加载",
            "Hotbar", "悬浮光学毛玻璃底部物品栏：丝滑滑动选中胶囊、微光底标、栏位数字以及流畅渐变的现代经验条",
            "ScoreboardHUD", "可自由拖拽缩放的毛玻璃圆角计分板，完整保留彩色排版并默认隐藏右侧冗余红字",
            "BetterChat", "一体化毛玻璃聊天框，支持新消息丝滑滑入动画与连续刷屏自动折叠 (xN)",
            "Crosshair", "CS2 / 无畏契约级自定义动态准星：支持十字/圆点/T型/圆环、移速跳跃动态扩散与命中红闪标记",
            "MotionBlur", "原生 Vulkan 3D 场景时域+方向动态模糊，转头丝滑流畅且 2D HUD 始终锐利清晰",
            "CustomSky", "程序化极光天穹/樱落黄昏天空与闪烁星海，附带 3D 世界空间樱花花瓣、萤火虫或冬雪飘落特效",
            "FastUse", "通过补发数据包、瞬间完成或计时加速显著提升吃东西、喝药水与拉弓速度",
            "FastBreak", "移除连续挖方块间隔，支持 0.7 阈值提前完成、倍率加速与瞬间破坏",
            "FloatingChest", "独立毛玻璃悬浮容器界面：美化箱子（支持 3D 箱盖投影）、玩家背包、工作台、熔炉、酿造台等全部容器，附带丝滑弹出动画与发光槽位",
            "LyricCard", "可自由拖拽缩放的网易云音乐独立毛玻璃同步歌词卡片，支持 1/3/5 行丝滑滚动歌词与播放进度条",
            "Indicators", "屏幕中心环形威胁雷达：实时追踪飞来的烈焰弹、末影珍珠、弓箭与附近敌方玩家，附带方向箭头与距离标签",
            "WhiteDrizzle", "电影级微风细白雨丝，优雅替换原版蓝色粗雨条并严格遵循建筑屋顶遮挡",
            "WarpTransition", "跨世界、重生与长距离传送时触发的径向流光波前跃迁动画（自动过滤初次进服与末影珍珠落点）",
            "ModelModifier", "独立控制自身与他人的迷你婴儿体型、骑乘坐姿与隐藏护甲，附带第一人称及实体火焰缩放 (FireScale)");

    private static volatile boolean chinese;

    private ClientLanguage() {}

    public static boolean isChinese() { return chinese; }
    public static void setChinese(boolean enabled) { chinese = enabled; }

    public static String category(Category category) {
        if (!chinese) return category.name();
        switch (category) {
            case COMBAT: return "战斗";
            case MOVEMENT: return "移动";
            case PLAYER: return "玩家";
            case RENDER: return "视觉";
            case MISC: return "其他";
            case WORLD: return "世界";
            case HUD: return "信息";
            case DRAW: return "界面";
            default: return category.name();
        }
    }

    public static String module(Mod mod) { return module(mod.getName()); }

    public static String module(String internalName) {
        return chinese ? MODULES.getOrDefault(internalName, internalName) : internalName;
    }

    public static String value(Value<?> setting) { return value(setting.getName()); }

    public static String value(String internalName) {
        return chinese ? VALUES.getOrDefault(internalName, internalName) : internalName.replaceAll("([a-z])([A-Z])", "$1 $2");
    }

    public static String mode(ModeValue setting) { return option(setting.getName(), setting.getValue()); }

    public static String option(String raw) { return option("", raw); }

    public static String option(String settingName, String raw) {
        if ("Theme".equals(settingName)) {
            if ("MeowClient".equals(raw)) return chinese ? "樱粉" : "Sakura";
            if ("Skeet".equals(raw)) return chinese ? "暮紫" : "Twilight";
            if ("Light".equals(raw)) return chinese ? "奶霜" : "Cream";
        }
        if ("Knife".equals(settingName)) {
            if ("Butterfly".equals(raw)) return chinese ? "蝴蝶刀" : "Butterfly";
            if ("Karambit".equals(raw)) return chinese ? "爪子刀" : "Karambit";
        }
        if ("Message".equals(settingName) && !"Custom".equals(raw)) return raw;
        if ("Weather".equals(settingName) && "Clear".equals(raw)) return chinese ? "晴朗" : raw;
        if (!chinese) {
            if ("CSGO".equals(raw)) return "Window";
            if ("Dropdown".equals(raw)) return "Panels";
            if ("CSGO(Gamesense)".equals(raw)) return "Framed";
            if ("Skeet".equals(raw)) return "Clean";
            if ("LastKill".equals(raw)) return "Last Kill";
            if ("LastOrAce".equals(raw)) return "Last / Ace";
            if ("EveryKill".equals(raw)) return "Every Kill";
            if ("AlwaysReplace".equals(raw)) return "Always Replace";
            if ("KillOnly".equals(raw)) return "Kill Only";
            if ("CrimsonX".equals(raw)) return "Crimson X";
            if ("HitAndKill".equals(raw)) return "Hit & Kill";
            if ("CritAndKill".equals(raw)) return "Crit & Kill";
            if ("AutoCycle".equals(raw)) return "Auto Cycle";
            if ("NeonCycle".equals(raw)) return "Neon Cycle";
            if ("BlackLaminate".equals(raw)) return "Black Laminate";
            if ("DopplerRuby".equals(raw)) return "Doppler Ruby";
            if ("DopplerSapphire".equals(raw)) return "Doppler Sapphire";
            if ("TigerTooth".equals(raw)) return "Tiger Tooth";
            if ("SwordsOnly".equals(raw)) return "Swords Only";
            if ("AllMelee".equals(raw)) return "All Melee";
            if ("CS2Arms".equals(raw)) return "CS2 Arms";
            if ("MCBoth".equals(raw)) return "MC Both";
            if ("MCRight".equals(raw)) return "MC Right";
            if ("HedgeMaze".equals(raw)) return "Hedge Maze";
            if ("SkyGlass".equals(raw)) return "Sky Glass";
            if ("AuroraFill".equals(raw)) return "Aurora Fill";
            if ("MistyCinema".equals(raw)) return "Misty Cinema";
            if ("SoftPastel".equals(raw)) return "Soft Pastel";
            if ("FlyIn".equals(raw)) return "Fly In";
            if ("FromBottom".equals(raw)) return "From Bottom";
            if ("FromTop".equals(raw)) return "From Top";
            if ("CubicOut".equals(raw)) return "Cubic Out";
            if ("SineOut".equals(raw)) return "Sine Out";
            if ("TShape".equals(raw)) return "T-Shape";
            if ("SakuraDusk".equals(raw)) return "Sakura Dusk";
            if ("OldExhibition".equals(raw)) return "Old Exhibition";
            if ("Champions2023".equals(raw)) return "Champions 2023";
            if ("Champions2021".equals(raw)) return "Champions 2021";
            return raw;
        }
        return OPTIONS.getOrDefault(raw, raw);
    }

    public static String bindMode(Mod.BindMode mode) {
        if (!chinese) {
            switch (mode) {
                case TOGGLE: return "Toggle";
                case HOLD: return "Hold";
                case SMART: return "Smart";
                default: return mode.name();
            }
        }
        switch (mode) {
            case TOGGLE: return "切换";
            case HOLD: return "按住";
            case SMART: return "智能";
            default: return mode.name();
        }
    }

    public static String description(Mod mod) {
        return mod == null ? "" : description(mod.getName());
    }

    public static String description(String internalName) {
        if (internalName == null) return "";
        if (chinese) {
            return DESC_ZH.getOrDefault(internalName, DESC_EN.getOrDefault(internalName, ""));
        }
        return DESC_EN.getOrDefault(internalName, "");
    }

    public static String ui(String english) { return chinese ? UI.getOrDefault(english, english) : english; }

    private static Map<String, String> pairs(String... entries) {
        if (entries.length % 2 != 0) throw new IllegalArgumentException("Unpaired translation");
        Map<String, String> result = new HashMap<>();
        for (int i = 0; i < entries.length; i += 2) result.put(entries[i], entries[i + 1]);
        return Collections.unmodifiableMap(result);
    }
}
