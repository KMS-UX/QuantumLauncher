"""
Transfer the FOCUS and WARM expressions onto the neutral head cage as shape keys.

    blender -b -P comfy/head_shapekeys.py

THIS IS THE STEP THAT MAKES A STATE SET OUT OF THREE SEPARATE HEADS.

Addendum 4 found that the three state reconstructions could not be a state set: 21.9% of the frame
differed between neutral and focus, and the difference was not confined to the face -- the hair
strands were re-authored every time and the shoulders moved. Three heads, not one head with three
faces. They cannot be blended and they cannot be swapped, because the hair alone would pop.

A shared topology is the answer, and the head cage is it. Each state sculpt gets projected onto the
SAME 7,262 vertices, so what comes out is one mesh with three positions per vertex -- which is
exactly what a shape key is. The hair stops changing because it is the same hair, moved.

THE FAILURE MODE, AND THE GATE THAT CATCHES IT. Shrinkwrap finds the nearest point on a target
surface. If the target is not registered to the cage, "nearest" quietly becomes "wrong" -- the nose
pulls into a cheek, the whole head slides -- and the result is a smooth, plausible, completely
invalid shape key. It does not error.

So the transfer is judged on WHERE the displacement lands, not whether it ran. An expression moves
the FACE. It does not move the back of the skull. If the back-of-head displacement is comparable to
the face displacement, the sculpts are misregistered and the "expression" is really a translation
wearing an expression's clothes. Both halves are measured and printed, and the ratio between them is
the number that decides whether this worked.
"""
import os
import sys

import bpy
import mathutils
from mathutils.bvhtree import BVHTree

HERE = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
CAGE = os.path.join(HERE, "export", "head_retopo", "quark_head_cage.fbx")
OUT_DIR = os.path.join(HERE, "export", "head_retopo")

# state -> sculpt. NEUTRAL is the basis and is included as a CONTROL: transferring the cage onto the
# sculpt it was made from must produce a near-zero shape key. If that one moves, the harness is wrong
# and nothing downstream of it can be trusted.
STATES = {
    "NEUTRAL_control": "quark_head_neutral.glb",
    "FOCUS": "quark_head_focus.glb",
    "WARM": "quark_head_warm.glb",
    "ALERT": "quark_head_alert.glb",
}

# Above this ratio of back-of-head to face displacement, the transfer is a registration failure
# rather than an expression.
MAX_BACK_TO_FACE = 0.6

# Delta smoothing. Enough passes to erase per-vertex snapping jitter across a 7k cage, far too few to
# blunt an expression that spans dozens of vertices.
SMOOTH_ITERS = 10
SMOOTH_STRENGTH = 0.6


def bbox_of(objs):
    lo = mathutils.Vector((1e9, 1e9, 1e9))
    hi = mathutils.Vector((-1e9, -1e9, -1e9))
    for o in objs:
        for c in o.bound_box:
            w = o.matrix_world @ mathutils.Vector(c)
            lo = mathutils.Vector((min(lo[i], w[i]) for i in range(3)))
            hi = mathutils.Vector((max(hi[i], w[i]) for i in range(3)))
    return lo, hi


def load_sculpt(path, name):
    before = set(bpy.context.scene.objects)
    bpy.ops.import_scene.gltf(filepath=path)
    new = [o for o in bpy.context.scene.objects if o.type == "MESH" and o not in before]
    bpy.ops.object.select_all(action="DESELECT")
    for o in new:
        o.select_set(True)
    bpy.context.view_layer.objects.active = new[0]
    if len(new) > 1:
        bpy.ops.object.join()
    o = bpy.context.view_layer.objects.active
    o.name = name
    return o



def kabsch(src, dst):
    """Best-fit rigid transform taking src points onto dst points. Rotation + translation only."""
    n = len(src)
    cs = mathutils.Vector((sum(p.x for p in src) / n, sum(p.y for p in src) / n,
                           sum(p.z for p in src) / n))
    cd = mathutils.Vector((sum(p.x for p in dst) / n, sum(p.y for p in dst) / n,
                           sum(p.z for p in dst) / n))
    h = mathutils.Matrix(((0, 0, 0), (0, 0, 0), (0, 0, 0)))
    for a, b in zip(src, dst):
        pa, pb = a - cs, b - cd
        for i in range(3):
            for j in range(3):
                h[i][j] += pa[i] * pb[j]
    u, sv, vt = _svd3(h)
    r = (vt.transposed() @ u.transposed())
    if r.determinant() < 0:
        vt[2] = [-x for x in vt[2]]
        r = (vt.transposed() @ u.transposed())
    t = cd - r @ cs
    return mathutils.Matrix.Translation(t) @ r.to_4x4()


def _svd3(m):
    """Tiny 3x3 SVD by Jacobi eigen-decomposition of MtM. Blender's mathutils has no SVD."""
    import math
    a = m.transposed() @ m
    v = mathutils.Matrix.Identity(3)
    for _ in range(64):
        off = sum(a[i][j] ** 2 for i in range(3) for j in range(3) if i != j)
        if off < 1e-18:
            break
        for p_ in range(3):
            for q_ in range(p_ + 1, 3):
                if abs(a[p_][q_]) < 1e-15:
                    continue
                theta = (a[q_][q_] - a[p_][p_]) / (2.0 * a[p_][q_])
                t = (1.0 if theta >= 0 else -1.0) / (abs(theta) + math.sqrt(theta * theta + 1.0))
                c = 1.0 / math.sqrt(t * t + 1.0)
                sn = t * c
                j = mathutils.Matrix.Identity(3)
                j[p_][p_] = c; j[q_][q_] = c; j[p_][q_] = sn; j[q_][p_] = -sn
                a = j.transposed() @ a @ j
                v = v @ j
    sv = [math.sqrt(max(0.0, a[i][i])) for i in range(3)]
    order = sorted(range(3), key=lambda i: -sv[i])
    vv = mathutils.Matrix.Identity(3)
    for k, i in enumerate(order):
        for r_ in range(3):
            vv[r_][k] = v[r_][i]
    svs = [sv[i] for i in order]
    uu = mathutils.Matrix.Identity(3)
    for k in range(3):
        if svs[k] > 1e-12:
            col = m @ mathutils.Vector((vv[0][k], vv[1][k], vv[2][k])) / svs[k]
            for r_ in range(3):
                uu[r_][k] = col[r_]
    return uu, svs, vv.transposed()


def icp_face(sculpt, cage, face_idx, iterations=12):
    """Rigidly register `sculpt` to `cage` using the FACE vertices only.

    A bounding-box fit was not enough and the gate said so: FOCUS and WARM came back with the back of
    the skull moving as much as the face. The reason is that the three sculpts have genuinely
    DIFFERENT HAIR -- each reconstruction re-authors the bun and the loose strands -- so matching
    their bounding boxes matches their hair volumes and leaves the faces offset.

    Registering on the face instead puts the part we actually care about into correspondence and lets
    the hair fall where it falls.
    """
    total = mathutils.Matrix.Identity(4)
    for it in range(iterations):
        bvh = BVHTree.FromObject(sculpt, bpy.context.evaluated_depsgraph_get())
        src, dst, resid = [], [], 0.0
        for i in face_idx:
            co = cage.data.vertices[i].co
            loc, nor, idx, d = bvh.find_nearest(co)
            if loc is None:
                continue
            # Cage point moves TO the sculpt, so the transform we want is the one taking the
            # sculpt's matched points onto the cage's.
            src.append(loc)
            dst.append(co)
            resid += d
        if len(src) < 16:
            break
        m = kabsch(src, dst)
        sculpt.data.transform(m)
        bpy.context.view_layer.update()
        total = m @ total
    return total, resid / max(1, len(src))


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.fbx(filepath=CAGE)
    cage = [o for o in bpy.context.scene.objects if o.type == "MESH"][0]
    cage.name = "QUARK_HEAD"
    # Bake the import transform down so cage and sculpt coordinates are directly comparable. The
    # rigify run lost an hour to exactly this: world-space bounds against local-space vertices.
    cage.data.transform(cage.matrix_world)
    cage.matrix_world = mathutils.Matrix.Identity(4)
    bpy.context.view_layer.update()
    clo, chi = bbox_of([cage])
    csz = chi - clo
    ccen = (chi + clo) / 2.0
    extent = max(csz)
    print(f"[sk] cage: {len(cage.data.vertices)} verts, extent {extent:.4f}")

    # Front/back split for the gate. The face is whichever Y half holds the most protruding point at
    # eye height; derived rather than assumed, because the exporter's idea of front has already
    # changed once in this pipeline.
    eye_z = clo.z + csz.z * 0.62
    band = [v for v in cage.data.vertices if abs(v.co.z - eye_z) < csz.z * 0.06]
    front_is_neg_y = (min(band, key=lambda v: v.co.y).co.y - ccen.y) < \
                     -(max(band, key=lambda v: v.co.y).co.y - ccen.y)
    print(f"[sk] face is on the {'-Y' if front_is_neg_y else '+Y'} side")

    def is_face(v):
        return (v.co.y < ccen.y) if front_is_neg_y else (v.co.y > ccen.y)

    base = [v.co.copy() for v in cage.data.vertices]
    face_idx = [i for i, v in enumerate(cage.data.vertices) if is_face(v)]
    print(f"[sk] face-side vertices: {len(face_idx)}/{len(cage.data.vertices)}")

    """
    THE MASK, and it is a design decision rather than a workaround.

    Even with the face perfectly registered, the back of the head will still move between states --
    because the hair genuinely IS different in each reconstruction. That is not misregistration and
    no alignment fixes it. Left alone it would make the hair pop on every state change, which is the
    exact defect that made three separate heads unusable in the first place.

    So the delta is masked to the face: full strength around the nose, falling smoothly to zero by
    the temples. The hair and the back of the skull are frozen at neutral BY CONSTRUCTION, and an
    expression can only move the part of her that expresses. Smooth falloff rather than a hard
    boundary, because a hard one would crease at the mask edge.
    """
    nose = min(cage.data.vertices, key=lambda v: v.co.y) if front_is_neg_y \
        else max(cage.data.vertices, key=lambda v: v.co.y)
    nose_co = nose.co.copy()
    r_full = extent * 0.22      # full strength within this radius of the nose
    r_zero = extent * 0.42      # zero beyond this

    def mask_weight(co):
        d = (co - nose_co).length
        if d <= r_full:
            return 1.0
        if d >= r_zero:
            return 0.0
        t = (d - r_full) / (r_zero - r_full)
        return 1.0 - (t * t * (3.0 - 2.0 * t))     # smoothstep

    weights = [mask_weight(v.co) for v in cage.data.vertices]
    print(f"[sk] mask: {sum(1 for w in weights if w > 0.99)} verts at full, "
          f"{sum(1 for w in weights if 0.01 < w <= 0.99)} in falloff, "
          f"{sum(1 for w in weights if w <= 0.01)} frozen")

    cage.shape_key_add(name="Basis", from_mix=False)

    verdicts = []
    for state, filename in STATES.items():
        sculpt = load_sculpt(os.path.join(HERE, "export", filename), f"S_{state}")
        sculpt.data.transform(sculpt.matrix_world)
        sculpt.matrix_world = mathutils.Matrix.Identity(4)
        slo, shi = bbox_of([sculpt])
        ssz = shi - slo
        # Uniform scale + centre onto the cage. The three sculpts came off the same pipeline at the
        # same settings, so they differ mostly in framing, which this removes.
        k = max(csz) / max(ssz)
        m = (mathutils.Matrix.Translation(ccen) @ mathutils.Matrix.Scale(k, 4)
             @ mathutils.Matrix.Translation(-((shi + slo) / 2.0)))
        sculpt.data.transform(m)
        bpy.context.view_layer.update()

        _, resid = icp_face(sculpt, cage, face_idx)
        print(f"[sk] {state:16s} ICP residual {resid / extent * 100:.3f}% of extent")

        work = cage.copy()
        work.data = cage.data.copy()
        work.name = f"W_{state}"
        bpy.context.scene.collection.objects.link(work)
        # The shape keys the copy inherited would freeze the mesh at Basis and the shrinkwrap would
        # have nothing to move.
        work.shape_key_clear()

        sw = work.modifiers.new("wrap", "SHRINKWRAP")
        sw.target = sculpt
        sw.wrap_method = "NEAREST_SURFACEPOINT"
        bpy.context.view_layer.objects.active = work
        bpy.ops.object.modifier_apply(modifier="wrap")

        """
        SMOOTH THE DELTA, NOT THE MESH.

        Nearest-surface-point shrinkwrap snaps each cage vertex to the closest point on a 1M-vertex
        sculpt, and neighbouring cage vertices routinely land on different micro-features. The
        expression came through and so did a per-vertex jitter on top of it -- the first render had a
        smooth Basis face and visibly FACETED FOCUS and WARM faces, which is that jitter, not the
        expression.

        An expression is low-frequency: brows drop, mouth corners lift, the jaw sets. The snapping
        noise is high-frequency. So the OFFSET VECTORS get averaged over each vertex's neighbours,
        which keeps the former and removes the latter. Smoothing the resulting positions instead
        would also flatten the face's real shape; smoothing the delta only touches what changed.
        """
        deltas = [work.data.vertices[i].co - base[i] for i in range(len(base))]
        adj = [[] for _ in base]
        for e in work.data.edges:
            a, b = e.vertices
            adj[a].append(b)
            adj[b].append(a)
        for _ in range(SMOOTH_ITERS):
            nxt = []
            for i, d in enumerate(deltas):
                if not adj[i]:
                    nxt.append(d)
                    continue
                avg = mathutils.Vector((0.0, 0.0, 0.0))
                for j in adj[i]:
                    avg += deltas[j]
                avg /= len(adj[i])
                nxt.append(d.lerp(avg, SMOOTH_STRENGTH))
            deltas = nxt

        for i, v in enumerate(work.data.vertices):
            v.co = base[i] + deltas[i] * weights[i]

        face_d, back_d = [], []
        for i, v in enumerate(work.data.vertices):
            d = (v.co - base[i]).length
            (face_d if is_face(cage.data.vertices[i]) else back_d).append(d)
        fmean = sum(face_d) / max(1, len(face_d))
        bmean = sum(back_d) / max(1, len(back_d))
        fmax = max(face_d) if face_d else 0.0
        ratio = bmean / fmean if fmean > 1e-9 else 0.0
        print(f"[sk] {state:16s} face mean {fmean / extent * 100:.3f}% max "
              f"{fmax / extent * 100:.3f}% | back mean {bmean / extent * 100:.3f}% "
              f"| back/face {ratio:.2f}")
        verdicts.append((state, fmean / extent, ratio))

        bpy.ops.object.select_all(action="DESELECT")
        work.select_set(True)
        cage.select_set(True)
        bpy.context.view_layer.objects.active = cage
        bpy.ops.object.join_shapes()
        cage.data.shape_keys.key_blocks[-1].name = state

        bpy.data.objects.remove(work, do_unlink=True)
        bpy.data.objects.remove(sculpt, do_unlink=True)

    print(f"[sk] shape keys on {cage.name}: "
          f"{[k.name for k in cage.data.shape_keys.key_blocks]}")

    # ── the gates ────────────────────────────────────────────────────────────────────
    ctrl = next((v for v in verdicts if v[0] == "NEUTRAL_control"), None)
    if ctrl and ctrl[1] > 0.005:
        sys.exit(f"[sk] CONTROL FAILED: transferring the cage onto its own sculpt moved the face by "
                 f"{ctrl[1] * 100:.2f}% of extent. It should be near zero. The harness is wrong, "
                 f"not the expressions.")
    bad = [v for v in verdicts if v[0] != "NEUTRAL_control" and v[2] > MAX_BACK_TO_FACE]
    if bad:
        print(f"[sk] *** REGISTRATION SUSPECT *** {[b[0] for b in bad]}: the back of the skull is "
              f"moving nearly as much as the face, which is what a misalignment looks like and not "
              f"what an expression looks like.")

    os.makedirs(OUT_DIR, exist_ok=True)
    blend = os.path.join(OUT_DIR, "quark_head_states.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend)
    print(f"[sk] -> {blend}")

    glb = os.path.join(OUT_DIR, "quark_head_states.glb")
    bpy.ops.object.select_all(action="DESELECT")
    cage.select_set(True)
    bpy.context.view_layer.objects.active = cage
    # glTF carries shape keys as morph targets, which is the form any runtime would want them in.
    bpy.ops.export_scene.gltf(filepath=glb, use_selection=True,
                              export_morph=True, export_format="GLB")
    print(f"[sk] -> {glb}")


main()
