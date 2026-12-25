package cn.sux1ng.client.events;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a single-parameter event handler method for {@link EventManager#register(Object)}.
 * Supports priority ordering (higher runs first) and optional cancellation filtering.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface EventTarget {
    int priority() default EventPriority.NORMAL;

    boolean ignoreCancelled() default false;
}
