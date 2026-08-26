"""
Fit a Rigify human metarig to the retopo cage, generate the rig, and bind the mesh.

    blender -b -P comfy/rigify_bind.py -- [--no-generate]

WHAT THIS CAN AND CANNOT DO HEADLESSLY, said up front because the difference matters.

Rigify's metarig is normally fitted BY EYE: you drag each bone head onto the joint it drives, in the
viewport, checking against the silhouette. There is no auto-fit operator, and no script can see
whether an elbow bone landed on the elbow. So this does the part that IS mechanical -- add the
metarig, scale it to the figure, align it, generate, bind with automatic weights -- and then MEASURES
the fit against landmarks it can find in the mesh, and prints the error.

That measurement is the honest half. A rig that binds without error and deforms wrongly is exactly
the silent failure this project keeps meeting; a printed centimetre error at the shoulder and the hip
is something the Director can judge before anyone animates against it.

Landmarks are found from the mesh's own geometry rather than assumed: the widest horizontal slice in
the upper third is the shoulder line, the narrowest in the middle third is the waist, and the lowest
occupied slice is the sole. Crude, but they are real measurements of this mesh rather than numbers
carried over from a different one.

The metarig is scaled UNIFORMLY. QUARK is a normally-proportioned 167 cm human -- that is what the
turnaround sheet's own anthropometrics say and what the reconstruction measured -- so a uniform scale
of Rigify's standard human should land close. Whether it did is what the printout is for.
"""
import os
import sys

import bpy
import mathutils

HERE = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
CAGE = os.path.join(HERE, "export", "baked", "quark_retopo_uv.fbx")
OUT_DIR = os.path.join(HERE, "export", "rigged")

_args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
GENERATE = "--no-generate" not in _args


def bbox(o):
    lo = mathutils.Vector((1e9, 1e9, 1e9))
    hi = mathutils.Vector((-1e9, -1e9, -1e9))
    for c in o.bound_box:
        w = o.matrix_world @ mathutils.Vector(c)
        lo = mathutils.Vector((min(lo[i], w[i]) for i in range(3)))
        hi = mathutils.Vector((max(hi[i], w[i]) for i in range(3)))
    return lo, hi


def slice_width(mesh_obj, z, band):
    """Horizontal extent of the mesh in a thin Z band. The basis of every landmark below.

    WORLD SPACE, not local. The FBX imports with a non-identity object transform, so slicing on
    `v.co.z` sampled empty space above the figure and every band came back empty -- which surfaced
    as an unrelated-looking `min() iterable argument is empty` rather than as "the landmarks are
    wrong". Bounds are measured in world space; the slices have to agree with them.
    """
    m = mesh_obj.matrix_world
    xs = [(m @ v.co).x for v in mesh_obj.data.vertices if abs((m @ v.co).z - z) < band]
    return (max(xs) - min(xs)) if len(xs) > 4 else 0.0


def main():
    if not bpy.ops.preferences.addon_enable(module="rigify"):
        pass
    try:
        bpy.ops.preferences.addon_enable(module="rigify")
    except Exception as e:
        print(f"[rig] rigify enable said: {e}")
    if "rigify" not in bpy.context.preferences.addons:
        sys.exit("[rig] Rigify is not available in this Blender. Enable it and re-run.")
    print("[rig] rigify enabled")

    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.preferences.addon_enable(module="rigify")

    bpy.ops.import_scene.fbx(filepath=CAGE)
    meshes = [o for o in bpy.context.scene.objects if o.type == "MESH"]
    if len(meshes) != 1:
        sys.exit(f"[rig] expected one mesh, got {len(meshes)}")
    body = meshes[0]
    body.name = "QUARK_BODY"
    lo, hi = bbox(body)
    size = hi - lo
    height = size[2]
    cm = 167.0 / height
    print(f"[rig] body: {len(body.data.vertices)} verts, height {height:.4f} "
          f"({height * cm:.1f} cm), UVs {[l.name for l in body.data.uv_layers]}")

    # ── landmarks, measured off this mesh ────────────────────────────────────────────
    band = height * 0.01
    shoulder_z, shoulder_w = max(
        ((lo.z + height * f, slice_width(body, lo.z + height * f, band))
         for f in [0.72 + i * 0.005 for i in range(30)]),
        key=lambda t: t[1])
    waist_candidates = [(lo.z + height * f, slice_width(body, lo.z + height * f, band))
                        for f in [0.55 + i * 0.005 for i in range(24)]]
    waist_candidates = [c for c in waist_candidates if c[1] > 0]
    waist_z, waist_w = min(waist_candidates, key=lambda t: t[1])
    print(f"[rig] shoulder line at {(shoulder_z - lo.z) * cm:.1f} cm, "
          f"width {shoulder_w * cm:.1f} cm")
    print(f"[rig] waist at {(waist_z - lo.z) * cm:.1f} cm, width {waist_w * cm:.1f} cm")

    # ── metarig ──────────────────────────────────────────────────────────────────────
    bpy.ops.object.armature_human_metarig_add()
    meta = bpy.context.view_layer.objects.active
    meta.name = "QUARK_METARIG"
    mlo, mhi = bbox(meta)
    mheight = (mhi - mlo)[2]
    s = height / mheight
    meta.scale = (s, s, s)
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    mlo, mhi = bbox(meta)
    meta.location = mathutils.Vector((
        (hi.x + lo.x) / 2 - (mhi.x + mlo.x) / 2,
        (hi.y + lo.y) / 2 - (mhi.y + mlo.y) / 2,
        lo.z - mlo.z,
    ))
    bpy.ops.object.transform_apply(location=True, rotation=False, scale=False)
    print(f"[rig] metarig scaled x{s:.4f} and stood on the mesh's soles")

    # ── how well did a uniform scale actually fit? ───────────────────────────────────
    bones = meta.data.bones
    def head_z(name):
        b = bones.get(name)
        return (meta.matrix_world @ b.head_local).z if b else None

    for bone, label, target in (("spine.003", "chest/shoulder", shoulder_z),
                                ("spine.001", "waist", waist_z)):
        z = head_z(bone)
        if z is None:
            print(f"[rig] {label}: bone '{bone}' not in metarig")
            continue
        err = (z - target) * cm
        print(f"[rig] {label}: bone at {(z - lo.z) * cm:.1f} cm vs measured "
              f"{(target - lo.z) * cm:.1f} cm  -> error {err:+.1f} cm")

    if not GENERATE:
        print("[rig] --no-generate: stopping before rig generation")
        return

    # ── generate and bind ────────────────────────────────────────────────────────────
    bpy.context.view_layer.objects.active = meta
    bpy.ops.pose.rigify_generate()
    rig = bpy.context.view_layer.objects.active
    rig.name = "QUARK_RIG"
    print(f"[rig] generated '{rig.name}': {len(rig.data.bones)} bones")

    bpy.ops.object.select_all(action="DESELECT")
    body.select_set(True)
    rig.select_set(True)
    bpy.context.view_layer.objects.active = rig
    bpy.ops.object.parent_set(type="ARMATURE_AUTO")
    groups = len(body.vertex_groups)
    print(f"[rig] bound with automatic weights -> {groups} vertex groups on the mesh")

    """
    COUNT THE WEIGHTS, NOT THE GROUPS. The group count is not evidence of anything.

    The first run reported "160 vertex groups" and read like success. It was not: 100% of the 11,036
    vertices carried NO WEIGHT AT ALL and every one of the 160 groups was empty. Blender's automatic
    weighting creates the groups from the deform bones FIRST and then runs bone-heat diffusion; when
    the solve fails it leaves the empty groups behind. So the mesh had a rig, a modifier, a parent
    and a full set of correctly-named groups, and could not deform by a millimetre.

    Bone heat needs each bone to lie INSIDE the mesh volume. A uniformly scaled metarig stood on the
    soles does not put Rigify's default arms inside QUARK's arms, and no landmark check crude enough
    to run headlessly caught it -- the shoulder/waist numbers above looked plausible while the bind
    was failing completely. This count is the check that actually works.
    """
    weighted = sum(1 for v in body.data.vertices
                   if any(g.weight > 0.01 for g in v.groups))
    pct = 100.0 * weighted / max(1, len(body.data.vertices))
    print(f"[rig] weighted vertices: {weighted}/{len(body.data.vertices)} ({pct:.1f}%)")
    if pct < 90.0:
        print("[rig] *** BIND FAILED ***. The groups exist and are empty; the mesh will not deform.")
        print("[rig] Cause is almost always metarig PLACEMENT -- bone heat needs bones inside the")
        print("[rig] mesh volume. The metarig has to be fitted joint by joint in the viewport, which")
        print("[rig] is the one step of Rigify that genuinely cannot be done headlessly.")

    os.makedirs(OUT_DIR, exist_ok=True)
    out = os.path.join(OUT_DIR, "quark_rigged.blend")
    bpy.ops.wm.save_as_mainfile(filepath=out)
    print(f"[rig] -> {out}")

    out_fbx = os.path.join(OUT_DIR, "quark_rigged.fbx")
    bpy.ops.object.select_all(action="DESELECT")
    body.select_set(True)
    rig.select_set(True)
    bpy.context.view_layer.objects.active = rig
    bpy.ops.export_scene.fbx(filepath=out_fbx, use_selection=True,
                             add_leaf_bones=False, bake_anim=False)
    print(f"[rig] -> {out_fbx}")


main()
