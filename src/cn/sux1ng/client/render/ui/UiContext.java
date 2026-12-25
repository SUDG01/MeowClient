package cn.sux1ng.client.render.ui;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Active UI frame coordinator.
 *
 * <p>Screens and HUD passes open a {@link Scope} so every widget call batches into one
 * {@link UiDrawList} before flushing once to the active {@link UiBackend}. Legacy callers that
 * draw outside an explicit frame automatically flush through the default backend.</p>
 */
public final class UiContext {
    private static volatile UiBackend defaultBackend;
    private static volatile Supplier<UiViewport> defaultViewportSupplier;

    private static final ThreadLocal<ActiveFrame> ACTIVE = new ThreadLocal<>();
    private static final ThreadLocal<float[]> BASE_TRANSFORM = ThreadLocal.withInitial(() -> new float[]{0f, 0f, 1f, 1f});

    public static float[] setBaseTransform(float tx, float ty, float sx, float sy) {
        float[] cur = BASE_TRANSFORM.get();
        float[] prev = new float[]{cur[0], cur[1], cur[2], cur[3]};
        cur[0] = tx; cur[1] = ty; cur[2] = sx; cur[3] = sy;
        return prev;
    }

    public static void restoreBaseTransform(float[] prev) {
        if (prev == null) return;
        float[] cur = BASE_TRANSFORM.get();
        cur[0] = prev[0]; cur[1] = prev[1]; cur[2] = prev[2]; cur[3] = prev[3];
    }

    private UiContext() {
    }

    public static void configure(UiBackend backend, Supplier<UiViewport> viewportSupplier) {
        defaultBackend = backend;
        defaultViewportSupplier = viewportSupplier;
    }

    public static UiBackend defaultBackend() {
        return defaultBackend;
    }

    public static UiViewport defaultViewport() {
        Supplier<UiViewport> supplier = defaultViewportSupplier;
        return supplier == null ? new UiViewport(640, 480, 640, 480, 1f) : supplier.get();
    }

    public static UiDrawList activeList() {
        ActiveFrame frame = ACTIVE.get();
        return frame == null ? null : frame.list;
    }

    public static UiViewport activeViewport() {
        ActiveFrame frame = ACTIVE.get();
        return frame == null ? defaultViewport() : frame.viewport;
    }

    public static boolean isRecording() {
        return ACTIVE.get() != null;
    }

    public static Scope begin(UiViewport viewport) {
        return begin(viewport, defaultBackend);
    }

    public static Scope begin(UiViewport viewport, UiBackend backend) {
        ActiveFrame existing = ACTIVE.get();
        if (existing != null && (backend == null || backend == existing.backend)) {
            existing.depth++;
            return new Scope(existing, false);
        }
        ActiveFrame frame = new ActiveFrame(existing, viewport, backend);
        float[] bt = BASE_TRANSFORM.get();
        if (bt[0] != 0f || bt[1] != 0f || bt[2] != 1f || bt[3] != 1f) {
            frame.list.pushTransform(bt[0], bt[1], bt[2], bt[3]);
        }
        ACTIVE.set(frame);
        return new Scope(frame, true);
    }

    /** Records commands into an existing frame without flushing on close (useful for Vulkan/tests). */
    public static Scope recordOnly(UiDrawList targetList, UiViewport viewport) {
        ActiveFrame existing = ACTIVE.get();
        ActiveFrame frame = new ActiveFrame(existing, viewport, null, targetList);
        ACTIVE.set(frame);
        return new Scope(frame, true);
    }

    /** Appends into the active draw list, or executes immediately if called standalone. */
    public static void emit(Consumer<UiDrawList> recorder) {
        ActiveFrame frame = ACTIVE.get();
        if (frame != null) {
            recorder.accept(frame.list);
            return;
        }
        UiBackend backend = defaultBackend;
        if (backend == null) return;
        UiDrawList immediate = IMMEDIATE.get();
        immediate.clear();
        float[] bt = BASE_TRANSFORM.get();
        boolean hasTransform = bt[0] != 0f || bt[1] != 0f || bt[2] != 1f || bt[3] != 1f;
        if (hasTransform) immediate.pushTransform(bt[0], bt[1], bt[2], bt[3]);
        recorder.accept(immediate);
        if (hasTransform) immediate.popTransform();
        if (!immediate.isEmpty()) {
            backend.execute(immediate, defaultViewport());
        }
    }

    private static final ThreadLocal<UiDrawList> IMMEDIATE = ThreadLocal.withInitial(UiDrawList::new);

    private static final class ActiveFrame {
        final ActiveFrame parent;
        final UiViewport viewport;
        final UiBackend backend;
        final UiDrawList list;
        int depth = 1;

        ActiveFrame(ActiveFrame parent, UiViewport viewport, UiBackend backend) {
            this(parent, viewport, backend, new UiDrawList());
        }

        ActiveFrame(ActiveFrame parent, UiViewport viewport, UiBackend backend, UiDrawList list) {
            this.parent = parent;
            this.viewport = viewport;
            this.backend = backend;
            this.list = list;
        }
    }

    public static final class Scope implements AutoCloseable {
        private final ActiveFrame frame;
        private final boolean owner;
        private boolean closed;

        Scope(ActiveFrame frame, boolean owner) {
            this.frame = frame;
            this.owner = owner;
        }

        public UiDrawList list() {
            return frame.list;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            if (!owner) {
                frame.depth--;
                return;
            }
            try {
                if (frame.backend != null && !frame.list.isEmpty()) {
                    frame.backend.execute(frame.list, frame.viewport);
                }
            } finally {
                if (frame.parent == null) {
                    ACTIVE.remove();
                } else {
                    ACTIVE.set(frame.parent);
                }
            }
        }
    }
}
