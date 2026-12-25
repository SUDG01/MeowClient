package cn.sux1ng.client.events.impl;

import cn.sux1ng.client.events.Event;

/**
 * 空中/地面转向事件 — Entity.moveFlying() 触发
 * 可修改 forward / strafe / friction / yaw 实现自定义转向与 MoveFix
 */
public class StrafeEvent extends Event {
    public float forward, strafe, friction, yaw;

    public StrafeEvent(float forward, float strafe, float friction) {
        this(forward, strafe, friction, 0.0F);
    }

    public StrafeEvent(float forward, float strafe, float friction, float yaw) {
        this.forward = forward;
        this.strafe = strafe;
        this.friction = friction;
        this.yaw = yaw;
    }
}
