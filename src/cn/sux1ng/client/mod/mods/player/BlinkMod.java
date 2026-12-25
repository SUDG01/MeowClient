package cn.sux1ng.client.mod.mods.player;

import cn.sux1ng.client.events.EventTarget;
import cn.sux1ng.client.events.impl.PacketReceiveEvent;
import cn.sux1ng.client.events.impl.PacketSendEvent;
import cn.sux1ng.client.mod.Category;
import cn.sux1ng.client.mod.Mod;
import cn.sux1ng.client.movement.PacketBuffer;
import cn.sux1ng.client.movement.PacketReplay;
import cn.sux1ng.client.render.Render3D;
import cn.sux1ng.client.ui.MeowTheme;
import cn.sux1ng.client.util.RenderState;
import cn.sux1ng.client.value.BooleanValue;
import cn.sux1ng.client.value.NumberValue;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.Vec3;

import java.awt.Color;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Buffers outgoing movement and interaction packets with optional periodic pulse release,
 * displaying a glowing 3D anchor box at the last server-acknowledged player position.
 */
public final class BlinkMod extends Mod {
    public final BooleanValue pulse = new BooleanValue("Pulse", false);
    public final NumberValue pulseDelay = new NumberValue("PulseDelay", 500, 100, 3000, 50)
            .setVisibility(() -> pulse.getValue());
    public final BooleanValue showAnchor = new BooleanValue("ShowAnchor", true);

    private final PacketBuffer buffer = new PacketBuffer(320);
    private final List<Vec3> crumbs = new CopyOnWriteArrayList<>();
    private volatile Vec3 anchorPos;
    private long lastPulseMs;

    public BlinkMod() {
        super("Blink", Category.PLAYER);
        addValues(pulse, pulseDelay, showAnchor);
    }

    @Override
    public void enable() {
        buffer.clear();
        crumbs.clear();
        lastPulseMs = System.currentTimeMillis();
        if (mc != null && mc.thePlayer != null) {
            anchorPos = new Vec3(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ);
            crumbs.add(anchorPos);
        } else {
            anchorPos = null;
        }
    }

    @Override
    public void disable() {
        flushAll();
        crumbs.clear();
        anchorPos = null;
    }

    @Override
    public void update() {
        if (mc == null || mc.thePlayer == null) return;
        setSuffix(String.valueOf(buffer.size()));
        if (crumbs.isEmpty()) {
            crumbs.add(new Vec3(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ));
        } else {
            Vec3 last = crumbs.get(crumbs.size() - 1);
            double dx = last.xCoord - mc.thePlayer.posX;
            double dy = last.yCoord - mc.thePlayer.posY;
            double dz = last.zCoord - mc.thePlayer.posZ;
            if (dx * dx + dy * dy + dz * dz > 0.04 && crumbs.size() < 256) {
                crumbs.add(new Vec3(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ));
            }
        }
        if (pulse.getValue() && System.currentTimeMillis() - lastPulseMs >= pulseDelay.getValue().longValue()) {
            flushAll();
            lastPulseMs = System.currentTimeMillis();
            anchorPos = new Vec3(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ);
            crumbs.clear();
            crumbs.add(anchorPos);
        }
    }

    @EventTarget
    public void onSend(PacketSendEvent event) {
        if (PacketReplay.active() || mc == null || mc.thePlayer == null) return;
        Packet<?> p = event.getPacket();
        if (p instanceof C03PacketPlayer
                || p instanceof C02PacketUseEntity
                || p instanceof C0APacketAnimation
                || p instanceof C08PacketPlayerBlockPlacement) {
            if (buffer.offer(p)) {
                event.setCancelled(true);
            } else {
                flushAll();
            }
        }
    }

    @EventTarget
    public void onReceive(PacketReceiveEvent event) {
        if (event.getPacket() instanceof S08PacketPlayerPosLook) {
            buffer.clear();
            crumbs.clear();
            if (mc != null && mc.thePlayer != null) {
                anchorPos = new Vec3(mc.thePlayer.posX, mc.thePlayer.posY, mc.thePlayer.posZ);
            }
        }
    }

    private void flushAll() {
        NetHandlerPlayClient conn = mc == null ? null : mc.getNetHandler();
        if (conn == null) {
            buffer.clear();
            return;
        }
        for (Packet<?> p : buffer.takeAll()) {
            PacketReplay.send(conn, p);
        }
    }

    @Override
    public void render(float partialTicks) {
        if (!showAnchor.getValue() || anchorPos == null || mc == null || mc.getRenderManager() == null) return;
        double rx = mc.getRenderManager().viewerPosX;
        double ry = mc.getRenderManager().viewerPosY;
        double rz = mc.getRenderManager().viewerPosZ;
        AxisAlignedBB box = new AxisAlignedBB(
                anchorPos.xCoord - 0.3 - rx, anchorPos.yCoord - ry, anchorPos.zCoord - 0.3 - rz,
                anchorPos.xCoord + 0.3 - rx, anchorPos.yCoord + 1.8 - ry, anchorPos.zCoord + 0.3 - rz);
        Color top = new Color(MeowTheme.scheme().primary, true);
        Color bot = new Color(MeowTheme.scheme().secondary, true);
        try (RenderState state = RenderState.capture()) {
            GlStateManager.disableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableDepth();
            GlStateManager.depthMask(false);
            GlStateManager.disableCull();
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            Render3D.drawGlowBox(box, top, bot, 0.22f, 0.85f, 1.8f);
        }
    }
}
