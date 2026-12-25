package cn.sux1ng.client.events;

/**
 * Execution priority levels for {@link EventTarget} and lambda event subscriptions.
 * Higher values execute earlier (NeoRaven / Orbit convention).
 */
public final class EventPriority {
    public static final int HIGHEST = 100;
    public static final int HIGH = 50;
    public static final int NORMAL = 0;
    public static final int LOW = -50;
    public static final int LOWEST = -100;

    private EventPriority() {}
}
