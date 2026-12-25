package cn.sux1ng.client.render.ysm;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java parser for Minecraft Bedrock / Yes Steve Model (YSM) geometry files
 * ({@code format_version} 1.12.0 {@code minecraft:geometry} and legacy 1.8.0 {@code geometry.*}).
 *
 * <p>Uses the exact GeckoLib / Yes Steve Model right-handed OpenGL coordinate conversion:
 * <ul>
 *   <li>X is negated from Bedrock JSON ({@code x_gl = -x_bedrock}), placing character's Right at {@code +X},
 *       character's Left at {@code -X}, Up at {@code +Y}, and North/Front at {@code -Z}.</li>
 *   <li>Rotations {@code [rx, ry, rz]} from Bedrock JSON are applied in intrinsic Z-Y-X order as
 *       {@code rotZ(+rz) -> rotY(-ry) -> rotX(-rx)}.</li>
 *   <li>Supports both standard Box UV (with {@code mirror} and V-flipped {@code down}) and Per-Face UV
 *       dictionaries (with negative {@code uv_size} and {@code uv_rotation} 0/90/180/270).</li>
 * </ul>
 */
public final class BedrockGeoModel {
    public static final class Quad {
        // 4 vertices * 3 floats (x,y,z) in Java/OpenGL model pixel units (X already negated)
        public final float[] pos = new float[12];
        // 4 vertices * 2 floats (u,v) normalized [0..1]
        public final float[] uv = new float[8];
        public final float nx, ny, nz;

        public Quad(float nx, float ny, float nz) {
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
        }
    }

    public static final class CubeMesh {
        public final float pivotX, pivotY, pivotZ;
        // Stored in original Bedrock degrees; renderer applies Z(+rz), Y(-ry), X(-rx)
        public final float rotX, rotY, rotZ;
        public final boolean hasRotation;
        public final List<Quad> quads = new ArrayList<>(6);

        CubeMesh(float px, float py, float pz, float rx, float ry, float rz, boolean hasRot) {
            this.pivotX = px;
            this.pivotY = py;
            this.pivotZ = pz;
            this.rotX = rx;
            this.rotY = ry;
            this.rotZ = rz;
            this.hasRotation = hasRot;
        }
    }

    public static final class Bone {
        public final String name;
        public final String lowerName;
        public final String parentName;
        // Pivot in Java/OpenGL space (X already negated from Bedrock JSON)
        public final float pivotX, pivotY, pivotZ;
        // Bind rotation in original Bedrock degrees; additive with animation rotations
        public final float bindRotX, bindRotY, bindRotZ;
        public final boolean neverRender;
        public final boolean glow;
        public final List<CubeMesh> cubes = new ArrayList<>();
        public final List<Bone> children = new ArrayList<>();
        public Bone parent;

        Bone(String name, String parentName, float px, float py, float pz,
             float rx, float ry, float rz, boolean neverRender) {
            this.name = name;
            this.lowerName = name == null ? "" : name.toLowerCase(Locale.ROOT);
            this.parentName = parentName;
            this.pivotX = px;
            this.pivotY = py;
            this.pivotZ = pz;
            this.bindRotX = rx;
            this.bindRotY = ry;
            this.bindRotZ = rz;
            this.neverRender = neverRender;
            this.glow = lowerName.startsWith("ysmglow");
        }

        /** Returns true if this bone or any descendant contains renderable geometry. */
        public boolean hasAnyCubes() {
            if (!cubes.isEmpty()) return true;
            for (Bone c : children) {
                if (c.hasAnyCubes()) return true;
            }
            return false;
        }
    }

    public final String identifier;
    public final int textureWidth;
    public final int textureHeight;
    public final List<Bone> roots;
    public final List<Bone> allBones;
    public final Map<String, Bone> byName;
    public final Map<String, Bone> byLowerName;
    public final float minY;
    public final float maxY;

    private BedrockGeoModel(String identifier, int texW, int texH, List<Bone> roots, List<Bone> allBones,
                            float minY, float maxY) {
        this.identifier = identifier;
        this.textureWidth = Math.max(1, texW);
        this.textureHeight = Math.max(1, texH);
        this.roots = Collections.unmodifiableList(roots);
        this.allBones = Collections.unmodifiableList(allBones);
        this.minY = minY;
        this.maxY = maxY;
        Map<String, Bone> exact = new LinkedHashMap<>();
        Map<String, Bone> lower = new HashMap<>();
        for (Bone b : allBones) {
            exact.put(b.name, b);
            lower.put(b.lowerName, b);
        }
        this.byName = Collections.unmodifiableMap(exact);
        this.byLowerName = Collections.unmodifiableMap(lower);
    }

    public Bone findBone(String... candidates) {
        if (candidates == null) return null;
        for (String c : candidates) {
            if (c == null) continue;
            Bone exact = byName.get(c);
            if (exact != null) return exact;
            Bone low = byLowerName.get(c.toLowerCase(Locale.ROOT));
            if (low != null) return low;
        }
        return null;
    }

    /** Computes an axis-aligned Y/X/Z bounding box for a bone subtree in rest pose. */
    public static void computeSubtreeBounds(Bone bone, float[] minMax6) {
        if (bone == null) return;
        for (CubeMesh cm : bone.cubes) {
            for (Quad q : cm.quads) {
                for (int vi = 0; vi < 4; vi++) {
                    float vx = q.pos[vi * 3];
                    float vy = q.pos[vi * 3 + 1];
                    float vz = q.pos[vi * 3 + 2];
                    if (vx < minMax6[0]) minMax6[0] = vx;
                    if (vy < minMax6[1]) minMax6[1] = vy;
                    if (vz < minMax6[2]) minMax6[2] = vz;
                    if (vx > minMax6[3]) minMax6[3] = vx;
                    if (vy > minMax6[4]) minMax6[4] = vy;
                    if (vz > minMax6[5]) minMax6[5] = vz;
                }
            }
        }
        for (Bone child : bone.children) {
            computeSubtreeBounds(child, minMax6);
        }
    }

    public static BedrockGeoModel parse(String jsonText) {
        if (jsonText == null || jsonText.trim().isEmpty()) return null;
        JsonElement rootEl = new JsonParser().parse(jsonText);
        if (!rootEl.isJsonObject()) return null;
        JsonObject root = rootEl.getAsJsonObject();

        JsonObject geoObj = null;
        String id = "geometry.ysm";
        int texW = 64, texH = 64;

        if (root.has("minecraft:geometry") && root.get("minecraft:geometry").isJsonArray()) {
            JsonArray arr = root.getAsJsonArray("minecraft:geometry");
            if (arr.size() > 0 && arr.get(0).isJsonObject()) {
                geoObj = arr.get(0).getAsJsonObject();
                if (geoObj.has("description") && geoObj.get("description").isJsonObject()) {
                    JsonObject desc = geoObj.getAsJsonObject("description");
                    if (desc.has("identifier")) id = desc.get("identifier").getAsString();
                    if (desc.has("texture_width")) texW = Math.max(1, desc.get("texture_width").getAsInt());
                    if (desc.has("texture_height")) texH = Math.max(1, desc.get("texture_height").getAsInt());
                }
            }
        } else {
            for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                if (entry.getKey().startsWith("geometry.") && entry.getValue().isJsonObject()) {
                    id = entry.getKey();
                    geoObj = entry.getValue().getAsJsonObject();
                    if (geoObj.has("texturewidth")) texW = Math.max(1, geoObj.get("texturewidth").getAsInt());
                    if (geoObj.has("textureheight")) texH = Math.max(1, geoObj.get("textureheight").getAsInt());
                    break;
                }
            }
        }
        if (geoObj == null || !geoObj.has("bones") || !geoObj.get("bones").isJsonArray()) {
            return null;
        }

        List<Bone> all = new ArrayList<>();
        Map<String, Bone> map = new LinkedHashMap<>();
        float minY = Float.POSITIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;

        JsonArray bonesArr = geoObj.getAsJsonArray("bones");
        for (int i = 0; i < bonesArr.size(); i++) {
            if (!bonesArr.get(i).isJsonObject()) continue;
            JsonObject bo = bonesArr.get(i).getAsJsonObject();
            String name = bo.has("name") ? bo.get("name").getAsString() : ("bone_" + i);
            String parent = bo.has("parent") ? bo.get("parent").getAsString() : null;
            float[] piv = readVec3(bo, "pivot", 0f, 0f, 0f);
            float[] rot = readVec3(bo, "rotation", 0f, 0f, 0f);
            boolean boneMirror = bo.has("mirror") && bo.get("mirror").getAsBoolean();
            boolean neverRender = bo.has("neverRender") && bo.get("neverRender").getAsBoolean();

            // GeckoLib / YSM conversion: negate X on bone pivot
            Bone bone = new Bone(name, parent, -piv[0], piv[1], piv[2], rot[0], rot[1], rot[2], neverRender);
            if (bo.has("cubes") && bo.get("cubes").isJsonArray()) {
                JsonArray cubes = bo.getAsJsonArray("cubes");
                for (int ci = 0; ci < cubes.size(); ci++) {
                    if (!cubes.get(ci).isJsonObject()) continue;
                    JsonObject co = cubes.get(ci).getAsJsonObject();
                    CubeMesh mesh = buildCube(co, boneMirror, texW, texH);
                    if (mesh != null) {
                        bone.cubes.add(mesh);
                        float[] org = readVec3(co, "origin", 0f, 0f, 0f);
                        float[] sz = readVec3(co, "size", 0f, 0f, 0f);
                        if (org[1] < minY) minY = org[1];
                        if (org[1] + sz[1] > maxY) maxY = org[1] + sz[1];
                    }
                }
            }
            all.add(bone);
            map.put(name, bone);
        }

        List<Bone> roots = new ArrayList<>();
        for (Bone b : all) {
            if (b.parentName != null && map.containsKey(b.parentName) && map.get(b.parentName) != b) {
                Bone p = map.get(b.parentName);
                b.parent = p;
                p.children.add(b);
            } else {
                roots.add(b);
            }
        }
        if (!Float.isFinite(minY)) minY = 0f;
        if (!Float.isFinite(maxY)) maxY = 32f;
        return new BedrockGeoModel(id, texW, texH, roots, all, minY, maxY);
    }

    private static CubeMesh buildCube(JsonObject co, boolean defaultMirror, int texW, int texH) {
        float[] origin = readVec3(co, "origin", 0f, 0f, 0f);
        float[] size = readVec3(co, "size", 0f, 0f, 0f);
        float inflate = co.has("inflate") ? co.get("inflate").getAsFloat() : 0f;
        boolean mirror = co.has("mirror") ? co.get("mirror").getAsBoolean() : defaultMirror;

        boolean hasRot = co.has("rotation");
        float[] rot = hasRot ? readVec3(co, "rotation", 0f, 0f, 0f) : new float[]{0f, 0f, 0f};
        if (hasRot && rot[0] == 0f && rot[1] == 0f && rot[2] == 0f) {
            hasRot = false;
        }
        float[] piv = co.has("pivot")
                ? readVec3(co, "pivot", 0f, 0f, 0f)
                : new float[]{origin[0] + size[0] * 0.5f, origin[1] + size[1] * 0.5f, origin[2] + size[2] * 0.5f};

        // Exact GeckoLib / YSM Bedrock-to-Java coordinate transform (X negated):
        //   Bedrock +X (East / character Left)  -> Java -X (x0)
        //   Bedrock -X (West / character Right) -> Java +X (x1)
        //   Bedrock +Y (Up)                     -> Java +Y (y1)
        //   Bedrock -Z (North / character Front)-> Java -Z (z0)
        float x0 = -(origin[0] + size[0]) - inflate;
        float x1 = -origin[0] + inflate;
        float y0 = origin[1] - inflate;
        float y1 = origin[1] + size[1] + inflate;
        float z0 = origin[2] - inflate;
        float z1 = origin[2] + size[2] + inflate;

        CubeMesh cm = new CubeMesh(-piv[0], piv[1], piv[2], rot[0], rot[1], rot[2], hasRot);
        float invW = 1.0f / texW;
        float invH = 1.0f / texH;

        JsonElement uvEl = co.get("uv");
        if (uvEl != null && uvEl.isJsonObject()) {
            JsonObject faces = uvEl.getAsJsonObject();
            addPerFace(cm, faces, "north", x0, y0, z0, x1, y1, z1, invW, invH);
            addPerFace(cm, faces, "south", x0, y0, z0, x1, y1, z1, invW, invH);
            addPerFace(cm, faces, "east",  x0, y0, z0, x1, y1, z1, invW, invH);
            addPerFace(cm, faces, "west",  x0, y0, z0, x1, y1, z1, invW, invH);
            addPerFace(cm, faces, "up",    x0, y0, z0, x1, y1, z1, invW, invH);
            addPerFace(cm, faces, "down",  x0, y0, z0, x1, y1, z1, invW, invH);
        } else {
            float u = 0f, v = 0f;
            if (uvEl != null && uvEl.isJsonArray() && uvEl.getAsJsonArray().size() >= 2) {
                JsonArray arr = uvEl.getAsJsonArray();
                u = arr.get(0).getAsFloat();
                v = arr.get(1).getAsFloat();
            }
            // Standard Bedrock box UV uses floor(size) for UV rect dimensions
            float dx = (float) Math.floor(Math.abs(size[0]) + 1e-4f);
            float dy = (float) Math.floor(Math.abs(size[1]) + 1e-4f);
            float dz = (float) Math.floor(Math.abs(size[2]) + 1e-4f);
            if (dx <= 0f) dx = Math.abs(size[0]);
            if (dy <= 0f) dy = Math.abs(size[1]);
            if (dz <= 0f) dz = Math.abs(size[2]);

            // Standard Bedrock box UV unwrap (matches GeckoLib GeoCube):
            //   West  (Java +X, left of North):  (u, v+dz) size (dz, dy)
            //   North (Java -Z, Front):          (u+dz, v+dz) size (dx, dy)
            //   East  (Java -X, right of North): (u+dz+dx, v+dz) size (dz, dy)
            //   South (Java +Z, Back):           (u+dz+dx+dz, v+dz) size (dx, dy)
            //   Up    (Java +Y, Top):            (u+dz, v) size (dx, dz)
            //   Down  (Java -Y, Bottom):         (u+dz+dx, v+dz) size (dx, -dz)
            float uWest  = mirror ? (u + dz + dx) : u;
            float uEast  = mirror ? u : (u + dz + dx);
            addQuad(cm, "west",  x0, y0, z0, x1, y1, z1, uWest, v + dz, dz, dy, invW, invH, mirror, 0);
            addQuad(cm, "north", x0, y0, z0, x1, y1, z1, u + dz, v + dz, dx, dy, invW, invH, mirror, 0);
            addQuad(cm, "east",  x0, y0, z0, x1, y1, z1, uEast, v + dz, dz, dy, invW, invH, mirror, 0);
            addQuad(cm, "south", x0, y0, z0, x1, y1, z1, u + dz + dx + dz, v + dz, dx, dy, invW, invH, mirror, 0);
            addQuad(cm, "up",    x0, y0, z0, x1, y1, z1, u + dz, v, dx, dz, invW, invH, mirror, 0);
            addQuad(cm, "down",  x0, y0, z0, x1, y1, z1, u + dz + dx, v + dz, dx, -dz, invW, invH, mirror, 0);
        }
        return cm;
    }

    private static void addPerFace(CubeMesh cm, JsonObject faces, String faceName,
                                   float x0, float y0, float z0, float x1, float y1, float z1,
                                   float invW, float invH) {
        if (!faces.has(faceName) || !faces.get(faceName).isJsonObject()) return;
        JsonObject f = faces.getAsJsonObject(faceName);
        if (!f.has("uv") || !f.get("uv").isJsonArray()) return;
        JsonArray uv = f.getAsJsonArray("uv");
        if (uv.size() < 2) return;
        float u = uv.get(0).getAsFloat();
        float v = uv.get(1).getAsFloat();
        float uw = 0f, vh = 0f;
        if (f.has("uv_size") && f.get("uv_size").isJsonArray() && f.getAsJsonArray("uv_size").size() >= 2) {
            JsonArray sz = f.getAsJsonArray("uv_size");
            uw = sz.get(0).getAsFloat();
            vh = sz.get(1).getAsFloat();
        }
        // Skip degenerate 0-area UV faces (invisible faces in Blockbench/YSM)
        if (Math.abs(uw) < 1e-6f && Math.abs(vh) < 1e-6f) return;
        int uvRot = f.has("uv_rotation") ? f.get("uv_rotation").getAsInt() : 0;
        addQuad(cm, faceName, x0, y0, z0, x1, y1, z1, u, v, uw, vh, invW, invH, false, uvRot);
    }

    private static void addQuad(CubeMesh cm, String face,
                                float x0, float y0, float z0, float x1, float y1, float z1,
                                float u, float v, float uw, float vh, float invW, float invH,
                                boolean mirror, int uvRotation) {
        // Guard zero-thickness faces so degenerate planes don't waste vertices
        switch (face) {
            case "north":
            case "south":
                if (Math.abs(x1 - x0) < 1e-6f || Math.abs(y1 - y0) < 1e-6f) return;
                break;
            case "east":
            case "west":
                if (Math.abs(z1 - z0) < 1e-6f || Math.abs(y1 - y0) < 1e-6f) return;
                break;
            case "up":
            case "down":
                if (Math.abs(x1 - x0) < 1e-6f || Math.abs(z1 - z0) < 1e-6f) return;
                break;
            default:
                return;
        }

        float u0 = u * invW;
        float v0 = v * invH;
        float u1 = (u + uw) * invW;
        float v1 = (v + vh) * invH;
        if (mirror) {
            float tmp = u0;
            u0 = u1;
            u1 = tmp;
        }

        // 4 corner UVs: TL(0), TR(1), BR(2), BL(3)
        float[] cu = {u0, u1, u1, u0};
        float[] cv = {v0, v0, v1, v1};
        int steps = ((uvRotation / 90) % 4 + 4) % 4;
        if (steps != 0) {
            float[] ru = new float[4];
            float[] rv = new float[4];
            for (int i = 0; i < 4; i++) {
                int src = (i - steps + 4) % 4;
                ru[i] = cu[src];
                rv[i] = cv[src];
            }
            cu = ru;
            cv = rv;
        }

        Quad q;
        switch (face) {
            case "north": // -Z face (Front of model)
                q = new Quad(0f, 0f, -1f);
                setQuad(q,
                        x1, y1, z0, cu[0], cv[0],
                        x0, y1, z0, cu[1], cv[1],
                        x0, y0, z0, cu[2], cv[2],
                        x1, y0, z0, cu[3], cv[3]);
                break;
            case "south": // +Z face (Back of model)
                q = new Quad(0f, 0f, 1f);
                setQuad(q,
                        x0, y1, z1, cu[0], cv[0],
                        x1, y1, z1, cu[1], cv[1],
                        x1, y0, z1, cu[2], cv[2],
                        x0, y0, z1, cu[3], cv[3]);
                break;
            case "east": // Bedrock +X = Java -X (Character's Left side)
                q = new Quad(-1f, 0f, 0f);
                setQuad(q,
                        x0, y1, z0, cu[0], cv[0],
                        x0, y1, z1, cu[1], cv[1],
                        x0, y0, z1, cu[2], cv[2],
                        x0, y0, z0, cu[3], cv[3]);
                break;
            case "west": // Bedrock -X = Java +X (Character's Right side)
                q = new Quad(1f, 0f, 0f);
                setQuad(q,
                        x1, y1, z1, cu[0], cv[0],
                        x1, y1, z0, cu[1], cv[1],
                        x1, y0, z0, cu[2], cv[2],
                        x1, y0, z1, cu[3], cv[3]);
                break;
            case "up": // +Y face (Top)
                q = new Quad(0f, 1f, 0f);
                setQuad(q,
                        x1, y1, z1, cu[0], cv[0],
                        x0, y1, z1, cu[1], cv[1],
                        x0, y1, z0, cu[2], cv[2],
                        x1, y1, z0, cu[3], cv[3]);
                break;
            case "down": // -Y face (Bottom; Bedrock exports negative vh so v0 sits on north edge z0)
                q = new Quad(0f, -1f, 0f);
                setQuad(q,
                        x1, y0, z0, cu[0], cv[0],
                        x0, y0, z0, cu[1], cv[1],
                        x0, y0, z1, cu[2], cv[2],
                        x1, y0, z1, cu[3], cv[3]);
                break;
            default:
                return;
        }
        cm.quads.add(q);
    }

    private static void setQuad(Quad q,
                                float x0, float y0, float z0, float u0, float v0,
                                float x1, float y1, float z1, float u1, float v1,
                                float x2, float y2, float z2, float u2, float v2,
                                float x3, float y3, float z3, float u3, float v3) {
        q.pos[0] = x0; q.pos[1] = y0; q.pos[2] = z0;
        q.pos[3] = x1; q.pos[4] = y1; q.pos[5] = z1;
        q.pos[6] = x2; q.pos[7] = y2; q.pos[8] = z2;
        q.pos[9] = x3; q.pos[10] = y3; q.pos[11] = z3;
        q.uv[0] = u0; q.uv[1] = v0;
        q.uv[2] = u1; q.uv[3] = v1;
        q.uv[4] = u2; q.uv[5] = v2;
        q.uv[6] = u3; q.uv[7] = v3;
    }

    private static float[] readVec3(JsonObject obj, String key, float dx, float dy, float dz) {
        if (!obj.has(key) || !obj.get(key).isJsonArray()) return new float[]{dx, dy, dz};
        JsonArray arr = obj.getAsJsonArray(key);
        if (arr.size() < 3) return new float[]{dx, dy, dz};
        return new float[]{arr.get(0).getAsFloat(), arr.get(1).getAsFloat(), arr.get(2).getAsFloat()};
    }
}
