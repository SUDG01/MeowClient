package cn.sux1ng.client.events;

import java.lang.invoke.CallSite;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * High-performance NeoRaven-style synchronous event bus.
 *
 * <ul>
 *   <li>Zero-reflection hot path: public {@link EventTarget} methods compile once via
 *       {@link LambdaMetafactory} into direct JIT-inlinable callsites (falling back to
 *       {@link MethodHandle} for non-public/inner listeners).</li>
 *   <li>Lock-free, zero-allocation dispatch over priority-sorted immutable {@code Entry[]}
 *       snapshots — safe across Netty and main threads and immune to re-entrant register/unregister.</li>
 *   <li>Targeted O(subscribed-types) unregistration and fluent lambda subscriptions via
 *       {@link #subscribe(Class, EventListener)}.</li>
 * </ul>
 */
public final class EventManager {
    private static final Object REGISTRY_LOCK = new Object();
    private static final Entry[] EMPTY = new Entry[0];
    private static final AtomicLong SEQUENCE = new AtomicLong();

    /** Lock-free read table: exact Event subclass -> priority-sorted immutable Entry[] snapshot. */
    private static final ConcurrentHashMap<Class<? extends Event>, Entry[]> DISPATCH_TABLE = new ConcurrentHashMap<>();

    /** Per-class cached compiled descriptors so toggling modules never re-scans reflection. */
    private static final ConcurrentHashMap<Class<?>, MethodDescriptor[]> CLASS_CACHE = new ConcurrentHashMap<>();

    /** Reverse index: registered owner object -> exact event types it subscribed to. */
    private static final Map<Object, Class<? extends Event>[]> OWNER_TYPES = new IdentityHashMap<>();

    private EventManager() {}

    @FunctionalInterface
    private interface Invoker {
        void invoke(Object target, Event event) throws Throwable;
    }

    private static final class MethodDescriptor {
        final Class<? extends Event> eventClass;
        final Method method;
        final int priority;
        final boolean ignoreCancelled;
        final Invoker invoker;

        MethodDescriptor(Class<? extends Event> eventClass, Method method, int priority,
                         boolean ignoreCancelled, Invoker invoker) {
            this.eventClass = eventClass;
            this.method = method;
            this.priority = priority;
            this.ignoreCancelled = ignoreCancelled;
            this.invoker = invoker;
        }
    }

    private static final class Entry {
        final Object owner;
        final Method method; // null for lambda subscriptions
        final int priority;
        final boolean ignoreCancelled;
        final long order;
        final Invoker invoker;

        Entry(Object owner, Method method, int priority, boolean ignoreCancelled, long order, Invoker invoker) {
            this.owner = owner;
            this.method = method;
            this.priority = priority;
            this.ignoreCancelled = ignoreCancelled;
            this.order = order;
            this.invoker = invoker;
        }
    }

    /** Registers all {@link EventTarget} methods declared on {@code owner} (including superclasses). */
    public static void register(Object owner) {
        if (owner == null) return;
        MethodDescriptor[] descriptors = getDescriptors(owner.getClass());
        if (descriptors.length == 0) return;

        synchronized (REGISTRY_LOCK) {
            if (OWNER_TYPES.containsKey(owner)) return;
            List<Class<? extends Event>> subscribedTypes = new ArrayList<>(descriptors.length);
            for (MethodDescriptor d : descriptors) {
                Entry entry = new Entry(owner, d.method, d.priority, d.ignoreCancelled,
                        SEQUENCE.incrementAndGet(), d.invoker);
                addEntryLocked(d.eventClass, entry);
                if (!subscribedTypes.contains(d.eventClass)) {
                    subscribedTypes.add(d.eventClass);
                }
            }
            @SuppressWarnings("unchecked")
            Class<? extends Event>[] arr = subscribedTypes.toArray(new Class[0]);
            OWNER_TYPES.put(owner, arr);
        }
    }

    /** Unregisters all {@link EventTarget} handlers owned by {@code owner} in O(subscribed event types). */
    public static void unregister(Object owner) {
        if (owner == null) return;
        synchronized (REGISTRY_LOCK) {
            Class<? extends Event>[] types = OWNER_TYPES.remove(owner);
            if (types == null) return;
            for (Class<? extends Event> type : types) {
                removeByOwnerLocked(type, owner);
            }
        }
    }

    /** Registers a NeoRaven-style functional lambda listener at {@link EventPriority#NORMAL}. */
    public static <T extends Event> EventSubscription subscribe(Class<T> eventClass, EventListener<T> listener) {
        return subscribe(eventClass, EventPriority.NORMAL, false, listener);
    }

    /** Registers a functional lambda listener with explicit priority and cancellation handling. */
    @SuppressWarnings("unchecked")
    public static <T extends Event> EventSubscription subscribe(
            Class<T> eventClass, int priority, boolean ignoreCancelled, EventListener<T> listener) {
        Objects.requireNonNull(eventClass, "eventClass");
        Objects.requireNonNull(listener, "listener");
        final Object token = new Object();
        final Entry entry = new Entry(token, null, priority, ignoreCancelled, SEQUENCE.incrementAndGet(),
                (target, event) -> listener.onEvent((T) event));
        final AtomicBoolean active = new AtomicBoolean(true);

        synchronized (REGISTRY_LOCK) {
            addEntryLocked(eventClass, entry);
        }
        return new EventSubscription() {
            @Override
            public void unsubscribe() {
                if (active.compareAndSet(true, false)) {
                    synchronized (REGISTRY_LOCK) {
                        removeByOwnerLocked(eventClass, token);
                    }
                }
            }

            @Override
            public boolean isActive() {
                return active.get();
            }
        };
    }

    /** Returns true if at least one listener is currently subscribed to {@code eventClass}. */
    public static boolean hasListeners(Class<? extends Event> eventClass) {
        Entry[] snapshot = DISPATCH_TABLE.get(eventClass);
        return snapshot != null && snapshot.length > 0;
    }

    /** Returns the number of active listeners for {@code eventClass}. */
    public static int listenerCount(Class<? extends Event> eventClass) {
        Entry[] snapshot = DISPATCH_TABLE.get(eventClass);
        return snapshot == null ? 0 : snapshot.length;
    }

    /** Dispatches {@code event} synchronously on the caller's thread with zero heap allocations. */
    public static <T extends Event> T call(T event) {
        if (event == null) return null;
        Entry[] snapshot = DISPATCH_TABLE.get(event.getClass());
        if (snapshot == null || snapshot.length == 0) return event;
        for (int i = 0, len = snapshot.length; i < len; i++) {
            Entry entry = snapshot[i];
            if (entry.ignoreCancelled && event.isCancelled()) continue;
            try {
                entry.invoker.invoke(entry.owner, event);
            } catch (Throwable failure) {
                failure.printStackTrace();
            }
        }
        return event;
    }

    private static void addEntryLocked(Class<? extends Event> eventClass, Entry entry) {
        Entry[] current = DISPATCH_TABLE.get(eventClass);
        int curLen = current == null ? 0 : current.length;
        // Guard against duplicate method registration on the same owner
        for (int i = 0; i < curLen; i++) {
            Entry existing = current[i];
            if (existing.owner == entry.owner && Objects.equals(existing.method, entry.method)) {
                return;
            }
        }
        Entry[] next = new Entry[curLen + 1];
        // Insert in descending priority order (higher priority runs first; ties preserve registration order)
        int insertAt = curLen;
        for (int i = 0; i < curLen; i++) {
            if (entry.priority > current[i].priority) {
                insertAt = i;
                break;
            }
        }
        if (insertAt > 0) System.arraycopy(current, 0, next, 0, insertAt);
        next[insertAt] = entry;
        if (insertAt < curLen) System.arraycopy(current, insertAt, next, insertAt + 1, curLen - insertAt);
        DISPATCH_TABLE.put(eventClass, next);
    }

    private static void removeByOwnerLocked(Class<? extends Event> eventClass, Object owner) {
        Entry[] current = DISPATCH_TABLE.get(eventClass);
        if (current == null || current.length == 0) return;
        int kept = 0;
        for (Entry e : current) {
            if (e.owner != owner) kept++;
        }
        if (kept == current.length) return;
        if (kept == 0) {
            DISPATCH_TABLE.put(eventClass, EMPTY);
            return;
        }
        Entry[] next = new Entry[kept];
        int idx = 0;
        for (Entry e : current) {
            if (e.owner != owner) next[idx++] = e;
        }
        DISPATCH_TABLE.put(eventClass, next);
    }

    private static MethodDescriptor[] getDescriptors(Class<?> clazz) {
        return CLASS_CACHE.computeIfAbsent(clazz, EventManager::scanClass);
    }

    private static MethodDescriptor[] scanClass(Class<?> clazz) {
        List<MethodDescriptor> list = new ArrayList<>();
        // Walk class hierarchy so subclasses inherit @EventTarget handlers cleanly
        for (Class<?> c = clazz; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                EventTarget annotation = method.getAnnotation(EventTarget.class);
                if (annotation == null) continue;
                Class<?>[] params = method.getParameterTypes();
                if (params.length != 1 || !Event.class.isAssignableFrom(params[0])) {
                    throw new IllegalArgumentException("@EventTarget needs one Event parameter: " + method);
                }
                if (isOverridden(list, method)) continue;
                @SuppressWarnings("unchecked")
                Class<? extends Event> eventClass = (Class<? extends Event>) params[0];
                Invoker invoker = compileInvoker(c, method, eventClass);
                list.add(new MethodDescriptor(eventClass, method, annotation.priority(),
                        annotation.ignoreCancelled(), invoker));
            }
        }
        return list.isEmpty() ? new MethodDescriptor[0] : list.toArray(new MethodDescriptor[0]);
    }

    private static boolean isOverridden(List<MethodDescriptor> existing, Method candidate) {
        for (MethodDescriptor d : existing) {
            if (d.method.getName().equals(candidate.getName())
                    && Arrays.equals(d.method.getParameterTypes(), candidate.getParameterTypes())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isPubliclyAccessible(Class<?> c) {
        while (c != null) {
            if (!Modifier.isPublic(c.getModifiers())) return false;
            c = c.getEnclosingClass();
        }
        return true;
    }

    private static Invoker compileInvoker(Class<?> ownerClass, Method method, Class<? extends Event> eventClass) {
        boolean isStatic = Modifier.isStatic(method.getModifiers());
        boolean canMetafactory = !isStatic
                && Modifier.isPublic(method.getModifiers())
                && isPubliclyAccessible(ownerClass)
                && isPubliclyAccessible(eventClass);
        // Fast path: compile public instance methods on public event types via LambdaMetafactory for JIT inlining
        if (canMetafactory) {
            try {
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                MethodHandle targetHandle = lookup.unreflect(method);
                MethodType invokedType = MethodType.methodType(Invoker.class);
                MethodType samType = MethodType.methodType(void.class, Object.class, Event.class);
                MethodType instantiated = MethodType.methodType(void.class, ownerClass, eventClass);
                CallSite site = LambdaMetafactory.metafactory(
                        lookup, "invoke", invokedType, samType, targetHandle, instantiated);
                return (Invoker) site.getTarget().invokeExact();
            } catch (Throwable ignored) {
                // Fall back to direct MethodHandle below for restricted/module-scoped classes
            }
        }
        // Fallback: unreflected MethodHandle (still avoids Method.invoke Object[] varargs boxing)
        try {
            method.setAccessible(true);
            MethodHandle handle = MethodHandles.lookup().unreflect(method);
            if (isStatic) {
                return (target, event) -> handle.invoke(event);
            }
            return (target, event) -> handle.invoke(target, event);
        } catch (IllegalAccessException failure) {
            method.setAccessible(true);
            return (target, event) -> method.invoke(isStatic ? null : target, event);
        }
    }
}
