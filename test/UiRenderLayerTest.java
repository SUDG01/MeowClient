import cn.sux1ng.client.render.ui.FontAtlas;
import cn.sux1ng.client.render.ui.TonalScheme;
import cn.sux1ng.client.render.ui.UiAnim;
import cn.sux1ng.client.render.ui.UiContext;
import cn.sux1ng.client.render.ui.UiDrawList;
import cn.sux1ng.client.render.ui.UiEase;
import cn.sux1ng.client.render.ui.UiViewport;

import java.util.concurrent.atomic.AtomicInteger;

/** Headless verification for the pure-Java backend-agnostic 2D UI layer. */
public class UiRenderLayerTest {
    public static void main(String[] args) {
        UiDrawList list = new UiDrawList();
        list.pushTransform(10f, 20f, 2f, 2f);
        list.pushAlpha(0.5f);
        list.pushClip(0f, 0f, 50f, 40f);
        list.pushClip(25f, 10f, 50f, 50f);
        list.roundedRect(5f, 5f, 20f, 10f, 4f, 0xFFFFFFFF);
        list.popClip();
        list.popClip();
        list.popAlpha();
        list.popTransform();

        // Expect: clip1, clip2(intersected), sdfRect, clipRestore1, clipDisable
        require(list.size() == 5, "unexpected command count: " + list.size());
        UiDrawList.Cmd clip2 = list.get(1);
        require(clip2.op == UiDrawList.OP_CLIP && clip2.clipEnabled, "second clip missing");
        require(approx(clip2.x, 60f) && approx(clip2.y, 40f) && approx(clip2.w, 50f) && approx(clip2.h, 60f),
                "intersected transformed clip wrong: " + clip2.x + "," + clip2.y + "," + clip2.w + "," + clip2.h);
        UiDrawList.Cmd rect = list.get(2);
        require(rect.op == UiDrawList.OP_SDF_RECT, "rect op mismatch");
        require(approx(rect.x, 20f) && approx(rect.y, 30f) && approx(rect.w, 40f) && approx(rect.h, 20f) && approx(rect.rTL, 8f),
                "transformed rect wrong");
        int alpha = (rect.cTL >>> 24) & 0xFF;
        require(alpha >= 126 && alpha <= 129, "alpha stack not applied: " + alpha);

        // Verify UiContext scope recording without GL.
        UiDrawList captured = new UiDrawList();
        try (UiContext.Scope scope = UiContext.recordOnly(captured, new UiViewport(640, 360, 1280, 720, 2f))) {
            scope.list().blurRect(12, 12, 200, 120, 14, 6f, TonalScheme.SAKURA.frostTint);
            FontAtlas.shared().emitText(scope.list(), FontAtlas.TextStyle.TITLE, "MeowClient 樱花", 20, 24,
                    TonalScheme.SAKURA.onSurface, true, FontAtlas.ALIGN_LEFT);
        }
        require(captured.size() > 10, "blur + text emitted too few commands: " + captured.size());

        // Verify multi-size FontAtlas width monotonicity and bounded page eviction.
        FontAtlas atlas = FontAtlas.shared();
        float bodyW = atlas.measureWidth(FontAtlas.TextStyle.BODY, "MeowClient");
        float titleW = atlas.measureWidth(FontAtlas.TextStyle.TITLE, "MeowClient");
        require(titleW > bodyW * 1.2f, "TITLE should be wider than BODY: " + titleW + " vs " + bodyW);

        AtomicInteger evicted = new AtomicInteger();
        FontAtlas.EvictionListener listener = id -> evicted.incrementAndGet();
        atlas.addEvictionListener(listener);
        try {
            UiDrawList sink = new UiDrawList();
            for (int block = 0; block < 45; block++) {
                StringBuilder sb = new StringBuilder();
                for (int c = 0; c < 64; c++) sb.append((char) (0x4E00 + block * 64 + c));
                sink.clear();
                atlas.emitText(sink, FontAtlas.TextStyle.BODY, sb.toString(), 0, 0, 0xFFFFFFFF, false, FontAtlas.ALIGN_LEFT);
            }
            require(atlas.pages().size() <= FontAtlas.MAX_PAGES, "atlas exceeded MAX_PAGES: " + atlas.pages().size());
        } finally {
            atlas.removeEvictionListener(listener);
        }

        // Verify UiEase & UiAnim
        UiAnim anim = new UiAnim(0f);
        anim.to(100f, 200f, UiEase.EMPHASIZED_DECELERATE);
        anim.update(100f);
        float mid = anim.value();
        require(mid > 50f && mid < 100f, "emphasized decelerate midpoint should exceed 50: " + mid);
        anim.update(150f);
        require(anim.isDone() && approx(anim.value(), 100f), "anim did not complete");

        System.out.println("PASS UiRenderLayerTest: draw list, clip/alpha/transform stacks, multi-size FontAtlas, and UiAnim");
    }

    private static boolean approx(float a, float b) {
        return Math.abs(a - b) < 0.05f;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
