#!/usr/bin/env python3
"""
Bakes authentic locally-extracted VALORANT KillBanner UI parts, 3D Finisher static/skinned
meshes, 79-bone Mystbloom bloom animation, official chroma textures, and decoded Wwise audio
into compact runtime assets under resources/assets/meowclient/.

Source directory: scratch/val_mystbloom/ (extracted from local VALORANT UE5.3 IO Store paks
via CUE4Parse + vgmstream-cli).
"""

import json
import math
import os
import shutil
import struct
import wave
import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageEnhance, ImageFilter

SRC_ROOT = r'C:\Users\SUX1NG\.gemini\antigravity\brain\9ab3e2b1-aafa-46f3-acd3-b2f904360b7c\scratch\val_mystbloom'
WS_ROOT = r'f:\MeowClient\MeowClient-Reborn'
RES_ROOT = os.path.join(WS_ROOT, 'resources', 'assets', 'meowclient')
KB_OUT = os.path.join(RES_ROOT, 'killeffects', 'valorant_real')
FIN_OUT = os.path.join(RES_ROOT, 'killeffects', 'finisher')
SND_OUT = os.path.join(RES_ROOT, 'sounds', 'valorant')
PREVIEW_OUT = r'C:\Users\SUX1NG\.gemini\antigravity\brain\9ab3e2b1-aafa-46f3-acd3-b2f904360b7c\scratch\val_probe\banner_preview.png'


def ensure_dir(path):
    os.makedirs(path, exist_ok=True)


# ==================== GLB / PSK / PSA Parsers ====================

def load_glb(path):
    with open(path, 'rb') as f:
        magic, ver, length = struct.unpack('<4sII', f.read(12))
        assert magic == b'glTF'
        clen, ctype = struct.unpack('<I4s', f.read(8))
        j = json.loads(f.read(clen))
        blen, btype = struct.unpack('<I4s', f.read(8))
        bin_data = f.read(blen)

    def read_acc(idx):
        a = j['accessors'][idx]
        bv = j['bufferViews'][a['bufferView']]
        base_off = bv.get('byteOffset', 0) + a.get('byteOffset', 0)
        stride = bv.get('byteStride', 0)
        cnt = a['count']
        tmap = {'SCALAR': 1, 'VEC2': 2, 'VEC3': 3, 'VEC4': 4, 'MAT4': 16}
        cmap = {5126: ('f', 4), 5123: ('H', 2), 5125: ('I', 4), 5121: ('B', 1)}
        k = tmap[a['type']]
        dt, esz = cmap[a['componentType']]
        elem_bytes = k * esz
        if stride == 0 or stride == elem_bytes:
            arr = np.frombuffer(bin_data, dtype='<' + dt, count=cnt * k, offset=base_off)
            return arr.reshape((cnt, k)).copy() if k > 1 else arr.copy()
        out = np.empty((cnt, k), dtype='<' + dt)
        for i in range(cnt):
            out[i] = np.frombuffer(bin_data, dtype='<' + dt, count=k, offset=base_off + i * stride)
        return out if k > 1 else out[:, 0]

    return j, read_acc


def compute_smooth_normals(positions, indices):
    normals = np.zeros_like(positions, dtype=np.float32)
    tris = indices.reshape((-1, 3))
    v0 = positions[tris[:, 0]]
    v1 = positions[tris[:, 1]]
    v2 = positions[tris[:, 2]]
    fn = np.cross(v1 - v0, v2 - v0)
    np.add.at(normals, tris[:, 0], fn)
    np.add.at(normals, tris[:, 1], fn)
    np.add.at(normals, tris[:, 2], fn)
    lens = np.linalg.norm(normals, axis=1, keepdims=True)
    normals = np.where(lens > 1e-6, normals / np.maximum(lens, 1e-6), np.array([0.0, 1.0, 0.0], dtype=np.float32))
    return normals.astype(np.float32)


def bake_static_vmk(glb_paths, out_path, y_shift=0.0, scale=1.0):
    """
    Merges one or more GLB static meshes into a compact little-endian VMKM binary:
      Magic 'VMKM' (4B) | int32 vertexCount | int32 indexCount
      vertexCount * 8 floats: px, py, pz, nx, ny, nz, u, v
      indexCount * uint32 indices
    """
    all_verts = []
    all_idx = []
    v_offset = 0
    for glb_path in glb_paths:
        j, read_acc = load_glb(glb_path)
        for mesh in j.get('meshes', []):
            for prim in mesh.get('primitives', []):
                attrs = prim['attributes']
                pos = read_acc(attrs['POSITION']).astype(np.float32) * scale
                pos[:, 1] += y_shift
                idx = read_acc(prim['indices']).astype(np.uint32)
                if 'NORMAL' in attrs:
                    norm = read_acc(attrs['NORMAL']).astype(np.float32)
                else:
                    norm = compute_smooth_normals(pos, idx)
                if 'TEXCOORD_0' in attrs:
                    uv = read_acc(attrs['TEXCOORD_0']).astype(np.float32)
                else:
                    uv = np.zeros((len(pos), 2), dtype=np.float32)
                inter = np.hstack([pos, norm, uv]).astype(np.float32)
                all_verts.append(inter)
                all_idx.append(idx + v_offset)
                v_offset += len(pos)

    verts = np.vstack(all_verts).astype('<f4')
    indices = np.concatenate(all_idx).astype('<u4')
    ensure_dir(os.path.dirname(out_path))
    with open(out_path, 'wb') as f:
        f.write(b'VMKM')
        f.write(struct.pack('<II', len(verts), len(indices)))
        f.write(verts.tobytes())
        f.write(indices.tobytes())
    bmin = verts[:, :3].min(axis=0).round(2)
    bmax = verts[:, :3].max(axis=0).round(2)
    print(f"[VMKM] {os.path.basename(out_path):28s} verts={len(verts):5d} tris={len(indices)//3:5d} size={os.path.getsize(out_path)//1024:4d}KB min={bmin} max={bmax}")


def q2m(q):
    x, y, z, w = q
    return np.array([
        [1 - 2*(y*y + z*z), 2*(x*y - z*w),     2*(x*z + y*w)],
        [2*(x*y + z*w),     1 - 2*(x*x + z*z), 2*(y*z - x*w)],
        [2*(x*z - y*w),     2*(y*z + x*w),     1 - 2*(x*x + y*y)]
    ], dtype=np.float64)


def bake_spirit_skinned_lotus():
    glb_path = os.path.join(SRC_ROOT, r'ShooterGame\Content\Equippables\Finishers\Spirit\Models\Spirit_Finisher_Flower_Skelmesh.glb')
    psk_path = os.path.join(SRC_ROOT, r'ActorX\ShooterGame\Content\Equippables\Finishers\Spirit\Models\Spirit_Finisher_Flower_Skelmesh.psk')
    psa_path = os.path.join(SRC_ROOT, r'ActorX\ShooterGame\Content\Equippables\Finishers\Spirit\Anims\Finisher_Spitr_Flower_Anim.psa')

    j, read_acc = load_glb(glb_path)
    skin = j['skins'][0]
    ibms = read_acc(skin['inverseBindMatrices']).reshape((-1, 4, 4)).transpose((0, 2, 1)).astype(np.float64)
    glb_names = [j['nodes'][idx]['name'] for idx in skin['joints']]
    joint_count = len(glb_names)

    # Concatenate all 3 primitives into a shared vertex pool + 3 primitive index arrays
    all_verts = []
    all_joints = []
    all_weights = []
    prim_indices = []
    v_offset = 0
    for pi, prim in enumerate(j['meshes'][0]['primitives']):
        attrs = prim['attributes']
        pos = read_acc(attrs['POSITION']).astype(np.float32)
        idx = read_acc(prim['indices']).astype(np.uint32)
        norm = read_acc(attrs['NORMAL']).astype(np.float32) if 'NORMAL' in attrs else compute_smooth_normals(pos, idx)
        uv = read_acc(attrs['TEXCOORD_0']).astype(np.float32) if 'TEXCOORD_0' in attrs else np.zeros((len(pos), 2), dtype=np.float32)
        jnts = read_acc(attrs['JOINTS_0']).astype(np.uint8)
        wgts = read_acc(attrs['WEIGHTS_0']).astype(np.float32)
        if wgts.max() > 1.5:
            wgts /= 255.0
        # Normalize weights and quantize to uint8
        wsum = np.maximum(wgts.sum(axis=1, keepdims=True), 1e-5)
        wgts_u8 = np.clip(np.round((wgts / wsum) * 255.0), 0, 255).astype(np.uint8)
        all_verts.append(np.hstack([pos, norm, uv]).astype(np.float32))
        all_joints.append(jnts)
        all_weights.append(wgts_u8)
        prim_indices.append(idx + v_offset)
        v_offset += len(pos)

    verts = np.vstack(all_verts).astype('<f4')
    joints = np.vstack(all_joints).astype(np.uint8)
    weights = np.vstack(all_weights).astype(np.uint8)
    vcount = len(verts)

    # Write VMKS
    vmks_path = os.path.join(FIN_OUT, 'spirit_lotus.vmks')
    ensure_dir(FIN_OUT)
    with open(vmks_path, 'wb') as f:
        f.write(b'VMKS')
        f.write(struct.pack('<III', vcount, joint_count, len(prim_indices)))
        for i in range(vcount):
            f.write(verts[i].tobytes())
            f.write(joints[i].tobytes())
            f.write(weights[i].tobytes())
        for pidx in prim_indices:
            f.write(struct.pack('<I', len(pidx)))
            f.write(pidx.astype('<u4').tobytes())
    print(f"[VMKS] spirit_lotus.vmks            verts={vcount:5d} joints={joint_count} prims={[len(p)//3 for p in prim_indices]} size={os.path.getsize(vmks_path)//1024:4d}KB")

    # Read PSK parent hierarchy
    with open(psk_path, 'rb') as f:
        pdata = f.read()
    pos = 0
    psk_par = []
    while pos + 32 <= len(pdata):
        cid = pdata[pos:pos+20].split(b'\x00')[0].decode('ascii', 'replace')
        _, dsize, dcount = struct.unpack_from('<III', pdata, pos+20)
        pos += 32
        if cid == 'REFSKELT':
            for i in range(dcount):
                _, _, parent = struct.unpack_from('<III', pdata, pos + i * dsize + 64)
                psk_par.append(-1 if parent == 0xFFFFFFFF else parent)
        pos += dsize * dcount

    # Read PSA animation keys + scale keys
    with open(psa_path, 'rb') as f:
        adata = f.read()
    pos = 0
    psa_names = []
    anim_rate = 60.0
    num_frames = 0
    while pos + 32 <= len(adata):
        cid = adata[pos:pos+20].split(b'\x00')[0].decode('ascii', 'replace')
        _, dsize, dcount = struct.unpack_from('<III', adata, pos+20)
        pos += 32
        if cid == 'BONENAMES':
            for i in range(dcount):
                psa_names.append(adata[pos+i*dsize:pos+i*dsize+64].split(b'\x00')[0].decode('ascii', 'replace'))
        elif cid == 'ANIMINFO':
            _, _, _, _, _, _, anim_rate, _, _, num_frames = struct.unpack_from('<iiiiiffiii', adata, pos+128)
        elif cid == 'ANIMKEYS':
            akeys = np.frombuffer(adata, dtype='<f4', count=dcount*8, offset=pos).reshape((num_frames, len(psa_names), 8))
        elif cid == 'SCALEKEYS':
            skeys = np.frombuffer(adata, dtype='<f4', count=dcount*4, offset=pos).reshape((num_frames, len(psa_names), 4))
        pos += dsize * dcount

    psa_idx_for_glb = [psa_names.index(n) for n in glb_names]
    C = np.array([[0.01, 0, 0, 0], [0, 0, 0.01, 0], [0, -0.01, 0, 0], [0, 0, 0, 1]], dtype=np.float64)
    Cinv = np.linalg.inv(C)

    # Sample every 2nd frame (30.2fps -> 77 frames including last frame)
    frame_indices = list(range(0, num_frames, 2))
    if frame_indices[-1] != num_frames - 1:
        frame_indices.append(num_frames - 1)
    duration = (num_frames - 1) / float(anim_rate)

    baked_mats = np.empty((len(frame_indices), joint_count, 12), dtype='<f4')
    for fi, fr in enumerate(frame_indices):
        ws = []
        for gi in range(joint_count):
            pi = psa_idx_for_glb[gi]
            p = akeys[fr, pi, :3].astype(np.float64)
            q = akeys[fr, pi, 3:7].astype(np.float64)
            s = skeys[fr, pi, :3].astype(np.float64)
            qq = q if gi == 0 else np.array([-q[0], -q[1], -q[2], q[3]])
            M = np.eye(4, dtype=np.float64)
            M[:3, :3] = q2m(qq) @ np.diag(s)
            M[:3, 3] = p
            par = psk_par[gi]
            ws.append(M if par < 0 else ws[par] @ M)
        for gi in range(joint_count):
            S = (C @ ws[gi] @ Cinv) @ ibms[gi]
            baked_mats[fi, gi] = S[:3, :].reshape(12).astype('<f4')

    vmka_path = os.path.join(FIN_OUT, 'spirit_lotus_bloom.vmka')
    with open(vmka_path, 'wb') as f:
        f.write(b'VMKA')
        f.write(struct.pack('<IIf', len(frame_indices), joint_count, duration))
        f.write(baked_mats.tobytes())
    print(f"[VMKA] spirit_lotus_bloom.vmka      frames={len(frame_indices):3d} joints={joint_count} dur={duration:.2f}s size={os.path.getsize(vmka_path)//1024:4d}KB")


# ==================== Textures Baking ====================

def bake_finisher_textures():
    tex_out = os.path.join(FIN_OUT, 'tex')
    ensure_dir(tex_out)

    # 1. Mystbloom Giant Lotus 4 Official Chromas (DF + subtle luminous boost from AEM!)
    spirit_chromas = [
        ('pink',   r'Equippables\Finishers\Spirit\Materials\Finisher_Spirit_DF.png',
                   r'Equippables\Finishers\Spirit\Materials\Finisher_Spirit_AEM.png',
                   r'Equippables\Finishers\Spirit\Materials\Garden\Spirit_Finisher_Flowers_DF.png',
                   r'Equippables\Finishers\Spirit\VFX\Garden\Finisher_Spririt_Ground_Decal\Finisher_Spirit_Garden_Ground_Decal_Color_Simple_LUT.png'),
        ('blue',   r'Equippables\Finishers\Spirit\Chromas\v1\Materials\Finisher_Spirit_v1_DF.png',
                   r'Equippables\Finishers\Spirit\Chromas\v1\Materials\Finisher_Spirit_v1_AEM.png',
                   r'Equippables\Finishers\Spirit\Materials\Garden\Spirit_Finisher_Flowers_v1_DF.png',
                   r'Equippables\Finishers\Spirit\VFX\Garden\Finisher_Spririt_Ground_Decal\Finisher_Spirit_Garden_Ground_Decal_Color_v1_Simple_LUT.png'),
        ('orange', r'Equippables\Finishers\Spirit\Chromas\v2\Materials\Finisher_Spirit_v2_DF.png',
                   r'Equippables\Finishers\Spirit\Chromas\v2\Materials\Finisher_Spirit_v2_AEM.png',
                   r'Equippables\Finishers\Spirit\Materials\Garden\Spirit_Finisher_Flowers_v2_DF.png',
                   r'Equippables\Finishers\Spirit\VFX\Garden\Finisher_Spririt_Ground_Decal\Finisher_Spirit_Garden_Ground_Decal_Color_v2_Simple_LUT.png'),
        ('purple', r'Equippables\Finishers\Spirit\Chromas\V3\Materials\Finisher_Spirit_v3_DF.png',
                   r'Equippables\Finishers\Spirit\Chromas\V3\Materials\Finisher_Spirit_v3_AEM.png',
                   r'Equippables\Finishers\Spirit\Materials\Garden\Spirit_Finisher_Flowers_v3_DF.png',
                   r'Equippables\Finishers\Spirit\VFX\Garden\Finisher_Spririt_Ground_Decal\Finisher_Spirit_Garden_Ground_Decal_Color_v3_Simple_LUT.png'),
    ]

    # Shared ground petal carpet grayscale + circular radial mask
    g_base = Image.open(os.path.join(SRC_ROOT, r'Equippables\Finishers\Spirit\VFX\Garden\Finisher_Spririt_Ground_Decal\Finisher_Spirit_Ground_Decal.png')).convert('L').resize((512, 512), Image.LANCZOS)
    g_arr = np.asarray(g_base, dtype=np.float32) / 255.0
    yy, xx = np.mgrid[0:512, 0:512]
    rr = np.sqrt(((xx - 255.5) / 255.5) ** 2 + ((yy - 255.5) / 255.5) ** 2)
    radial_fade = np.clip((1.0 - rr) / 0.34, 0.0, 1.0)
    radial_fade = radial_fade * radial_fade * (3.0 - 2.0 * radial_fade)

    for cname, df_rel, aem_rel, flw_rel, lut_rel in spirit_chromas:
        df = Image.open(os.path.join(SRC_ROOT, df_rel)).convert('RGB').resize((512, 512), Image.LANCZOS)
        aem = Image.open(os.path.join(SRC_ROOT, aem_rel)).convert('RGB').resize((512, 512), Image.LANCZOS)
        df_a = np.asarray(df, dtype=np.float32)
        aem_a = np.asarray(aem, dtype=np.float32) / 255.0
        # Preserve Riot's original rich painted DF petal colors & gold filigree without white-clipping in PostProcess bloom!
        df_mean = df_a.mean(axis=2, keepdims=True)
        df_rich = np.clip(df_mean + (df_a - df_mean) * 1.18, 0, 255)
        lit = np.clip(df_rich * (0.94 + aem_a[:, :, 1:2] * 0.10), 0, 245).astype(np.uint8)
        Image.fromarray(lit, 'RGB').save(os.path.join(tex_out, f'spirit_lotus_{cname}.png'), optimize=True)

        # Garden flowers 128x128
        flw = Image.open(os.path.join(SRC_ROOT, flw_rel)).convert('RGBA')
        flw.save(os.path.join(tex_out, f'spirit_garden_{cname}.png'), optimize=True)

        # Ground petal carpet colored through official Riot LUT!
        lut = np.asarray(Image.open(os.path.join(SRC_ROOT, lut_rel)).convert('RGB'), dtype=np.float32)[1]  # shape (32, 3)
        idx_f = np.clip(g_arr * (len(lut) - 1), 0, len(lut) - 1.001)
        i0 = idx_f.astype(np.int32)
        frac = (idx_f - i0)[:, :, None]
        rgb = lut[i0] * (1.0 - frac) + lut[i0 + 1] * frac
        # Boost visibility & keep gaps between fallen petals cleanly transparent over MC terrain!
        rgb_mean = rgb.mean(axis=2, keepdims=True)
        rgb_sat = np.clip(rgb_mean + (rgb - rgb_mean) * 1.45, 0, 255)
        petal_mask = np.clip((g_arr - 0.12) / 0.88, 0.0, 1.0)
        alpha = np.clip((petal_mask ** 0.85) * radial_fade * 245.0, 0, 255).astype(np.uint8)
        rgba = np.dstack([np.clip(rgb_sat * 1.18, 0, 255).astype(np.uint8), alpha])
        Image.fromarray(rgba, 'RGBA').save(os.path.join(tex_out, f'spirit_carpet_{cname}.png'), optimize=True)

    # 2. Mystbloom Lotus Ground Mandala Decal (Decal.png -> clean white+alpha tintable mandala)
    dec = np.asarray(Image.open(os.path.join(SRC_ROOT, r'Equippables\Finishers\Spirit\VFX\Texture\Decal.png')).convert('RGB').resize((512, 512), Image.LANCZOS), dtype=np.float32) / 255.0
    # R = glowing petal rims, G = soft lotus body, B = inner crown edges
    lum = np.clip(dec[:, :, 0] * 1.0 + dec[:, :, 1] * 0.42 + dec[:, :, 2] * 0.85, 0.0, 1.0)
    core = np.clip(dec[:, :, 0] * 0.95 + dec[:, :, 2] * 0.90, 0.0, 1.0)
    r_ch = np.clip((0.72 + core * 0.28) * 255.0, 0, 255).astype(np.uint8)
    g_ch = np.clip((0.72 + core * 0.28) * 255.0, 0, 255).astype(np.uint8)
    b_ch = np.clip((0.78 + core * 0.22) * 255.0, 0, 255).astype(np.uint8)
    a_ch = np.clip(lum * 255.0, 0, 255).astype(np.uint8)
    Image.fromarray(np.dstack([r_ch, g_ch, b_ch, a_ch]), 'RGBA').save(os.path.join(tex_out, 'spirit_mandala.png'), optimize=True)

    # 3. Mystbloom Energy Ribbon / GodRay texture (white+alpha tintable)
    ray = np.asarray(Image.open(os.path.join(SRC_ROOT, r'Equippables\Finishers\Spirit\VFX\Texture\T_GodRay_Mask01.png')).convert('L').resize((128, 256), Image.LANCZOS), dtype=np.float32) / 255.0
    trail = np.asarray(Image.open(os.path.join(SRC_ROOT, r'Equippables\Finishers\Spirit\VFX\Texture\Spirit_Trail_03.png')).convert('L').resize((128, 256), Image.LANCZOS), dtype=np.float32) / 255.0
    vfx_a = np.clip((ray * 0.72 + trail * 0.45) * 255.0, 0, 255).astype(np.uint8)
    white = np.full_like(vfx_a, 255)
    Image.fromarray(np.dstack([white, white, white, vfx_a]), 'RGBA').save(os.path.join(tex_out, 'spirit_ribbon_vfx.png'), optimize=True)

    # 4. Rose (DarkRose) Monument Texture (512x512 preserving deep black marble & rich velvet crimson!)
    rdf = np.asarray(Image.open(os.path.join(SRC_ROOT, r'Equippables\Finishers\Rose\Materials\Finisher_Rose_DF.png')).convert('RGB').resize((512, 512), Image.LANCZOS), dtype=np.float32)
    rlit = np.clip(rdf * 1.04, 0, 240).astype(np.uint8)
    Image.fromarray(rlit, 'RGB').save(os.path.join(tex_out, 'rose_monument.png'), optimize=True)

    # 5. Rose Ground Crack Decal (512x512 RGBA tintable)
    rdec = np.asarray(Image.open(os.path.join(SRC_ROOT, r'Equippables\Finishers\Rose\VFX\Textures\Rose_Finisher_DecalAlpha_1_TFX.png')).convert('RGB').resize((512, 512), Image.LANCZOS), dtype=np.float32) / 255.0
    # R/G/B encodes jagged burst & fiery outer thorns!
    ra = np.clip(np.maximum(rdec[:, :, 0], rdec[:, :, 1]) * 255.0, 0, 255).astype(np.uint8)
    rim = np.clip(rdec[:, :, 1] * (1.0 - rdec[:, :, 2]), 0, 1)
    rr_c = np.clip((0.75 + rim * 0.25) * 255.0, 0, 255).astype(np.uint8)
    rg_c = np.clip((0.20 + rim * 0.72) * 255.0, 0, 255).astype(np.uint8)
    rb_c = np.clip((0.22 + rim * 0.55) * 255.0, 0, 255).astype(np.uint8)
    Image.fromarray(np.dstack([rr_c, rg_c, rb_c, ra]), 'RGBA').save(os.path.join(tex_out, 'rose_decal.png'), optimize=True)

    # 6. Rose Petal Sprite (crop single crisp rose petal from rosepetal_basecolor.png)
    rp_img = Image.open(os.path.join(SRC_ROOT, r'Equippables\Finishers\Rose\VFX\Textures\rosepetal_basecolor.png')).convert('L')
    # Top-left bright petal at (0..380, 0..340) of 2048? Check size dynamically
    rw, rh = rp_img.size
    crop = rp_img.crop((0, 0, int(rw * 0.19), int(rh * 0.17))).resize((64, 64), Image.LANCZOS)
    ca = np.asarray(crop, dtype=np.float32)
    ca = np.clip((ca - 12.0) * 1.35, 0, 255).astype(np.uint8)
    w64 = np.full_like(ca, 255)
    Image.fromarray(np.dstack([w64, w64, w64, ca]), 'RGBA').save(os.path.join(tex_out, 'rose_petal.png'), optimize=True)

    print("[TEX] Baked all Mystbloom & DarkRose finisher textures.")


# ==================== KillBanner Baking ====================

def make_pip_strip(pip_img, canvas_size, radius, angles_deg, pip_scale=1.0, inward_offset_deg=0.0):
    """
    Renders 5 rotated KillPip slots into a horizontal (5*canvas_size x canvas_size) RGBA strip.
    angles_deg: clockwise degrees from 12 o'clock (0=top, 72=upper-right, etc.).
    """
    strip = Image.new('RGBA', (canvas_size * 5, canvas_size), (0, 0, 0, 0))
    pw = max(4, int(round(pip_img.width * pip_scale)))
    ph = max(4, int(round(pip_img.height * pip_scale)))
    scaled = pip_img.resize((pw, ph), Image.LANCZOS)
    cx = canvas_size * 0.5
    cy = canvas_size * 0.5
    for idx, deg in enumerate(angles_deg):
        rad = math.radians(deg)
        # 0 deg = top (0, -radius), +deg = clockwise (+sin, -cos)
        px = cx + math.sin(rad) * radius
        py = cy - math.cos(rad) * radius
        # PIL rotate is CCW, so clockwise rotation is -deg
        rot = scaled.rotate(-(deg + inward_offset_deg), resample=Image.BICUBIC, expand=True)
        slot = Image.new('RGBA', (canvas_size, canvas_size), (0, 0, 0, 0))
        paste_x = int(round(px - rot.width * 0.5))
        paste_y = int(round(py - rot.height * 0.5))
        slot.alpha_composite(rot, (paste_x, paste_y))
        strip.paste(slot, (idx * canvas_size, 0))
    return strip


def center_on_square(img, size):
    out = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    scale = min(size / float(img.width), size / float(img.height))
    nw = int(round(img.width * scale))
    nh = int(round(img.height * scale))
    resized = img.resize((nw, nh), Image.LANCZOS)
    out.alpha_composite(resized, ((size - nw) // 2, (size - nh) // 2))
    return out


def bake_killbanners():
    kb_src = os.path.join(SRC_ROOT, 'UI', 'InGame', 'KillBanner')
    for sub in ['mystbloom', 'rose', 'classic', 'common']:
        ensure_dir(os.path.join(KB_OUT, sub))

    # --- Common assets ---
    hs = Image.open(os.path.join(kb_src, 'Base', 'Assets', 'Base_headshot.png')).convert('RGBA')
    hs.save(os.path.join(KB_OUT, 'common', 'headshot.png'), optimize=True)

    rad_glow = Image.open(os.path.join(kb_src, 'CommonAssets', 'AnimatedMaterialWidget', 'UI_RadialGradient.png')).convert('L').resize((256, 256), Image.LANCZOS)
    ga = np.asarray(rad_glow, dtype=np.uint8)
    w256 = np.full_like(ga, 255)
    Image.fromarray(np.dstack([w256, w256, w256, ga]), 'RGBA').save(os.path.join(KB_OUT, 'common', 'radial_glow.png'), optimize=True)

    # Floating lotus petal particle (from Spirit_Flower_01.png)
    sp_pet = Image.open(os.path.join(SRC_ROOT, r'Equippables\Finishers\Spirit\VFX\Texture\Spirit_Flower_01.png')).convert('L').resize((64, 128), Image.LANCZOS)
    pa = np.asarray(sp_pet, dtype=np.uint8)
    wpet = np.full_like(pa, 255)
    Image.fromarray(np.dstack([wpet, wpet, wpet, pa]), 'RGBA').save(os.path.join(KB_OUT, 'common', 'petal_particle.png'), optimize=True)

    # --- 1. Mystbloom (Spirit) ---
    # Spirit_Frame is 280x280; resize cleanly to 256x256. Its 5 petal arches sit centered at:
    # 0 deg (top), 72 deg, 144 deg, 216 deg, 288 deg — wait: visually check!
    # In Spirit_Frame.png:
    #   Top crown arch = 0 deg (12 o'clock)
    #   Wait: look at the 5 slits in Spirit_Frame.png:
    #     Slit at bottom (180 deg = 6 o'clock!)
    #     Slits at ~36 deg (1:12), ~108 deg (3:36), ~252 deg (8:24), ~324 deg (10:48)!
    #     So the 5 PETAL ARCHES sit at: 0 deg, 72 deg, 144 deg, 216 deg, 288 deg!!
    #     AND Riot fills kills starting from top-right -> clockwise or symmetric: 0, 72, 288, 144, 216 (1K=top, 2K=+72, 3K=+288, 4K=+144, 5K=+216)!
    #     Let's check standard VALORANT wheel order: clockwise from top-right or starting at 0 deg: 0, 72, 144, 216, 288!
    spirit_frame = Image.open(os.path.join(kb_src, 'Spirit', 'Spirit_Frame.png')).convert('RGBA').resize((256, 256), Image.LANCZOS)
    # Brighten frame alpha/luminance slightly for crisp readability over Minecraft bright sky
    sf_arr = np.asarray(spirit_frame, dtype=np.float32)
    sf_arr[:, :, :3] = np.clip(sf_arr[:, :, :3] * 1.25 + 32.0, 0, 255)
    sf_arr[:, :, 3] = np.clip(sf_arr[:, :, 3] * 1.15, 0, 255)
    spirit_frame_clean = Image.fromarray(sf_arr.astype(np.uint8), 'RGBA')
    spirit_frame_clean.save(os.path.join(KB_OUT, 'mystbloom', 'frame.png'), optimize=True)

    spirit_ring = Image.open(os.path.join(kb_src, 'HypeBeast', 'HypeBeast_RingBG.png')).convert('RGBA').resize((128, 128), Image.LANCZOS)
    spirit_ring.save(os.path.join(KB_OUT, 'mystbloom', 'ring.png'), optimize=True)

    spirit_angles = [0.0, 72.0, 144.0, 216.0, 288.0]
    spirit_map = [
        ('pink',   'Spirit_Emblem_Standard.png', 'Spirit_KillPip_Up_Standard.png'),
        ('blue',   'Spirit_Emblem_v1.png',       'Spirit_KillPip_Up_v1.png'),
        ('orange', 'Spirit_Emblem_v2.png',       'Spirit_KillPip_Up_v2.png'),
        ('purple', 'Spirit_Emblem_v3.png',       'Spirit_KillPip_Up_v3.png'),
    ]
    for cname, emb_f, pip_f in spirit_map:
        emb = Image.open(os.path.join(kb_src, 'Spirit', emb_f)).convert('RGBA')
        emb.save(os.path.join(KB_OUT, 'mystbloom', f'emblem_{cname}.png'), optimize=True)
        pip = Image.open(os.path.join(kb_src, 'Spirit', pip_f)).convert('RGBA')
        # Radius 68px on 256px canvas places the lotus petal pips cleanly inside Spirit_Frame's 5 arches (arch inner=54, outer=82)!
        strip = make_pip_strip(pip, 256, radius=66.0, angles_deg=spirit_angles, pip_scale=0.92)
        strip.save(os.path.join(KB_OUT, 'mystbloom', f'pips_{cname}.png'), optimize=True)

    # --- 2. DarkRose (Rose) ---
    rose_frame = Image.open(os.path.join(kb_src, 'Rose', 'Rose_Frame_BG.png')).convert('RGBA').resize((256, 256), Image.LANCZOS)
    rose_frame.save(os.path.join(KB_OUT, 'rose', 'frame.png'), optimize=True)
    # Rose thorn pips sit cleanly around the 5-slot radial wheel (72 deg apart, starting at 0 deg)
    rose_angles = [0.0, 72.0, 144.0, 216.0, 288.0]
    rose_map = [
        ('pink',   'Rose_Emblem_Standard.png', 'Rose_KillPip_Hover.png'),
        ('blue',   'Rose_Emblem_v2.png',       'Rose_KillPip_Hover_v2.png'),
        ('orange', 'Rose_Emblem_v1.png',       'Rose_KillPip_Hover_v1.png'),
        ('purple', 'Rose_Emblem_v3.png',       'Rose_KillPip_Hover_v3.png'),
    ]
    for cname, emb_f, pip_f in rose_map:
        emb = Image.open(os.path.join(kb_src, 'Rose', emb_f)).convert('RGBA').resize((160, 160), Image.LANCZOS)
        emb.save(os.path.join(KB_OUT, 'rose', f'emblem_{cname}.png'), optimize=True)
        pip = Image.open(os.path.join(kb_src, 'Rose', pip_f)).convert('RGBA')
        bb = pip.getbbox()
        if bb:
            pip = pip.crop(bb)
        strip = make_pip_strip(pip, 256, radius=68.0, angles_deg=rose_angles, pip_scale=1.06)
        strip.save(os.path.join(KB_OUT, 'rose', f'pips_{cname}.png'), optimize=True)

    # --- 3. Classic VALORANT (Base) ---
    base_frame = center_on_square(Image.open(os.path.join(kb_src, 'Base', 'Assets', 'Base_FrameBG.png')).convert('RGBA'), 256)
    base_frame.save(os.path.join(KB_OUT, 'classic', 'frame.png'), optimize=True)
    base_ring = Image.open(os.path.join(kb_src, 'Base', 'Assets', 'Base_RingBG.png')).convert('RGBA').resize((160, 160), Image.LANCZOS)
    base_ring.save(os.path.join(KB_OUT, 'classic', 'ring.png'), optimize=True)
    base_emb = center_on_square(Image.open(os.path.join(kb_src, 'Base', 'Assets', 'Base_Emblem.png')).convert('RGBA'), 128)
    base_emb.save(os.path.join(KB_OUT, 'classic', 'emblem.png'), optimize=True)
    base_pip = Image.open(os.path.join(kb_src, 'Base', 'Assets', 'Base_KillPip_Up.png')).convert('RGBA')
    base_strip = make_pip_strip(base_pip, 256, radius=68.0, angles_deg=[0.0, 72.0, 144.0, 216.0, 288.0], pip_scale=1.02)
    base_strip.save(os.path.join(KB_OUT, 'classic', 'pips.png'), optimize=True)

    # --- Visual Diagnostic Preview (all 3 styles at 5K ACE side-by-side on dark backdrop) ---
    prev = Image.new('RGBA', (256 * 3 + 40, 280), (16, 18, 26, 255))
    def compose_card(frame_p, ring_p, emb_p, pips_p, emb_sz, ring_sz, tint_rgb):
        card = Image.new('RGBA', (256, 256), (0, 0, 0, 0))
        # Soft glow backing
        g_tinted = Image.new('RGBA', (256, 256), tint_rgb + (135,))
        g_mask = rad_glow.resize((256, 256), Image.LANCZOS)
        g_tinted.putalpha(ImageChops.multiply(g_mask, Image.new('L', (256, 256), 140)))
        card.alpha_composite(g_tinted)
        # Frame
        card.alpha_composite(Image.open(frame_p).convert('RGBA'))
        # Ring
        if ring_p:
            rg = Image.open(ring_p).convert('RGBA').resize((ring_sz, ring_sz), Image.LANCZOS)
            card.alpha_composite(rg, ((256 - ring_sz)//2, (256 - ring_sz)//2))
        # All 5 pips
        ps = Image.open(pips_p).convert('RGBA')
        for k in range(5):
            card.alpha_composite(ps.crop((k*256, 0, (k+1)*256, 256)))
        # Emblem
        em = Image.open(emb_p).convert('RGBA').resize((emb_sz, emb_sz), Image.LANCZOS)
        card.alpha_composite(em, ((256 - emb_sz)//2, (256 - emb_sz)//2))
        # Headshot icon at official top offset
        hs_s = hs.resize((34, 34), Image.LANCZOS)
        card.alpha_composite(hs_s, (128 - 17, 128 - 44))
        return card

    c1 = compose_card(os.path.join(KB_OUT, 'mystbloom', 'frame.png'),
                      os.path.join(KB_OUT, 'mystbloom', 'ring.png'),
                      os.path.join(KB_OUT, 'mystbloom', 'emblem_pink.png'),
                      os.path.join(KB_OUT, 'mystbloom', 'pips_pink.png'), 112, 118, (235, 95, 165))
    c2 = compose_card(os.path.join(KB_OUT, 'rose', 'frame.png'),
                      None,
                      os.path.join(KB_OUT, 'rose', 'emblem_pink.png'),
                      os.path.join(KB_OUT, 'rose', 'pips_pink.png'), 132, 118, (245, 20, 40))
    c3 = compose_card(os.path.join(KB_OUT, 'classic', 'frame.png'),
                      os.path.join(KB_OUT, 'classic', 'ring.png'),
                      os.path.join(KB_OUT, 'classic', 'emblem.png'),
                      os.path.join(KB_OUT, 'classic', 'pips.png'), 96, 126, (60, 235, 195))
    prev.alpha_composite(c1, (10, 12))
    prev.alpha_composite(c2, (276, 12))
    prev.alpha_composite(c3, (542, 12))
    prev.save(PREVIEW_OUT)
    print(f"[KB] Baked official Riot KillBanners + saved visual preview -> {PREVIEW_OUT}")


# ==================== Audio Baking ====================

def read_wav_stereo_f32(path):
    with wave.open(path, 'rb') as wf:
        sr = wf.getframerate()
        ch = wf.getnchannels()
        nf = wf.getnframes()
        raw = np.frombuffer(wf.readframes(nf), dtype='<i2').astype(np.float32) / 32768.0
    if ch == 1:
        raw = np.stack([raw, raw], axis=1)
    else:
        raw = raw.reshape((-1, ch))[:, :2]
    return sr, raw


def resample_stereo(data, src_sr, dst_sr):
    if src_sr == dst_sr:
        return data
    n_out = int(round(len(data) * (dst_sr / float(src_sr))))
    x_old = np.linspace(0.0, 1.0, len(data), endpoint=False)
    x_new = np.linspace(0.0, 1.0, n_out, endpoint=False)
    l = np.interp(x_new, x_old, data[:, 0])
    r = np.interp(x_new, x_old, data[:, 1])
    return np.stack([l, r], axis=1).astype(np.float32)


def trim_tail(data, sr, max_sec, fade_sec=0.25, thresh=0.0025):
    max_n = min(len(data), int(round(max_sec * sr)))
    d = data[:max_n].copy()
    # Find last sample above thresh
    env = np.max(np.abs(d), axis=1)
    nz = np.where(env > thresh)[0]
    if len(nz) > 0:
        end = min(len(d), int(nz[-1]) + int(0.18 * sr))
        d = d[:end]
    fn = min(len(d), int(round(fade_sec * sr)))
    if fn > 1:
        fade = np.linspace(1.0, 0.0, fn, dtype=np.float32)[:, None]
        d[-fn:] *= fade
    return d


def write_wav_stereo(path, sr, data, peak_target=0.92):
    pk = float(np.max(np.abs(data))) if len(data) else 0.0
    if pk > 1e-4:
        gain = min(1.35, peak_target / pk) if pk > peak_target else 1.0
        data = data * gain
    pcm = np.clip(np.round(data * 32767.0), -32768, 32767).astype('<i2')
    ensure_dir(os.path.dirname(path))
    with wave.open(path, 'wb') as wf:
        wf.setnchannels(2)
        wf.setsampwidth(2)
        wf.setframerate(sr)
        wf.writeframes(pcm.tobytes())
    print(f"[WAV] {os.path.basename(path):28s} {sr}Hz {len(data)/sr:4.2f}s {os.path.getsize(path)//1024:4d}KB")


def bake_audio():
    wdir = os.path.join(SRC_ROOT, 'Audio', 'wav')
    ensure_dir(SND_OUT)

    # 1. Mystbloom (Spirit) 1K..5K Kill Sounds -> kill_1..5.wav (44.1kHz stereo!)
    spirit_kills = [
        (1, 'Play_UI_KillBanner_Spirit_1_ext_776345784.wav', 2.6),
        (2, 'Play_UI_KillBanner_Spirit_2_ext_142707065.wav', 2.6),
        (3, 'Play_UI_KillBanner_Spirit_3_ext_909874611.wav', 2.6),
        (4, 'Play_UI_KillBanner_Spirit_4_ext_523252028.wav', 2.6),
        (5, 'Play_UI_KillBanner_Spirit_5_ext_749398209.wav', 5.4),
    ]
    for idx, fn, max_s in spirit_kills:
        sr, d = read_wav_stereo_f32(os.path.join(wdir, fn))
        d = resample_stereo(d, sr, 44100)
        d = trim_tail(d, 44100, max_s, fade_sec=0.22)
        write_wav_stereo(os.path.join(SND_OUT, f'kill_{idx}.wav'), 44100, d)

    # 2. Mystbloom (Spirit) Finisher 3-stem mix -> mystbloom_finisher.wav (44.1kHz stereo, 6.2s!)
    sr1, s_imp = read_wav_stereo_f32(os.path.join(wdir, 'Play_Wp_Spirit_Finisher_ext_60987481.wav'))
    sr2, s_blm = read_wav_stereo_f32(os.path.join(wdir, 'Play_Wp_Spirit_Finisher_ext_873553490.wav'))
    sr3, s_amb = read_wav_stereo_f32(os.path.join(wdir, 'Play_Wp_Spirit_Finisher_ext_936833550.wav'))
    dur_n = int(6.2 * 44100)
    mix = np.zeros((dur_n, 2), dtype=np.float32)
    for src_sr, arr, gain in [(sr1, s_imp, 0.72), (sr2, s_blm, 0.88), (sr3, s_amb, 0.45)]:
        r = resample_stereo(arr, src_sr, 44100)
        n = min(dur_n, len(r))
        mix[:n] += r[:n] * gain
    mix = trim_tail(mix, 44100, 6.2, fade_sec=0.85, thresh=0.0)
    write_wav_stereo(os.path.join(SND_OUT, 'mystbloom_finisher.wav'), 44100, mix)

    # 3. DarkRose (Rose) 1K..5K + Finisher (22.05kHz stereo for lean JAR size)
    rose_kills = [
        (1, 'Play_UI_KillBanner_Rose_1_ext_888474136.wav', 2.4),
        (2, 'Play_UI_KillBanner_Rose_2_ext_491411543.wav', 2.4),
        (3, 'Play_UI_KillBanner_Rose_3_ext_364077075.wav', 2.4),
        (4, 'Play_UI_KillBanner_Rose_4_ext_857648583.wav', 2.4),
        (5, 'Play_UI_KillBanner_Rose_5_ext_912713819.wav', 5.2),
    ]
    for idx, fn, max_s in rose_kills:
        sr, d = read_wav_stereo_f32(os.path.join(wdir, fn))
        d = resample_stereo(d, sr, 22050)
        d = trim_tail(d, 22050, max_s, fade_sec=0.22)
        write_wav_stereo(os.path.join(SND_OUT, f'rose_kill_{idx}.wav'), 22050, d)

    sr_re, r_exp = read_wav_stereo_f32(os.path.join(wdir, 'Play_Wp_Finisher_Rose_Explosion_ext_439356469.wav'))
    sr_rb1, r_blm1 = read_wav_stereo_f32(os.path.join(wdir, 'Play_Wp_Finisher_Rose_Bloom_ext_746521934.wav'))
    sr_rb2, r_blm2 = read_wav_stereo_f32(os.path.join(wdir, 'Play_Wp_Finisher_Rose_Bloom_ext_135016940.wav'))
    rdur_n = int(6.2 * 22050)
    rmix = np.zeros((rdur_n, 2), dtype=np.float32)
    for src_sr, arr, gain in [(sr_re, r_exp, 0.72), (sr_rb1, r_blm1, 0.85), (sr_rb2, r_blm2, 0.55)]:
        r = resample_stereo(arr, src_sr, 22050)
        n = min(rdur_n, len(r))
        rmix[:n] += r[:n] * gain
    rmix = trim_tail(rmix, 22050, 6.2, fade_sec=0.85, thresh=0.0)
    write_wav_stereo(os.path.join(SND_OUT, 'rose_finisher.wav'), 22050, rmix)

    # 4. Classic VALORANT (Base) 1K..5K (22.05kHz stereo)
    base_kills = [
        (1, 'Play_UI_KillBanner_Base_1_ext_348954400.wav', 2.4),
        (2, 'Play_UI_KillBanner_Base_2_ext_412643527.wav', 2.4),
        (3, 'Play_UI_KillBanner_Base_3_ext_869943120.wav', 2.4),
        (4, 'Play_UI_KillBanner_Base_4_ext_274787234.wav', 2.4),
        (5, 'Play_UI_KillBanner_Base_6_ext_69566023.wav', 5.0),
    ]
    for idx, fn, max_s in base_kills:
        sr, d = read_wav_stereo_f32(os.path.join(wdir, fn))
        d = resample_stereo(d, sr, 22050)
        d = trim_tail(d, 22050, max_s, fade_sec=0.22)
        write_wav_stereo(os.path.join(SND_OUT, f'classic_kill_{idx}.wav'), 22050, d)


def main():
    print("=== Baking Authentic VALORANT Assets ===")
    # 1. Skinned Mystbloom Giant Lotus + 79-bone Bloom Animation
    bake_spirit_skinned_lotus()

    # 2. Static 3D Finisher Meshes (Mystbloom + DarkRose)
    s_root = os.path.join(SRC_ROOT, r'ShooterGame\Content\Equippables\Finishers\Spirit')
    r_root = os.path.join(SRC_ROOT, r'ShooterGame\Content\Equippables\Finishers\Rose')
    bake_static_vmk([os.path.join(s_root, r'Models\Spirit_Finisher_Flowers.glb')],
                    os.path.join(FIN_OUT, 'spirit_garden_flower.vmk'), y_shift=0.0, scale=1.0)
    bake_static_vmk([os.path.join(s_root, r'VFX\Mesh\SM_Finisher_Spirit_01.glb')],
                    os.path.join(FIN_OUT, 'spirit_dome.vmk'), y_shift=0.0, scale=1.0)
    bake_static_vmk([os.path.join(s_root, r'VFX\Mesh\SM_Finisher_Spirit_12_1.glb')],
                    os.path.join(FIN_OUT, 'spirit_ring.vmk'), y_shift=0.05, scale=1.0)
    bake_static_vmk([os.path.join(s_root, rf'VFX\Mesh\SM_Finisher_Spirit_Line_C_{k}.glb') for k in (1, 2, 3, 4)],
                    os.path.join(FIN_OUT, 'spirit_ribbons.vmk'), y_shift=-1.0, scale=0.65)

    # DarkRose Monument (y_min=-1.60 -> shift up slightly so pedestal sits firmly on Y=0!)
    bake_static_vmk([os.path.join(r_root, r'Models\Finisher_Rose_StaticMesh.glb')],
                    os.path.join(FIN_OUT, 'rose_monument.vmk'), y_shift=0.95, scale=0.82)
    bake_static_vmk([os.path.join(r_root, r'VFX\Meshes\Rose_Finisher_TowerSwirl1_SM.glb')],
                    os.path.join(FIN_OUT, 'rose_swirl.vmk'), y_shift=0.40, scale=0.82)
    bake_static_vmk([os.path.join(r_root, r'VFX\Meshes\Rose_Finisher_CylinderWave_SM.glb')],
                    os.path.join(FIN_OUT, 'rose_wave.vmk'), y_shift=0.0, scale=0.85)

    # 3. Finisher Textures
    bake_finisher_textures()

    # 4. Official Riot KillBanner PNGs
    bake_killbanners()

    # 5. Official Riot Wwise Audio WAVs
    bake_audio()

    # Remove legacy bloated video-cropped mystbloom sheets (replaced by authentic VALORANT assets!)
    legacy_dir = os.path.join(RES_ROOT, 'killeffects', 'mystbloom')
    if os.path.isdir(legacy_dir):
        shutil.rmtree(legacy_dir)
        print(f"[CLEAN] Removed legacy video-cropped sheets: {legacy_dir}")
    legacy_val = os.path.join(RES_ROOT, 'killeffects', 'valorant')
    if os.path.isdir(legacy_val):
        shutil.rmtree(legacy_val)
        print(f"[CLEAN] Removed legacy static emblems: {legacy_val}")

    print("=== DONE ===")


if __name__ == '__main__':
    main()
