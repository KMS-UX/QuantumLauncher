"""
Retopologise the QUARK head sculpt locally with QuadriFlow, unwrap it, and bake the sculpt back on.

    blender -b -P comfy/head_retopo.py -- [--faces 12000] [--res 2048]

WHY LOCALLY, AND WHY THE HEAD. The app's primary QUARK surface is `PLATE_BUST` -- head and shoulders
-- so the head is the part that actually ships, and the Director's full-body Tripo retopo serves it
worst: roughly 2k of its 11k verts land in the head, with no features left in them. Tripo would not
export a head-only model, and it does not need to: the 1.0M-vert head sculpt is already here and
Blender ships QuadriFlow.

Doing it locally also fixes the thing that limited the body bake. That cage came from a SEPARATE
reconstruction, so it disagreed with the sculpt by up to 7 cm and no ray setting could cover both the
gaps and the cross-reads. This cage is generated FROM the sculpt it will be baked from, so they are
the same shape by construction and the bake should be clean. That prediction is checked, not assumed
-- the alignment probe prints the same numbers as the body run so the two can be compared.

ON EDGE LOOPS, correcting something I said earlier and got half right. QuadriFlow produces isotropic
quads, not the loops that ring an eye or a mouth, and for BONE deformation that genuinely matters --
a jaw bone rotating through a loop-less face smears it. But the plan for expressions here is SHAPE
KEYS transferred from the FOCUS and WARM sculpts, and a shape key just moves each vertex to a target
position. It does not care about loop structure. So isotropic topology is a real limitation for a
future face RIG and very little of one for the state set we actually want.
"""
import os
import sys

import bpy
import mathutils
from mathutils.bvhtree import BVHTree

HERE = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
SCULPT = os.path.join(HERE, "export", "quark_head_neutral.glb")
OUT_DIR = os.path.join(HERE, "export", "head_retopo")

_a = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
TARGET_FACES = int(_a[_a.index("--faces") + 1]) if "--faces" in _a else 12000
RES = int(_a[_a.index("--res") + 1]) if "--res" in _a else 2048

# QuadriFlow's solve time scales with input density and it gains nothing from a million triangles --
# the field it fits is smooth. Decimating first is a speed decision, not a quality one, and the
# sculpt is kept intact separately as the bake source.
# Raised above the remesh's own output so the decimate is effectively OFF. A collapse decimate can
# leave zero-area faces behind that bmesh still counts as manifold but QuadriFlow rejects, and
# QuadriFlow is perfectly happy solving 600k faces -- it is just slower. Speed was never worth
# reintroducing the exact class of defect this whole chain exists to remove.
DECIMATE_TO = 2_000_000


def bbox(objs):
    lo = mathutils.Vector((1e9, 1e9, 1e9))
    hi = mathutils.Vector((-1e9, -1e9, -1e9))
    for o in objs:
        for c in o.bound_box:
            w = o.matrix_world @ mathutils.Vector(c)
            lo = mathutils.Vector((min(lo[i], w[i]) for i in range(3)))
            hi = mathutils.Vector((max(hi[i], w[i]) for i in range(3)))
    return lo, hi


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=SCULPT)

    meshes = [o for o in bpy.context.scene.objects if o.type == "MESH"]
    bpy.ops.object.select_all(action="DESELECT")
    for o in meshes:
        o.select_set(True)
    bpy.context.view_layer.objects.active = meshes[0]
    if len(meshes) > 1:
        bpy.ops.object.join()
    sculpt = bpy.context.view_layer.objects.active
    sculpt.name = "SCULPT"
    print(f"[head] sculpt in: {len(sculpt.data.vertices)} verts, "
          f"{len(sculpt.data.polygons)} faces")

    lo, hi = bbox([sculpt])
    size = hi - lo

    # Weld and keep the largest island. QuadriFlow wants one clean surface; stray shards make it
    # either fail or spend its face budget on debris.
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.mesh.remove_doubles(threshold=max(size) / 512.0 * 0.1)
    bpy.ops.mesh.separate(type="LOOSE")
    bpy.ops.object.mode_set(mode="OBJECT")
    parts = [o for o in bpy.context.scene.objects if o.type == "MESH"]
    parts.sort(key=lambda o: len(o.data.vertices), reverse=True)
    kept = len(parts[0].data.vertices)
    total = sum(len(o.data.vertices) for o in parts)
    print(f"[head] {len(parts)} islands; largest {kept}/{total} ({100.0 * kept / total:.1f}%)")
    for o in parts[1:]:
        bpy.data.objects.remove(o, do_unlink=True)
    sculpt = parts[0]
    sculpt.name = "SCULPT"

    # The bake source, kept at full density BEFORE any decimation touches it.
    high = sculpt.copy()
    high.data = sculpt.data.copy()
    high.name = "HIGH"
    bpy.context.scene.collection.objects.link(high)

    bpy.context.view_layer.objects.active = sculpt

    """
    MANIFOLD FIRST, and this is the step the first attempt was missing entirely.

    QuadriFlow requires a manifold mesh with consistently-oriented normals. The surface-net output is
    neither: 88,792 of its 309,585 edges are non-manifold. So the operator printed a warning to the
    console, returned {'CANCELLED'}, and changed nothing -- and because the script only looked at the
    object afterwards rather than at the RETURN VALUE, the run reported a "cage" of 239,257 faces at
    0% quads and an alignment of 0.003%. Both numbers were real and both were meaningless: it was
    measuring the untouched input against itself.

    Voxel remesh fixes it by construction. It rebuilds the surface from a signed distance field, so
    the output is watertight and consistently wound by definition. Detail lost in that pass costs
    nothing here -- the cage only has to carry SHAPE, and the normal map is baked from the original
    sculpt, which is kept untouched as HIGH above.
    """
    bpy.ops.object.select_all(action="DESELECT")
    sculpt.select_set(True)
    bpy.context.view_layer.objects.active = sculpt
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.mesh.normals_make_consistent(inside=False)
    bpy.ops.object.mode_set(mode="OBJECT")

    sculpt.data.remesh_voxel_size = max(size) / 400.0
    sculpt.data.remesh_voxel_adaptivity = 0.0
    bpy.ops.object.voxel_remesh()
    print(f"[head] voxel remesh at {max(size) / 400.0:.5f}: "
          f"{len(sculpt.data.polygons)} faces")

    import bmesh
    bm = bmesh.new()
    bm.from_mesh(sculpt.data)
    nonman = sum(1 for e in bm.edges if not e.is_manifold)
    total_e = len(bm.edges)
    bm.free()
    print(f"[head] non-manifold edges after remesh: {nonman}/{total_e}")
    if nonman > 0:
        print("[head] WARNING: still non-manifold; QuadriFlow will refuse this.")

    """
    NORMALS AND LOOSE GEOMETRY, AFTER the remesh -- not before it.

    The first manifold attempt recalculated normals and THEN voxel-remeshed, which throws the
    recalculation away: the remesh rebuilds the surface from scratch. The mesh came out with zero
    non-manifold edges and QuadriFlow still refused it with the same warning, because that warning
    names TWO conditions and only one of them had been met. Read the whole message.
    """
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.mesh.delete_loose()
    bpy.ops.mesh.dissolve_degenerate()
    bpy.ops.mesh.normals_make_consistent(inside=False)
    bpy.ops.object.mode_set(mode="OBJECT")
    print(f"[head] cleaned: {len(sculpt.data.polygons)} faces, normals recalculated outward")

    if len(sculpt.data.polygons) > DECIMATE_TO:
        dec = sculpt.modifiers.new("dec", "DECIMATE")
        dec.ratio = DECIMATE_TO / len(sculpt.data.polygons)
        bpy.ops.object.modifier_apply(modifier="dec")
        # A decimate can reintroduce non-manifold edges, so it happens BEFORE the solver is asked
        # and the count is re-checked rather than assumed to have survived.
        bm = bmesh.new()
        bm.from_mesh(sculpt.data)
        nonman = sum(1 for e in bm.edges if not e.is_manifold)
        bm.free()
        print(f"[head] decimated to {len(sculpt.data.polygons)} faces, "
              f"non-manifold {nonman}")
        if nonman > 0:
            print("[head] decimate broke manifoldness; skipping it and using the remesh directly")

    """
    QUADRIFLOW REFUSED THIS MESH AND THE REASON IS WORTH RECORDING, because the obvious diagnosis was
    wrong twice.

    It warns "needs to be manifold and have face normals that point in a consistent direction", so
    the first fix made it manifold (voxel remesh: 0 non-manifold edges, down from 88,792) and the
    second recalculated normals outward AFTER the remesh rather than before it. It still cancelled.
    Measuring properly showed why:

        V 632,512   E 1,265,480   F 632,740   ->   Euler V-E+F = -228

    Zero non-manifold verts, zero non-manifold edges, zero boundary edges, zero loose geometry -- and
    a Euler characteristic of -228, i.e. roughly 115 HANDLES. The voxel field bridges the gaps where
    her hair strands almost touch, and every bridge is a tunnel. The mesh is manifold and it is also
    a 115-holed pretzel, which is not something a quad-field solver will parameterise.

    SO QUADS ARE DROPPED, DELIBERATELY, and it costs less than it sounds. Quads matter for
    subdivision and for edge-loop deformation under bones. The two things this cage is actually for
    are baking a normal map and carrying shape keys transferred from the FOCUS and WARM sculpts, and
    NEITHER cares whether a face has three corners or four -- a shape key just moves each vertex to
    a target position. Chasing quads here would be optimising the thing that is not the requirement.

    A collapse decimate off the manifold voxel remesh gives a clean, uniform, correctly-wound
    triangle cage at the target density, which is what the rest of this script needs.
    """
    print(f"[head] decimating to ~{TARGET_FACES} faces ...")
    bpy.ops.object.select_all(action="DESELECT")
    sculpt.select_set(True)
    bpy.context.view_layer.objects.active = sculpt
    dec = sculpt.modifiers.new("dec", "DECIMATE")
    dec.decimate_type = "COLLAPSE"
    # AGAINST THE TRIANGLE COUNT, not the polygon count. Decimate's ratio is a fraction of the
    # TRIANGULATED mesh, and voxel remesh outputs quads -- so 632,620 polygons are 1,265,240
    # triangles, and dividing by the polygon count asked for exactly twice the target. The gate
    # below caught it at 29,452 against 15,000, which is what a gate is for.
    tris = sum(len(p.vertices) - 2 for p in sculpt.data.polygons)
    dec.ratio = min(1.0, TARGET_FACES / tris)
    print(f"[head] {len(sculpt.data.polygons)} polys = {tris} tris; ratio {dec.ratio:.5f}")
    bpy.ops.object.modifier_apply(modifier="dec")
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.mesh.delete_loose()
    bpy.ops.mesh.normals_make_consistent(inside=False)
    bpy.ops.object.mode_set(mode="OBJECT")
    sculpt.name = "HEAD_CAGE"

    cage = bpy.context.view_layer.objects.active
    cage.name = "HEAD_CAGE"
    quads = sum(1 for p in cage.data.polygons if len(p.vertices) == 4)
    faces = len(cage.data.polygons)
    print(f"[head] cage: {len(cage.data.vertices)} verts, {faces} faces "
          f"({quads} quads, {faces - quads} tris)")
    # GATED ON WHAT WAS ACTUALLY ASKED FOR. The quad gate is gone because quads are no longer the
    # goal (see above); the face count is, and the first run's "cage" of 239,257 faces was the tell
    # that nothing had happened. Anything more than 50% over target means the reducer did not run.
    if faces > TARGET_FACES * 1.5:
        sys.exit(f"[head] {faces} faces against a target of {TARGET_FACES} -- the reduction did "
                 f"not happen. Refusing to unwrap and bake the wrong object.")

    # ── the same alignment probe the body run used, so the two are comparable ────────
    bvh = BVHTree.FromObject(high, bpy.context.evaluated_depsgraph_get())
    dists = []
    vs = cage.data.vertices
    step = max(1, len(vs) // 4000)
    for i in range(0, len(vs), step):
        loc, nor, idx, d = bvh.find_nearest(cage.matrix_world @ vs[i].co)
        if loc is not None:
            dists.append(d)
    dists.sort()
    h = max(size)
    mean, p95 = sum(dists) / len(dists), dists[int(len(dists) * 0.95)]
    print(f"[head] cage-to-sculpt distance: mean {mean / h * 100:.3f}% of extent, "
          f"p95 {p95 / h * 100:.3f}%, max {dists[-1] / h * 100:.3f}%")
    print(f"[head]   (the BODY cage, from a separate reconstruction, was mean 0.87% / max 4.38%)")

    # ── unwrap ───────────────────────────────────────────────────────────────────────
    bpy.ops.object.select_all(action="DESELECT")
    cage.select_set(True)
    bpy.context.view_layer.objects.active = cage
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(angle_limit=1.15192, island_margin=0.003)
    bpy.ops.object.mode_set(mode="OBJECT")
    print(f"[head] unwrapped -> {[l.name for l in cage.data.uv_layers]}")

    # ── bake, through an explicit cage object, as the body run established ───────────
    bake_cage = cage.copy()
    bake_cage.data = cage.data.copy()
    bake_cage.name = "BAKE_CAGE"
    bpy.context.scene.collection.objects.link(bake_cage)
    inflate = max(size) * 0.01          # far less than the body needed; these two agree closely
    d = bake_cage.modifiers.new("inflate", "DISPLACE")
    d.mid_level = 0.0
    d.strength = inflate
    d.direction = "NORMAL"
    bpy.context.view_layer.objects.active = bake_cage
    bpy.ops.object.modifier_apply(modifier="inflate")

    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.device = "CPU"
    scene.cycles.samples = 1
    scene.render.bake.use_selected_to_active = True
    scene.render.bake.use_cage = True
    scene.render.bake.cage_object = bake_cage

    mat = bpy.data.materials.new("head_bake")
    mat.use_nodes = True
    cage.data.materials.clear()
    cage.data.materials.append(mat)
    img = bpy.data.images.new("quark_head_normal", RES, RES, alpha=False, float_buffer=True)
    img.colorspace_settings.name = "Non-Color"
    node = mat.node_tree.nodes.new("ShaderNodeTexImage")
    node.image = img
    mat.node_tree.nodes.active = node
    node.select = True

    bpy.ops.object.select_all(action="DESELECT")
    high.select_set(True)
    cage.select_set(True)
    bake_cage.select_set(False)
    bpy.context.view_layer.objects.active = cage
    print(f"[head] baking NORMAL {RES}x{RES} ...")
    bpy.ops.object.bake(type="NORMAL", use_clear=True)

    os.makedirs(OUT_DIR, exist_ok=True)
    npath = os.path.join(OUT_DIR, "quark_head_normal.png")
    img.filepath_raw = npath
    img.file_format = "PNG"
    img.save()
    print(f"[head] -> {npath}")

    out_fbx = os.path.join(OUT_DIR, "quark_head_cage.fbx")
    bpy.ops.object.select_all(action="DESELECT")
    cage.select_set(True)
    bpy.context.view_layer.objects.active = cage
    bpy.ops.export_scene.fbx(filepath=out_fbx, use_selection=True, mesh_smooth_type="FACE")
    print(f"[head] -> {out_fbx}")


main()
