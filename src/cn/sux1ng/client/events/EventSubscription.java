package cn.sux1ng.client.events;

/** Subscription handle returned by {@link EventManager#subscribe} for O(1) unsubscription. */
public interface EventSubscription extends AutoCloseable {
    void unsubscribe();

    boolean isActive();

    @Override
    default void close() {
        unsubscribe();
    }
}
