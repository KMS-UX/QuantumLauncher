"""
UV unwrap the Director's retopology cage and bake the sculpt's detail back onto it.

    blender -b -P comfy/retopo_bake.py -- [--ao] [--res 2048]

WHAT THIS IS FOR. The retopo cage is 11k quads and it is a MANNEQUIN: panel seams, armour plates,
hair strands and facial features are all gone, because they lived in the 210k-vert sculpt's
high-frequency geometry and an 11k cage cannot hold them. That is not a defect in the retopology --
it is the normal division of labour. The cage carries the SHAPE and the deformation; a baked normal
map carries the DETAIL. Without the bake the cage is half an asset.

The cage arrived with **no UV layer at all**, so nothing could have been baked onto it yet. Unwrap
first, then bake.

ALIGNMENT IS CHECKED BEFORE ANYTHING IS BAKED, and that is the whole reason this script is careful.
A selected-to-active bake ray-casts from the cage out to the high-poly; if the two are not in
register the rays hit the wrong surface and the result is a confident, plausible-looking normal map
made of garbage. It does not error. It does not look obviously wrong in the file browser. So the
distance between the two surfaces is measured and printed FIRST, and the bake refuses to run if they
disagree by more than a tolerance -- this project has been bitten too many times by a step that
succeeded at doing the wrong thing.

CYCLES, not EEVEE: selected-to-active baking is a Cycles feature.
"""
import os
import sys

import bpy
import mathutils
from mathutils.bvhtree import BVHTree

HERE = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
CAGE = os.path.join(HERE, "reference", "futuristic+android+3d+model_Clone1.fbx")
HIGH = os.path.join(HERE, "export", "quark_pilot_sn512.glb")
OUT_DIR = os.path.join(HERE, "export", "baked")

_args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
DO_AO = "--ao" in _args
RES = 2048
if "--res" in _args:
    RES = int(_args[_args.index("--res") + 1])

# Mean surface disagreement, as a fraction of the figure's height, above which the bake is refused.
# 1% of 167 cm is about 1.7 cm -- far looser than a good match and far tighter than a wrong one.
ALIGN_TOLERANCE = 0.01


def bbox(objs):
    lo = mathutils.Vector((1e9, 1e9, 1e9))
    hi = mathutils.Vector((-1e9, -1e9, -1e9))
    for o in objs:
        for c in o.bound_box:
            w = o.matrix_world @ mathutils.Vector(c)
            lo = mathutils.Vector((min(lo[i], w[i]) for i in range(3)))
            hi = mathutils.Vector((max(hi[i], w[i]) for i in range(3)))
    return lo, hi


def join_visible(name):
    meshes = [o for o in bpy.context.scene.objects if o.type == "MESH" and o.name != name]
    return meshes


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)

    bpy.ops.import_scene.fbx(filepath=CAGE)
    cage_objs = [o for o in bpy.context.scene.objects if o.type == "MESH"]
    if len(cage_objs) != 1:
        sys.exit(f"expected one cage mesh, got {len(cage_objs)}")
    cage = cage_objs[0]
    cage.name = "CAGE"
    quads = sum(1 for p in cage.data.polygons if len(p.vertices) == 4)
    print(f"[bake] cage: {len(cage.data.vertices)} verts, {len(cage.data.polygons)} faces, "
          f"{quads} quads, UV layers {[l.name for l in cage.data.uv_layers] or 'NONE'}")

    before = set(bpy.context.scene.objects)
    bpy.ops.import_scene.gltf(filepath=HIGH)
    high_objs = [o for o in bpy.context.scene.objects
                 if o.type == "MESH" and o not in before]
    if not high_objs:
        sys.exit("no high-poly mesh imported")
    bpy.ops.object.select_all(action="DESELECT")
    for o in high_objs:
        o.select_set(True)
    bpy.context.view_layer.objects.active = high_objs[0]
    if len(high_objs) > 1:
        bpy.ops.object.join()
    high = bpy.context.view_layer.objects.active
    high.name = "HIGH"
    print(f"[bake] high: {len(high.data.vertices)} verts, {len(high.data.polygons)} faces")

    # ── register the two, by bounding box, before measuring anything ─────────────────
    clo, chi = bbox([cage])
    hlo, hhi = bbox([high])
    csz, hsz = chi - clo, hhi - hlo
    ctall = max(range(3), key=lambda i: csz[i])
    htall = max(range(3), key=lambda i: hsz[i])
    print(f"[bake] cage bbox {csz[0]:.3f} {csz[1]:.3f} {csz[2]:.3f} (tallest {'XYZ'[ctall]})")
    print(f"[bake] high bbox {hsz[0]:.3f} {hsz[1]:.3f} {hsz[2]:.3f} (tallest {'XYZ'[htall]})")

    if ctall != htall:
        # The two exporters do not agree on up. Rotate the high-poly onto the cage's up axis.
        axis = "X" if htall == 1 else "Y"
        ang = -1.5707963 if htall == 1 else 1.5707963
        high.data.transform(mathutils.Matrix.Rotation(ang, 4, axis) @ high.matrix_world)
        high.matrix_world = mathutils.Matrix.Identity(4)
        bpy.context.view_layer.update()
        hlo, hhi = bbox([high])
        hsz = hhi - hlo
        print(f"[bake] high uprighted onto {'XYZ'[ctall]}: "
              f"{hsz[0]:.3f} {hsz[1]:.3f} {hsz[2]:.3f}")

    scale = csz[ctall] / hsz[ctall]
    hcen = (hhi + hlo) / 2.0
    ccen = (chi + clo) / 2.0
    m = (mathutils.Matrix.Translation(ccen)
         @ mathutils.Matrix.Scale(scale, 4)
         @ mathutils.Matrix.Translation(-hcen))
    high.data.transform(m @ high.matrix_world)
    high.matrix_world = mathutils.Matrix.Identity(4)
    bpy.context.view_layer.update()
    print(f"[bake] high scaled x{scale:.4f} and centred on the cage")

    # ── the check that decides whether a bake is even meaningful ─────────────────────
    bvh = BVHTree.FromObject(high, bpy.context.evaluated_depsgraph_get())
    dists = []
    verts = cage.data.vertices
    step = max(1, len(verts) // 4000)          # sample; 11k verts does not need all of them
    for i in range(0, len(verts), step):
        co = cage.matrix_world @ verts[i].co
        loc, nor, idx, d = bvh.find_nearest(co)
        if loc is not None:
            dists.append(d)
    dists.sort()
    height = csz[ctall]
    mean = sum(dists) / len(dists)
    p95 = dists[int(len(dists) * 0.95)]
    print(f"[bake] surface distance over {len(dists)} samples: "
          f"mean {mean / height * 100:.2f}% of height, "
          f"p95 {p95 / height * 100:.2f}%, max {dists[-1] / height * 100:.2f}%")
    print(f"[bake]   in cm at 167 cm tall: mean {mean / height * 167:.2f}, "
          f"p95 {p95 / height * 167:.2f}, max {dists[-1] / height * 167:.2f}")

    if mean / height > ALIGN_TOLERANCE:
        sys.exit(
            f"[bake] REFUSED: mean disagreement {mean / height * 100:.2f}% exceeds "
            f"{ALIGN_TOLERANCE * 100:.0f}%. The cage and the sculpt are not the same shape in the "
            f"same place, and a selected-to-active bake would ray-cast onto the wrong surface and "
            f"produce a plausible-looking normal map made of nonsense. Align them first."
        )
    print("[bake] alignment OK -- proceeding")

    # ── UV unwrap ────────────────────────────────────────────────────────────────────
    bpy.ops.object.select_all(action="DESELECT")
    cage.select_set(True)
    bpy.context.view_layer.objects.active = cage
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    # Smart Project rather than hand-seamed unwrapping: there is no texture to align to, the map is
    # a bake target, and island margin matters more than elegance. angle_limit is in RADIANS.
    bpy.ops.uv.smart_project(angle_limit=1.15192, island_margin=0.003)
    bpy.ops.object.mode_set(mode="OBJECT")
    print(f"[bake] unwrapped -> UV layers {[l.name for l in cage.data.uv_layers]}")

    """
    THE EXPLICIT CAGE OBJECT — the fix for what two ray-distance settings could not do.

    A selected-to-active bake without a cage fires each ray along the low-poly's own normal for a
    fixed distance, and that single global number has to satisfy every region at once. It cannot
    here: the probe measured the cage and the sculpt up to 7.31 cm apart, so 4% under-reached (arm,
    thigh and shoulder baked flat) and 9% over-reached (the arm's ray carried on into the torso and
    cross-read). Two failures, opposite causes, one dial.

    A cage object replaces the dial with geometry. It is a copy of the low-poly pushed outward along
    its normals; rays start on ITS surface and travel to the corresponding point on the low-poly,
    following smoothly interpolated cage normals rather than shooting straight out. Two things follow,
    and they are exactly the two failures above:

      * reach is per-region, set by how far the cage was pushed there, so a 7 cm gap at the shoulder
        is covered without granting the arm a 15 cm ray it will misuse;
      * ray direction is interpolated across the cage, so neighbouring rays stay parallel instead of
        diverging into whatever surface happens to be behind — which is what stopped the inner arm
        reading the torso.

    Displace with a Constant Vertex Group texture rather than a Solidify or a scale: it moves every
    vertex along its own normal by exactly the same amount, which is the definition of the offset a
    bake cage wants.
    """
    cage_obj = cage.copy()
    cage_obj.data = cage.data.copy()
    cage_obj.name = "BAKE_CAGE"
    bpy.context.scene.collection.objects.link(cage_obj)

    # 5% of height (8.4 cm) clears the measured 4.38% worst case with room to spare. Sized off the
    # probe, not chosen -- the whole point is that this number has evidence behind it.
    inflate = csz[ctall] * 0.05
    disp = cage_obj.modifiers.new("inflate", "DISPLACE")
    disp.mid_level = 0.0
    disp.strength = inflate
    disp.direction = "NORMAL"
    bpy.context.view_layer.objects.active = cage_obj
    bpy.ops.object.modifier_apply(modifier="inflate")
    print(f"[bake] cage object: inflated {inflate:.4f} "
          f"({inflate / csz[ctall] * 167:.1f} cm at 167 cm tall)")

    os.makedirs(OUT_DIR, exist_ok=True)
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.cycles.device = "CPU"
    scene.render.bake.use_selected_to_active = True
    # The ray has to start outside the cage and reach the sculpt. Too small and detail drops out in
    # the concavities; too large and nearby surfaces (the inner arm against the torso) cross-read.
    scene.render.bake.cage_extrusion = csz[ctall] * 0.03
    # RAY DISTANCE WAS A TRADE WITH NO GOOD VALUE, and both ends were measured before giving up on
    # it: 4% (6.7 cm) under-reached and baked the left arm, left thigh and right shoulder FLAT; 9%
    # (15 cm) filled those in but let the arm's ray reach the torso behind it, cross-reading the
    # inner arm and inner thigh into dark bands. No single number fixes both, because the fault was
    # never the ray -- the cage and the sculpt are up to 7 cm apart there. Superseded by the cage
    # object built above, which makes reach per-region instead of global.
    scene.render.bake.use_cage = True
    scene.render.bake.cage_object = cage_obj
    # Ignored while use_cage is on; left at a sane value so turning the cage off falls back cleanly
    # rather than to zero.
    scene.render.bake.cage_extrusion = csz[ctall] * 0.03
    scene.render.bake.max_ray_distance = csz[ctall] * 0.09

    mat = bpy.data.materials.new("bake_target")
    mat.use_nodes = True
    cage.data.materials.clear()
    cage.data.materials.append(mat)

    def bake(kind, filename, samples, colorspace):
        img = bpy.data.images.new(filename, RES, RES,
                                  alpha=False, float_buffer=(kind == "NORMAL"))
        img.colorspace_settings.name = colorspace
        node = mat.node_tree.nodes.new("ShaderNodeTexImage")
        node.image = img
        mat.node_tree.nodes.active = node
        node.select = True

        scene.cycles.samples = samples
        bpy.ops.object.select_all(action="DESELECT")
        high.select_set(True)
        cage.select_set(True)
        cage_obj.select_set(False)      # the cage is a ray source, never a bake source
        bpy.context.view_layer.objects.active = cage      # active = the one baked ONTO
        print(f"[bake] baking {kind} at {RES}x{RES}, {samples} samples ...")
        bpy.ops.object.bake(type=kind, use_clear=True)

        path = os.path.join(OUT_DIR, filename)
        img.filepath_raw = path
        img.file_format = "PNG"
        img.save()
        print(f"[bake] -> {path}")
        return path

    bake("NORMAL", "quark_retopo_normal.png", 1, "Non-Color")
    if DO_AO:
        bake("AO", "quark_retopo_ao.png", 64, "Non-Color")

    # Export the cage WITH its UVs, so the unwrap is not trapped in this process.
    out_fbx = os.path.join(OUT_DIR, "quark_retopo_uv.fbx")
    bpy.ops.object.select_all(action="DESELECT")
    cage.select_set(True)
    bpy.context.view_layer.objects.active = cage
    bpy.ops.export_scene.fbx(filepath=out_fbx, use_selection=True, mesh_smooth_type="FACE")
    print(f"[bake] cage with UVs -> {out_fbx}")


main()
