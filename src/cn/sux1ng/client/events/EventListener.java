package cn.sux1ng.client.events;

/** Functional listener interface for NeoRaven-style lambda subscriptions on {@link EventManager}. */
@FunctionalInterface
public interface EventListener<T extends Event> {
    void onEvent(T event);
}
