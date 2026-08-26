"""
Report what is actually inside a 3D asset, before anyone builds on it.

    blender -b -P comfy/inspect_asset.py -- <file.glb|file.fbx> [out_preview.png]

WHY THIS IS ITS OWN SCRIPT. "I exported a retopology, will it come in handy" is a question with five
independent answers -- topology, density, UVs, rig, and whether it is even the right character -- and
every one of them is invisible in a file listing. This project's standing rule is to check rather than
eyeball, and a mesh is the easiest thing in the world to be wrong about at a glance: a triangulated
export and a clean quad cage look identical in a viewport screenshot.

Quad fraction is the headline number. Auto-retopology tools (QuadriFlow, InstantMeshes, ZRemesher)
produce all-quad or near-all-quad cages; a marketplace export or a triangulated GLB does not, and
that decides whether the asset is a base to build on or a result to look at.
"""
import os
import sys

import bpy

_args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
if not _args:
    sys.exit("usage: blender -b -P inspect_asset.py -- <file> [preview.png]")
PATH = _args[0]
PREVIEW = _args[1] if len(_args) > 1 else None


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    ext = os.path.splitext(PATH)[1].lower()
    if ext == ".glb" or ext == ".gltf":
        bpy.ops.import_scene.gltf(filepath=PATH)
    elif ext == ".fbx":
        bpy.ops.import_scene.fbx(filepath=PATH)
    else:
        sys.exit(f"unsupported: {ext}")

    objs = list(bpy.context.scene.objects)
    meshes = [o for o in objs if o.type == "MESH"]
    arms = [o for o in objs if o.type == "ARMATURE"]

    print(f"[asset] {os.path.basename(PATH)}")
    print(f"[asset] objects {len(objs)}  meshes {len(meshes)}  armatures {len(arms)}")

    tris = quads = ngons = 0
    verts = 0
    uv_layers = set()
    materials = set()
    shape_keys = 0
    vgroups = set()
    for o in meshes:
        verts += len(o.data.vertices)
        for p in o.data.polygons:
            n = len(p.vertices)
            if n == 3:
                tris += 1
            elif n == 4:
                quads += 1
            else:
                ngons += 1
        uv_layers.update(l.name for l in o.data.uv_layers)
        materials.update(m.name for m in o.data.materials if m)
        if o.data.shape_keys:
            shape_keys += len(o.data.shape_keys.key_blocks)
        vgroups.update(g.name for g in o.vertex_groups)

    faces = tris + quads + ngons
    pct = (100.0 * quads / faces) if faces else 0.0
    print(f"[asset] verts {verts}  faces {faces}  "
          f"quads {quads} ({pct:.1f}%)  tris {tris}  ngons {ngons}")
    print(f"[asset] UV layers {sorted(uv_layers) or 'NONE'}")
    print(f"[asset] materials {sorted(materials) or 'NONE'}")
    print(f"[asset] shape keys {shape_keys}  vertex groups {len(vgroups)}")
    if arms:
        for a in arms:
            bones = [b.name for b in a.data.bones]
            print(f"[asset] armature '{a.name}': {len(bones)} bones")
            print(f"[asset]   first 24: {bones[:24]}")
    else:
        print("[asset] armature: NONE -- not rigged")

    # Real-world size, reported against the sheet's stated 167 cm so proportions can be checked
    # rather than admired. Same reasoning as pilot_render_front.py.
    import mathutils
    lo = mathutils.Vector((1e9, 1e9, 1e9))
    hi = mathutils.Vector((-1e9, -1e9, -1e9))
    for o in meshes:
        for c in o.bound_box:
            w = o.matrix_world @ mathutils.Vector(c)
            lo = mathutils.Vector((min(lo[i], w[i]) for i in range(3)))
            hi = mathutils.Vector((max(hi[i], w[i]) for i in range(3)))
    size = hi - lo
    tallest = max(range(3), key=lambda i: size[i])
    k = 167.0 / size[tallest] if size[tallest] else 1.0
    print(f"[asset] bbox {size[0]:.3f} x {size[1]:.3f} x {size[2]:.3f} "
          f"(tallest {'XYZ'[tallest]}) -> at 167 cm tall: "
          f"{size[0] * k:.1f} x {size[1] * k:.1f} x {size[2] * k:.1f} cm")

    if PREVIEW:
        centre = (hi + lo) / 2.0
        cam_data = bpy.data.cameras.new("cam")
        cam_data.type = "ORTHO"
        cam_data.ortho_scale = size[tallest] * 1.1
        cam = bpy.data.objects.new("cam", cam_data)
        bpy.context.scene.collection.objects.link(cam)
        bpy.context.scene.camera = cam
        # Assume the tallest axis is up and look along the shallowest horizontal one.
        horiz = [i for i in range(3) if i != tallest]
        depth = min(horiz, key=lambda i: size[i])
        offs = [0.0, 0.0, 0.0]
        offs[depth] = -(size[depth] * 6.0 + 2.0)
        cam.location = centre + mathutils.Vector(offs)
        cam.rotation_euler = (1.5707963, 0.0, 0.0) if tallest == 2 else (0.0, 0.0, 0.0)
        if tallest == 1:
            cam.rotation_euler = (0.0, 0.0, 0.0)

        light = bpy.data.lights.new("key", type="AREA")
        light.energy = 900.0
        light.size = 5.0
        lo_ = bpy.data.objects.new("key", light)
        lo_.parent = cam
        lo_.location = mathutils.Vector((-2.0, 1.0, 2.0))
        lo_.rotation_euler = (0.6, 0.0, -0.4)
        bpy.context.scene.collection.objects.link(lo_)

        sc = bpy.context.scene
        sc.render.engine = "BLENDER_EEVEE"
        sc.render.resolution_x, sc.render.resolution_y = 700, 1100
        sc.render.film_transparent = True
        sc.render.image_settings.file_format = "PNG"
        sc.render.image_settings.color_mode = "RGBA"
        sc.render.filepath = PREVIEW
        os.makedirs(os.path.dirname(PREVIEW), exist_ok=True)
        bpy.ops.render.render(write_still=True)
        print(f"[asset] preview -> {PREVIEW}")


main()
