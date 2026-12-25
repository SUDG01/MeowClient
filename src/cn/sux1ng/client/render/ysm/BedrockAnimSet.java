package cn.sux1ng.client.render.ysm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java Bedrock {@code 1.8.0} {@code .animation.json} parser and full Molang evaluator
 * supporting Yes Steve Model Spec 2 animations:
 * <ul>
 *   <li>Linear &amp; smooth cubic Catmull-Rom ({@code "lerp_mode": "catmullrom"}) keyframes with {@code pre}/{@code post}</li>
 *   <li>{@code v.*} / {@code variable.*} read/write variables &amp; multi-statement Molang scripts</li>
 *   <li>{@code ysm.*} queries &amp; stateful {@code ysm.second_order(name, target, f, z, r)} physics springs</li>
 *   <li>Parallel animation layers ({@code pre_parallel0..7}, {@code parallel0..7})</li>
 * </ul>
 */
public final class BedrockAnimSet {
    public static final class SecondOrderState {
        float y, yd, xp;
        boolean initialized;
    }

    public static final class MolangContext {
        public float animTime;
        public float lifeTime;
        public float deltaTime = 0.016f;
        public float limbSwing;
        public float limbSwingAmount;
        public float groundSpeed;
        public float verticalSpeed;
        public float yawSpeed;
        public float headYaw;
        public float headPitch;
        public float hurtTime;
        public float swingProgress;
        public boolean sneaking;
        public boolean sprinting;
        public boolean onGround;
        public boolean inWater;
        public final Map<String, Float> variables = new HashMap<>();
        private final Map<String, SecondOrderState> springs = new HashMap<>();

        public float getVar(String name) {
            if (name == null) return 0f;
            Float v = variables.get(name.toLowerCase(Locale.ROOT));
            return v != null ? v : 0f;
        }

        public void setVar(String name, float val) {
            if (name != null && Float.isFinite(val)) {
                variables.put(name.toLowerCase(Locale.ROOT), val);
            }
        }

        public void setDefaultVars(Map<String, Float> defaults) {
            if (defaults == null) return;
            for (Map.Entry<String, Float> e : defaults.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.ROOT);
                if (!variables.containsKey(k)) {
                    variables.put(k, e.getValue());
                }
            }
        }

        public float stepSecondOrder(String key, float target, float freq, float damp, float resp) {
            if (!Float.isFinite(target)) target = 0f;
            String k = key == null ? "default" : key;
            SecondOrderState st = springs.get(k);
            if (st == null) {
                st = new SecondOrderState();
                springs.put(k, st);
            }
            if (!st.initialized) {
                st.y = target;
                st.xp = target;
                st.yd = 0f;
                st.initialized = true;
                return target;
            }
            float dt = Math.max(0.001f, Math.min(0.05f, deltaTime));
            float f = Math.max(0.2f, Math.min(12.0f, freq <= 0f ? 2.0f : freq));
            float z = Math.max(0.15f, Math.min(2.0f, damp <= 0f ? 0.6f : damp));
            float r = Math.max(-2.0f, Math.min(2.0f, resp));
            float w = (float) (2.0 * Math.PI * f);
            float k1 = z / (float) (Math.PI * f);
            float k2 = 1.0f / (w * w);
            float k3 = r * z / w;
            float k2Stable = Math.max(k2, Math.max(dt * dt * 0.5f + dt * k1 * 0.5f, dt * k1));
            float xd = (target - st.xp) / dt;
            st.xp = target;
            st.y += dt * st.yd;
            st.yd += dt * (target + k3 * xd - st.y - k1 * st.yd) / k2Stable;
            if (!Float.isFinite(st.y) || !Float.isFinite(st.yd)) {
                st.y = target;
                st.yd = 0f;
            }
            return Math.max(-180f, Math.min(180f, st.y));
        }
    }

    public static final class BonePose {
        public float rotX, rotY, rotZ;
        public float posX, posY, posZ;
        public float scaleX = 1f, scaleY = 1f, scaleZ = 1f;
        public boolean hasRot, hasPos, hasScale;

        public void reset() {
            rotX = rotY = rotZ = 0f;
            posX = posY = posZ = 0f;
            scaleX = scaleY = scaleZ = 1f;
            hasRot = hasPos = hasScale = false;
        }
    }

    public static final class ChannelExpr {
        final String[] exprs; // length 3
        final float[] consts; // fast path when all 3 are numeric constants
        final boolean allConst;

        ChannelExpr(String e0, String e1, String e2) {
            this.exprs = new String[]{e0, e1, e2};
            float[] c = new float[3];
            boolean ok = true;
            for (int i = 0; i < 3; i++) {
                try {
                    c[i] = Float.parseFloat(exprs[i].trim());
                } catch (NumberFormatException nfe) {
                    ok = false;
                }
            }
            this.consts = c;
            this.allConst = ok;
        }

        void eval(MolangContext ctx, float[] out3) {
            if (allConst) {
                out3[0] = consts[0];
                out3[1] = consts[1];
                out3[2] = consts[2];
                return;
            }
            out3[0] = evalMolang(exprs[0], ctx);
            out3[1] = evalMolang(exprs[1], ctx);
            out3[2] = evalMolang(exprs[2], ctx);
        }
    }

    public static final class Keyframe {
        public final float time;
        public final ChannelExpr pre;
        public final ChannelExpr post;
        public final boolean catmullRom;

        Keyframe(float time, ChannelExpr pre, ChannelExpr post, boolean catmullRom) {
            this.time = time;
            this.pre = pre != null ? pre : post;
            this.post = post != null ? post : pre;
            this.catmullRom = catmullRom;
        }
    }

    public static final class Track {
        final ChannelExpr single;
        final List<Keyframe> keyframes;

        Track(ChannelExpr single, List<Keyframe> keyframes) {
            this.single = single;
            this.keyframes = keyframes;
        }

        float maxTime() {
            if (keyframes == null || keyframes.isEmpty()) return 0f;
            return keyframes.get(keyframes.size() - 1).time;
        }

        void sample(float timeSec, MolangContext ctx, float[] out3) {
            if (single != null) {
                single.eval(ctx, out3);
                return;
            }
            if (keyframes == null || keyframes.isEmpty()) {
                out3[0] = out3[1] = out3[2] = 0f;
                return;
            }
            int n = keyframes.size();
            if (n == 1 || timeSec <= keyframes.get(0).time) {
                keyframes.get(0).post.eval(ctx, out3);
                return;
            }
            Keyframe last = keyframes.get(n - 1);
            if (timeSec >= last.time) {
                last.post.eval(ctx, out3);
                return;
            }
            int idx = 0;
            while (idx + 1 < n && keyframes.get(idx + 1).time < timeSec) {
                idx++;
            }
            Keyframe a = keyframes.get(idx);
            Keyframe b = keyframes.get(idx + 1);
            float span = Math.max(1e-5f, b.time - a.time);
            float t = Math.max(0f, Math.min(1f, (timeSec - a.time) / span));

            float[] va = new float[3];
            float[] vb = new float[3];
            a.post.eval(ctx, va);
            b.pre.eval(ctx, vb);

            if ((a.catmullRom || b.catmullRom) && n >= 3) {
                float[] v0 = new float[3];
                float[] v3 = new float[3];
                keyframes.get(Math.max(0, idx - 1)).post.eval(ctx, v0);
                keyframes.get(Math.min(n - 1, idx + 2)).pre.eval(ctx, v3);
                float t2 = t * t;
                float t3 = t2 * t;
                for (int c = 0; c < 3; c++) {
                    out3[c] = 0.5f * ((2f * va[c])
                            + (-v0[c] + vb[c]) * t
                            + (2f * v0[c] - 5f * va[c] + 4f * vb[c] - v3[c]) * t2
                            + (-v0[c] + 3f * va[c] - 3f * vb[c] + v3[c]) * t3);
                }
            } else {
                out3[0] = va[0] + (vb[0] - va[0]) * t;
                out3[1] = va[1] + (vb[1] - va[1]) * t;
                out3[2] = va[2] + (vb[2] - va[2]) * t;
            }
        }
    }

    public static final class BoneTrack {
        public final Track rotation;
        public final Track position;
        public final Track scale;

        BoneTrack(Track rotation, Track position, Track scale) {
            this.rotation = rotation;
            this.position = position;
            this.scale = scale;
        }

        float maxTime() {
            float m = 0f;
            if (rotation != null) m = Math.max(m, rotation.maxTime());
            if (position != null) m = Math.max(m, position.maxTime());
            if (scale != null) m = Math.max(m, scale.maxTime());
            return m;
        }
    }

    public static final class Clip {
        public final String name;
        public final boolean loop;
        public final boolean holdOnLastFrame;
        public final float length;
        public final Map<String, BoneTrack> bones;

        Clip(String name, boolean loop, boolean holdOnLastFrame, float length, Map<String, BoneTrack> bones) {
            this.name = name;
            this.loop = loop;
            this.holdOnLastFrame = holdOnLastFrame;
            this.length = length;
            this.bones = Collections.unmodifiableMap(bones);
        }

        /** Executes any dummy {@code molang} bone expressions first so variables like {@code v.bv} are populated. */
        public void evaluateMolangHook(MolangContext ctx) {
            BoneTrack bt = bones.get("molang");
            if (bt == null) return;
            float t = resolveTime(ctx.animTime);
            float[] tmp = new float[3];
            if (bt.rotation != null) bt.rotation.sample(t, ctx, tmp);
            if (bt.position != null) bt.position.sample(t, ctx, tmp);
            if (bt.scale != null) bt.scale.sample(t, ctx, tmp);
        }

        private float resolveTime(float rawTime) {
            if (length <= 0.001f) return Math.max(0f, rawTime);
            if (loop && !holdOnLastFrame) {
                float m = rawTime % length;
                return m < 0f ? m + length : m;
            }
            return Math.max(0f, Math.min(rawTime, length));
        }

        public void evaluateBone(String boneName, MolangContext ctx, BonePose out) {
            out.reset();
            if (boneName == null) return;
            BoneTrack bt = bones.get(boneName);
            if (bt == null) bt = bones.get(boneName.toLowerCase(Locale.ROOT));
            if (bt == null) return;

            float t = resolveTime(ctx.animTime);
            float[] tmp = new float[3];
            if (bt.rotation != null) {
                bt.rotation.sample(t, ctx, tmp);
                out.rotX = tmp[0]; out.rotY = tmp[1]; out.rotZ = tmp[2];
                out.hasRot = true;
            }
            if (bt.position != null) {
                bt.position.sample(t, ctx, tmp);
                out.posX = tmp[0]; out.posY = tmp[1]; out.posZ = tmp[2];
                out.hasPos = true;
            }
            if (bt.scale != null) {
                bt.scale.sample(t, ctx, tmp);
                out.scaleX = tmp[0]; out.scaleY = tmp[1]; out.scaleZ = tmp[2];
                out.hasScale = true;
            }
        }
    }

    public final Map<String, Clip> clips;
    public final List<Clip> preParallelClips;
    public final List<Clip> parallelClips;

    private BedrockAnimSet(Map<String, Clip> clips) {
        this.clips = Collections.unmodifiableMap(clips);
        List<Clip> pre = new ArrayList<>();
        List<Clip> par = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Clip pc = clips.get("pre_parallel" + i);
            if (pc != null && !pc.bones.isEmpty()) pre.add(pc);
            Clip pa = clips.get("parallel" + i);
            if (pa != null && !pa.bones.isEmpty()) par.add(pa);
        }
        this.preParallelClips = Collections.unmodifiableList(pre);
        this.parallelClips = Collections.unmodifiableList(par);
    }

    public static BedrockAnimSet empty() {
        return new BedrockAnimSet(Collections.<String, Clip>emptyMap());
    }

    public static BedrockAnimSet merge(BedrockAnimSet base, BedrockAnimSet extra) {
        if (base == null || base.clips.isEmpty()) return extra == null ? empty() : extra;
        if (extra == null || extra.clips.isEmpty()) return base;
        Map<String, Clip> combined = new HashMap<>(base.clips);
        for (Map.Entry<String, Clip> e : extra.clips.entrySet()) {
            if (!combined.containsKey(e.getKey())) {
                combined.put(e.getKey(), e.getValue());
            }
        }
        return new BedrockAnimSet(combined);
    }

    /** Returns non-locomotion, non-utility emote clip names discovered in this animation set. */
    public List<String> listEmoteNames() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Clip> e : clips.entrySet()) {
            String key = e.getKey();
            if (e.getValue().bones.isEmpty()) continue;
            if (!isUtilityOrLocomotionClip(key)) {
                out.add(key);
            }
        }
        Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private static boolean isUtilityOrLocomotionClip(String key) {
        if (key == null || key.trim().isEmpty()) return true;
        String k = key.toLowerCase(Locale.ROOT);
        if (k.startsWith("emote.") || k.startsWith("extra.") || k.startsWith("action.")) return false;
        if (k.startsWith("extra") && k.length() <= 7) return false;
        if (k.startsWith("parallel") || k.startsWith("pre_parallel") || k.startsWith("——") || k.startsWith("--")) return true;
        if (k.contains("$") || k.contains(":")) return true;
        int dot = k.lastIndexOf('.');
        String leaf = dot >= 0 ? k.substring(dot + 1) : k;
        return leaf.equals("idle") || leaf.equals("stand") || leaf.equals("walk") || leaf.equals("move")
                || leaf.equals("run") || leaf.equals("sprint") || leaf.equals("sneak") || leaf.equals("sneaking")
                || leaf.equals("crouch") || leaf.equals("jump") || leaf.equals("fall") || leaf.equals("fly")
                || leaf.equals("elytra_fly") || leaf.equals("swim") || leaf.equals("swimming") || leaf.equals("swim_stand")
                || leaf.equals("gui") || leaf.equals("sleep") || leaf.equals("elytra") || leaf.equals("climb")
                || leaf.equals("climbing") || leaf.equals("attack") || leaf.equals("attacked") || leaf.equals("swing")
                || leaf.equals("swing_hand") || leaf.equals("swing_offhand") || leaf.equals("use_mainhand")
                || leaf.equals("use_offhand") || leaf.equals("death") || leaf.equals("hurt") || leaf.equals("ride")
                || leaf.equals("ride_pig") || leaf.equals("boat") || leaf.equals("riptide") || leaf.equals("empty")
                || leaf.startsWith("ladder_");
    }

    public Clip findClip(String... names) {
        if (names == null) return null;
        for (String name : names) {
            if (name == null) continue;
            Clip exact = clips.get(name);
            if (exact != null) return exact;
            String low = name.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, Clip> e : clips.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.ROOT);
                if (k.equals(low) || k.endsWith("." + low) || k.endsWith("_" + low)) {
                    return e.getValue();
                }
            }
        }
        return null;
    }

    public static BedrockAnimSet parse(String jsonText) {
        if (jsonText == null || jsonText.trim().isEmpty()) return empty();
        JsonElement rootEl = new JsonParser().parse(jsonText);
        if (!rootEl.isJsonObject()) return empty();
        JsonObject root = rootEl.getAsJsonObject();
        if (!root.has("animations") || !root.get("animations").isJsonObject()) return empty();

        Map<String, Clip> out = new HashMap<>();
        JsonObject anims = root.getAsJsonObject("animations");
        for (Map.Entry<String, JsonElement> entry : anims.entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            JsonObject ao = entry.getValue().getAsJsonObject();
            boolean loop = true;
            boolean hold = false;
            if (ao.has("loop") && ao.get("loop").isJsonPrimitive()) {
                String ls = ao.get("loop").getAsString().trim().toLowerCase(Locale.ROOT);
                if ("false".equals(ls)) {
                    loop = false;
                } else if ("hold_on_last_frame".equals(ls)) {
                    loop = false;
                    hold = true;
                }
            }
            float length = ao.has("animation_length") ? ao.get("animation_length").getAsFloat() : 0f;
            float computedMax = 0f;
            Map<String, BoneTrack> boneMap = new HashMap<>();
            if (ao.has("bones") && ao.get("bones").isJsonObject()) {
                JsonObject bones = ao.getAsJsonObject("bones");
                for (Map.Entry<String, JsonElement> be : bones.entrySet()) {
                    if (!be.getValue().isJsonObject()) continue;
                    JsonObject bo = be.getValue().getAsJsonObject();
                    Track rot = parseTrack(bo.get("rotation"), 0f);
                    Track pos = parseTrack(bo.get("position"), 0f);
                    Track scl = parseTrack(bo.get("scale"), 1f);
                    BoneTrack bt = new BoneTrack(rot, pos, scl);
                    computedMax = Math.max(computedMax, bt.maxTime());
                    boneMap.put(be.getKey(), bt);
                    boneMap.put(be.getKey().toLowerCase(Locale.ROOT), bt);
                }
            }
            if (length <= 0f && computedMax > 0f) {
                length = computedMax;
            }
            out.put(entry.getKey(), new Clip(entry.getKey(), loop, hold, length, boneMap));
        }
        return new BedrockAnimSet(out);
    }

    private static Track parseTrack(JsonElement el, float defVal) {
        if (el == null || el.isJsonNull()) return null;
        if (el.isJsonPrimitive()) {
            String s = el.getAsString();
            return new Track(new ChannelExpr(s, s, s), null);
        }
        if (el.isJsonArray()) {
            ChannelExpr ce = parseVecExpr(el.getAsJsonArray(), defVal);
            return ce == null ? null : new Track(ce, null);
        }
        if (el.isJsonObject()) {
            JsonObject obj = el.getAsJsonObject();
            if (obj.has("vector")) {
                return parseTrack(obj.get("vector"), defVal);
            }
            List<Keyframe> kfs = new ArrayList<>();
            for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                try {
                    float time = Float.parseFloat(e.getKey());
                    JsonElement val = e.getValue();
                    ChannelExpr pre = null;
                    ChannelExpr post = null;
                    boolean catmull = false;
                    if (val.isJsonObject()) {
                        JsonObject ko = val.getAsJsonObject();
                        if (ko.has("lerp_mode") && ko.get("lerp_mode").isJsonPrimitive()) {
                            catmull = "catmullrom".equalsIgnoreCase(ko.get("lerp_mode").getAsString());
                        }
                        if (ko.has("pre")) pre = parseChannelElement(ko.get("pre"), defVal);
                        if (ko.has("post")) post = parseChannelElement(ko.get("post"), defVal);
                        else if (ko.has("vector")) post = parseChannelElement(ko.get("vector"), defVal);
                    } else {
                        post = parseChannelElement(val, defVal);
                    }
                    if (post != null || pre != null) {
                        kfs.add(new Keyframe(time, pre, post, catmull));
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            kfs.sort((a, b) -> Float.compare(a.time, b.time));
            return kfs.isEmpty() ? null : new Track(null, kfs);
        }
        return null;
    }

    private static ChannelExpr parseChannelElement(JsonElement el, float defVal) {
        if (el == null || el.isJsonNull()) return null;
        if (el.isJsonArray()) return parseVecExpr(el.getAsJsonArray(), defVal);
        if (el.isJsonPrimitive()) {
            String s = el.getAsString();
            return new ChannelExpr(s, s, s);
        }
        return null;
    }

    private static ChannelExpr parseVecExpr(JsonArray arr, float defVal) {
        if (arr == null || arr.size() == 0) return null;
        String def = Float.toString(defVal);
        String e0 = arr.size() > 0 ? arr.get(0).getAsString() : def;
        String e1 = arr.size() > 1 ? arr.get(1).getAsString() : e0;
        String e2 = arr.size() > 2 ? arr.get(2).getAsString() : e0;
        return new ChannelExpr(e0, e1, e2);
    }

    /** Safe recursive-descent Bedrock / YSM Molang evaluator (degrees for math.sin/cos). */
    public static float evalMolang(String expr, MolangContext ctx) {
        if (expr == null) return 0f;
        String s = expr.trim();
        if (s.isEmpty()) return 0f;
        try {
            return Float.parseFloat(s);
        } catch (NumberFormatException ignored) {
        }
        try {
            Parser p = new Parser(s, ctx);
            float v = p.parseScript();
            return Float.isFinite(v) ? v : 0f;
        } catch (Throwable ignored) {
            return 0f;
        }
    }

    private static final class Parser {
        private final String s;
        private final int len;
        private final MolangContext ctx;
        private int pos;
        private String lastStringLit;

        Parser(String s, MolangContext ctx) {
            this.s = s;
            this.len = s.length();
            this.ctx = ctx == null ? new MolangContext() : ctx;
        }

        private void skipWs() {
            while (pos < len && s.charAt(pos) <= ' ') pos++;
        }

        private boolean peek(String tok) {
            skipWs();
            return s.startsWith(tok, pos);
        }

        private boolean eat(String tok) {
            skipWs();
            if (s.startsWith(tok, pos)) {
                pos += tok.length();
                return true;
            }
            return false;
        }

        float parseScript() {
            float last = 0f;
            while (pos < len) {
                skipWs();
                if (pos >= len) break;
                if (eat(";")) continue;
                boolean isReturn = false;
                if (s.startsWith("return", pos) && (pos + 6 >= len || !Character.isLetterOrDigit(s.charAt(pos + 6)))) {
                    pos += 6;
                    isReturn = true;
                }
                last = parseAssign();
                if (isReturn) return last;
                if (!eat(";")) break;
            }
            return last;
        }

        private float parseAssign() {
            skipWs();
            int save = pos;
            if (pos < len && (Character.isLetter(s.charAt(pos)) || s.charAt(pos) == '_')) {
                int start = pos;
                while (pos < len) {
                    char ch = s.charAt(pos);
                    if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '.') pos++;
                    else break;
                }
                String lhs = s.substring(start, pos).toLowerCase(Locale.ROOT);
                skipWs();
                if (pos < len && s.charAt(pos) == '=' && (pos + 1 >= len || s.charAt(pos + 1) != '=')) {
                    pos++;
                    float val = parseTernary();
                    if (lhs.startsWith("v.")) ctx.setVar(lhs.substring(2), val);
                    else if (lhs.startsWith("variable.")) ctx.setVar(lhs.substring(9), val);
                    else if (lhs.startsWith("t.")) ctx.setVar("t." + lhs.substring(2), val);
                    else if (lhs.startsWith("temp.")) ctx.setVar("t." + lhs.substring(5), val);
                    return val;
                }
            }
            pos = save;
            return parseTernary();
        }

        float parseTernary() {
            float cond = parseOr();
            if (eat("?")) {
                float a = parseTernary();
                eat(":");
                float b = parseTernary();
                return cond != 0f ? a : b;
            }
            return cond;
        }

        private float parseOr() {
            float v = parseAnd();
            while (eat("||")) {
                float r = parseAnd();
                v = (v != 0f || r != 0f) ? 1f : 0f;
            }
            return v;
        }

        private float parseAnd() {
            float v = parseComp();
            while (eat("&&")) {
                float r = parseComp();
                v = (v != 0f && r != 0f) ? 1f : 0f;
            }
            return v;
        }

        private float parseComp() {
            float v = parseAdd();
            for (;;) {
                if (eat("<=")) v = v <= parseAdd() ? 1f : 0f;
                else if (eat(">=")) v = v >= parseAdd() ? 1f : 0f;
                else if (eat("==")) v = Math.abs(v - parseAdd()) < 1e-4f ? 1f : 0f;
                else if (eat("!=")) v = Math.abs(v - parseAdd()) >= 1e-4f ? 1f : 0f;
                else if (eat("<")) v = v < parseAdd() ? 1f : 0f;
                else if (eat(">")) v = v > parseAdd() ? 1f : 0f;
                else break;
            }
            return v;
        }

        private float parseAdd() {
            float v = parseMul();
            for (;;) {
                if (eat("+")) v += parseMul();
                else if (eat("-")) v -= parseMul();
                else break;
            }
            return v;
        }

        private float parseMul() {
            float v = parseUnary();
            for (;;) {
                if (eat("*")) v *= parseUnary();
                else if (eat("/")) {
                    float d = parseUnary();
                    v = Math.abs(d) < 1e-6f ? 0f : v / d;
                } else break;
            }
            return v;
        }

        private float parseUnary() {
            if (eat("+")) return parseUnary();
            if (eat("-")) return -parseUnary();
            if (eat("!")) return parseUnary() == 0f ? 1f : 0f;
            return parsePrimary();
        }

        private float parsePrimary() {
            skipWs();
            if (pos >= len) return 0f;
            char c = s.charAt(pos);
            if (c == '(') {
                pos++;
                float v = parseTernary();
                eat(")");
                return v;
            }
            if (c == '\'' || c == '"') {
                char quote = c;
                pos++;
                int start = pos;
                while (pos < len && s.charAt(pos) != quote) pos++;
                lastStringLit = s.substring(start, pos);
                if (pos < len) pos++;
                return 0f;
            }
            if ((c >= '0' && c <= '9') || c == '.') {
                int start = pos;
                boolean seenDot = false;
                StringBuilder num = new StringBuilder(12);
                while (pos < len) {
                    char ch = s.charAt(pos);
                    if (ch >= '0' && ch <= '9') {
                        num.append(ch);
                        pos++;
                    } else if (ch == '.') {
                        if (!seenDot) {
                            seenDot = true;
                            num.append('.');
                        }
                        // Tolerate occasional pack typos like "0.0.9" without failing the whole expression
                        pos++;
                    } else {
                        break;
                    }
                }
                if (num.length() == 0 || (num.length() == 1 && num.charAt(0) == '.')) return 0f;
                try {
                    return Float.parseFloat(num.toString());
                } catch (NumberFormatException nfe) {
                    return 0f;
                }
            }
            int start = pos;
            while (pos < len) {
                char ch = s.charAt(pos);
                if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '.') pos++;
                else break;
            }
            if (pos == start) {
                pos++; // Skip unrecognized character safely
                return 0f;
            }
            String ident = s.substring(start, pos).toLowerCase(Locale.ROOT);
            if (eat("(")) {
                List<Float> args = new ArrayList<>(5);
                String firstStr = null;
                skipWs();
                if (pos < len && s.charAt(pos) != ')') {
                    lastStringLit = null;
                    args.add(parseTernary());
                    if (lastStringLit != null) firstStr = lastStringLit;
                    while (eat(",")) {
                        args.add(parseTernary());
                    }
                }
                eat(")");
                return evalFunc(ident, firstStr, args);
            }
            return evalVar(ident);
        }

        private float evalFunc(String fn, String strArg, List<Float> a) {
            float x = a.size() > 0 ? a.get(0) : 0f;
            float y = a.size() > 1 ? a.get(1) : 0f;
            float z = a.size() > 2 ? a.get(2) : 0f;
            switch (fn) {
                case "math.sin": return (float) Math.sin(Math.toRadians(x));
                case "math.cos": return (float) Math.cos(Math.toRadians(x));
                case "math.abs": return Math.abs(x);
                case "math.clamp": return Math.max(y, Math.min(z, x));
                case "math.min": return Math.min(x, y);
                case "math.max": return Math.max(x, y);
                case "math.floor": return (float) Math.floor(x);
                case "math.ceil": return (float) Math.ceil(x);
                case "math.round": return Math.round(x);
                case "math.sqrt": return (float) Math.sqrt(Math.max(0f, x));
                case "math.pow": return (float) Math.pow(x, y);
                case "math.exp": return (float) Math.exp(Math.max(-20f, Math.min(20f, x)));
                case "math.ln": return x > 1e-6f ? (float) Math.log(x) : 0f;
                case "math.lerp": return x + (y - x) * z;
                case "math.mod": return Math.abs(y) < 1e-6f ? 0f : (x % y);
                case "math.asin": return (float) Math.toDegrees(Math.asin(Math.max(-1f, Math.min(1f, x))));
                case "math.acos": return (float) Math.toDegrees(Math.acos(Math.max(-1f, Math.min(1f, x))));
                case "math.atan2": return (float) Math.toDegrees(Math.atan2(x, y));
                case "math.hermite_blend": {
                    float t = Math.max(0f, Math.min(1f, x));
                    return 3f * t * t - 2f * t * t * t;
                }
                case "ysm.second_order": {
                    // ysm.second_order('channel', target, freq, damp, resp)
                    float target = a.size() > 1 ? a.get(1) : x;
                    float freq = a.size() > 2 ? a.get(2) : 2.0f;
                    float damp = a.size() > 3 ? a.get(3) : 0.6f;
                    float resp = a.size() > 4 ? a.get(4) : 0.0f;
                    return ctx.stepSecondOrder(strArg != null ? strArg : "s", target, freq, damp, resp);
                }
                default:
                    return 0f;
            }
        }

        private float evalVar(String v) {
            if (v.startsWith("v.")) return ctx.getVar(v.substring(2));
            if (v.startsWith("variable.")) return ctx.getVar(v.substring(9));
            if (v.startsWith("t.")) return ctx.getVar("t." + v.substring(2));
            if (v.startsWith("temp.")) return ctx.getVar("t." + v.substring(5));
            if (v.startsWith("q.")) v = "query." + v.substring(2);
            switch (v) {
                case "math.pi": return (float) Math.PI;
                case "query.anim_time": return ctx.animTime;
                case "query.life_time": return ctx.lifeTime;
                case "query.limb_swing":
                case "query.modified_distance_moved": return ctx.limbSwing;
                case "query.limb_swing_amount":
                case "query.modified_move_speed": return ctx.limbSwingAmount;
                case "query.ground_speed": return ctx.groundSpeed;
                case "query.vertical_speed": return ctx.verticalSpeed;
                case "query.yaw_speed": return ctx.yawSpeed;
                case "query.head_x_rotation":
                case "ysm.head_pitch": return ctx.headPitch;
                case "query.head_y_rotation":
                case "ysm.head_yaw": return ctx.headYaw;
                case "query.hurt_time": return ctx.hurtTime;
                case "query.is_sneaking": return ctx.sneaking ? 1f : 0f;
                case "query.is_sprinting": return ctx.sprinting ? 1f : 0f;
                case "query.is_on_ground": return ctx.onGround ? 1f : 0f;
                case "query.is_in_water": return ctx.inWater ? 1f : 0f;
                case "query.is_alive": return 1f;
                case "query.is_in_first_person": return 0f;
                default: return 0f;
            }
        }
    }
}
