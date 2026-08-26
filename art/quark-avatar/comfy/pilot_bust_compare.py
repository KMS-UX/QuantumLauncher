"""
Render the head mesh at the shipping PLATE_BUST framing, for the comparison that decides Use A.

    "C:/Program Files/Blender Foundation/Blender 5.2/blender.exe" -b -P comfy/pilot_bust_compare.py

WHY THIS AND NOT THE FOUR-VIEW SHEET. Every comparison so far has been unfair in the mesh's favour or
against it: a full-body clay next to a three-quarter-crop plate says nothing about whether the
geometry is HERS at the size and framing the app actually draws. `quark_state_idle.png` is 779x956 --
exactly the shared crop box `(121, 40, 900, 996)` the whole bust set is keyed to. So the mesh is
rendered into that same canvas, subject filling it the same way, and the two are put side by side and
overlaid.

The overlay is the point. A side-by-side lets the eye forgive a jaw that sits 20px low; a 50% blend
does not, and misregistration of the eye line, the jaw and the shoulder slope is exactly what would
make this mesh useless as a conditioning source. Use A stands or falls on whether the geometry lands
where the painted face already is.

ORTHOGRAPHIC AND FILL-FRAMED, deliberately. The plate is a keyed crop with the subject running to all
four edges, so matching it means framing the mesh the same way rather than centring it in air.
"""
import os
import sys

import bpy
import mathutils

HERE = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
# Optional args after `--`: <glb> <out.png>. Defaults keep the original single-asset behaviour, so
# the state driver and a bare run share one script instead of two that drift apart.
_args = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
GLB = _args[0] if len(_args) > 0 else os.path.join(HERE, "export", "quark_head_sn512.glb")
OUT = _args[1] if len(_args) > 1 else os.path.join(HERE, "renders", "pilot", "bust_clay.png")

# The shared bust crop box, straight off the shipping plate.
RES_X, RES_Y = 779, 956


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=GLB)

    meshes = [o for o in bpy.context.scene.objects if o.type == "MESH"]
    if not meshes:
        sys.exit("no mesh in the GLB")

    def bounds():
        lo = mathutils.Vector((1e9, 1e9, 1e9))
        hi = mathutils.Vector((-1e9, -1e9, -1e9))
        for o in meshes:
            for c in o.bound_box:
                w = o.matrix_world @ mathutils.Vector(c)
                lo = mathutils.Vector((min(lo[i], w[i]) for i in range(3)))
                hi = mathutils.Vector((max(hi[i], w[i]) for i in range(3)))
        return lo, hi

    # Bake the transform down, same reason as pilot_render_front.py: the GLB imports parented and
    # assigning matrix_world on a child back-solves against the parent inverse.
    lo, hi = bounds()
    size = hi - lo
    tallest = max(range(3), key=lambda i: size[i])
    rot = mathutils.Matrix.Rotation(-1.5707963 if tallest == 1 else 1.5707963, 4,
                                    "X" if tallest == 1 else "Y")
    for o in meshes:
        o.data.transform(rot @ o.matrix_world if tallest != 2 else o.matrix_world)
        o.matrix_world = mathutils.Matrix.Identity(4)
    bpy.context.view_layer.update()

    lo, hi = bounds()
    size = hi - lo
    centre = (hi + lo) / 2.0
    print(f"[bust] verts {sum(len(o.data.vertices) for o in meshes)}  "
          f"bbox {size[0]:.3f} x {size[1]:.3f} x {size[2]:.3f}")

    clay = bpy.data.materials.new("clay")
    clay.use_nodes = True
    bsdf = clay.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Base Color"].default_value = (0.62, 0.62, 0.63, 1.0)
    bsdf.inputs["Roughness"].default_value = 0.55
    for o in meshes:
        o.data.materials.clear()
        o.data.materials.append(clay)

    cam_data = bpy.data.cameras.new("cam")
    cam_data.type = "ORTHO"
    # Fill the 779x956 frame: fit whichever of width/height is the binding constraint, no margin.
    # Blender's ortho_scale applies to the LARGER sensor dimension, which here is height.
    cam_data.ortho_scale = max(size[2], size[0] * RES_Y / RES_X)
    cam = bpy.data.objects.new("cam", cam_data)
    bpy.context.scene.collection.objects.link(cam)
    bpy.context.scene.camera = cam
    cam.location = centre + mathutils.Vector((0.0, -size[1] * 4.0 - 2.0, 0.0))
    cam.rotation_euler = (1.5707963, 0.0, 0.0)

    for name, energy, loc, rot_e in (
        ("key", 900.0, (-1.5, -3.0, 2.0), (0.9, 0.0, -0.5)),
        ("fill", 300.0, (2.5, -2.5, 0.4), (1.4, 0.0, 0.9)),
    ):
        light = bpy.data.lights.new(name, type="AREA")
        light.energy = energy
        light.size = 4.0
        obj = bpy.data.objects.new(name, light)
        obj.location = centre + mathutils.Vector(loc)
        obj.rotation_euler = rot_e
        obj.parent = cam
        bpy.context.scene.collection.objects.link(obj)

    scene = bpy.context.scene
    scene.render.engine = "BLENDER_EEVEE"
    scene.render.resolution_x = RES_X
    scene.render.resolution_y = RES_Y
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.render.filepath = OUT
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    bpy.ops.render.render(write_still=True)
    print(f"[bust] wrote {OUT}")


main()
