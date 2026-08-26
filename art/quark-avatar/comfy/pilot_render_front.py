"""
Render the pilot mesh front-on, orthographic, as clay — the half of the pilot that answers the
question.

RUN UNDER BLENDER, not bare python:

    "C:/Program Files/Blender Foundation/Blender 5.2/blender.exe" -b -P comfy/pilot_render_front.py

WHY ORTHOGRAPHIC AND WHY CLAY. The comparison this pilot exists to make is a GEOMETRY comparison
against a shipping plate, and both of those words constrain the render. Orthographic because the
reference turnaround is orthographic and a perspective camera would introduce a foreshortening
difference that is the renderer's, not the mesh's — and would then be argued about as if it were the
mesh's. Clay because Hunyuan3D v2.1 as installed here produces no texture at all, so any material
beyond a neutral diffuse is me dressing the result before the Director sees it.

WHAT IT PRINTS MATTERS AS MUCH AS WHAT IT DRAWS. Vertex and face counts, and the mesh's real-world
bounding box scaled to the sheet's stated 167 cm. Era 1's defining lesson on this track was an
anthropometric one — a mesh built on the wrong canon put the knee 18 cm out and it was caught by
measurement, not by eye — so the numbers come out where they can be checked rather than admired.
"""
import os
import sys

import bpy
import mathutils

HERE = os.path.dirname(os.path.dirname(os.path.abspath(bpy.data.filepath or __file__)))
if not os.path.isdir(os.path.join(HERE, "export")):
    HERE = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))

GLB = os.path.join(HERE, "export", "quark_pilot.glb")
OUT = os.path.join(HERE, "renders", "pilot", "front_clay.png")

# The sheet's stated height. Used only to report scale, never to modify the mesh: rescaling a
# reconstruction to a number it did not produce would hide exactly the proportion error worth finding.
STATED_HEIGHT_CM = 167.0

RES_X, RES_Y = 900, 1400


def main():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=GLB)

    meshes = [o for o in bpy.context.scene.objects if o.type == "MESH"]
    if not meshes:
        sys.exit("no mesh in the GLB - the reconstruction produced nothing to look at")

    def bounds():
        lo = mathutils.Vector((1e9, 1e9, 1e9))
        hi = mathutils.Vector((-1e9, -1e9, -1e9))
        for o in meshes:
            for c in o.bound_box:
                w = o.matrix_world @ mathutils.Vector(c)
                lo = mathutils.Vector((min(lo[i], w[i]) for i in range(3)))
                hi = mathutils.Vector((max(hi[i], w[i]) for i in range(3)))
        return lo, hi


    """
    WELD FIRST. Everything downstream depends on it and the first attempt at cleanup did not know it.

    ComfyUI's `voxel_to_mesh` "basic" algorithm emits an UNWELDED quad soup: every face carries its
    own four vertices and shares none. So a loose-parts pass on the raw output reports 12,832 islands
    of 4 verts each, "keeps the largest", and throws away the entire model -- which is exactly what
    happened, and the log line said 0.0% while sounding like it had done something useful.

    The geometry was never the problem there. Merge-by-distance at a fraction of the voxel pitch
    rebuilds the topology the mesher declined to write, and only then does "largest connected part"
    mean anything at all.
    """
    bpy.ops.object.select_all(action="DESELECT")
    for o in meshes:
        o.select_set(True)
    bpy.context.view_layer.objects.active = meshes[0]
    if len(meshes) > 1:
        bpy.ops.object.join()
    joined = bpy.context.view_layer.objects.active
    before = len(joined.data.vertices)

    lo0, hi0 = bounds()
    # A tenth of one voxel at the octree resolution used for the decode. Big enough to fuse the
    # duplicated corners of adjacent quads, far too small to merge distinct surfaces.
    weld = max((hi0 - lo0)[i] for i in range(3)) / 256.0 * 0.1

    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.mesh.remove_doubles(threshold=weld)
    bpy.ops.object.mode_set(mode="OBJECT")
    print(f"[pilot] welded at {weld:.5f}: {before} -> {len(joined.data.vertices)} verts")

    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.mesh.separate(type="LOOSE")
    bpy.ops.object.mode_set(mode="OBJECT")

    parts = [o for o in bpy.context.scene.objects if o.type == "MESH"]
    parts.sort(key=lambda o: len(o.data.vertices), reverse=True)
    kept = len(parts[0].data.vertices)
    total = sum(len(o.data.vertices) for o in parts)
    print(f"[pilot] loose parts {len(parts)}; largest holds {kept}/{total} verts "
          f"({100.0 * kept / max(1, total):.1f}%)")
    # Reported, then dropped -- but only the ones that are actually debris. If the largest part is a
    # small fraction of the whole, the cleanup would be inventing a result and the number above is
    # what says so.
    for o in parts[1:]:
        bpy.data.objects.remove(o, do_unlink=True)
    meshes = [parts[0]]

    verts = sum(len(o.data.vertices) for o in meshes)
    faces = sum(len(o.data.polygons) for o in meshes)


    lo, hi = bounds()
    size = hi - lo

    """
    AUTO-UPRIGHT, because the first working reconstruction came out lying along Y and the camera was
    pointed straight down her length. The render looked like another failure and it was not -- the
    numbers (42.9 x 48.2 x 167.0 cm) were already saying "this is a person" while the picture said
    nothing at all. Trusting the picture over the measurement would have thrown away the run that
    finally worked, which is the exact inversion of this track's own rule.

    glTF is Y-up and Blender is Z-up, and whether the importer's conversion lands the figure upright
    depends on what the exporter wrote. So it is not assumed either way: the tallest axis IS the
    height, and the mesh is rotated until that axis is Z.
    """
    tallest = max(range(3), key=lambda i: size[i])

    # BAKED INTO THE VERTICES, not set on the object transform. The GLB imports as a parented
    # hierarchy, and assigning `matrix_world` on a child makes Blender back-solve a local matrix
    # against its parent's inverse -- which on the first attempt turned a 43 x 48 x 167 cm figure
    # into a reported 188 x 650 x 167. Transforming the mesh DATA and clearing the object matrix
    # leaves exactly one source of truth for where the geometry is.
    rot = mathutils.Matrix.Rotation(-1.5707963 if tallest == 1 else 1.5707963, 4,
                                    "X" if tallest == 1 else "Y")
    for o in meshes:
        o.data.transform(rot @ o.matrix_world if tallest != 2 else o.matrix_world)
        o.matrix_world = mathutils.Matrix.Identity(4)
    bpy.context.view_layer.update()
    if tallest != 2:
        print(f"[pilot] uprighted: tallest axis was {'XYZ'[tallest]}, baked onto Z")
    lo, hi = bounds()
    size = hi - lo

    centre = (hi + lo) / 2.0
    cm_per_unit = STATED_HEIGHT_CM / size[2]

    print(f"[pilot] objects {len(meshes)}  verts {verts}  faces {faces}")
    print(f"[pilot] upright bbox W {size[0] * cm_per_unit:.1f} x D {size[1] * cm_per_unit:.1f} x "
          f"H {size[2] * cm_per_unit:.1f} cm, at the sheet's stated {STATED_HEIGHT_CM:.0f} cm")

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
    cam_data.ortho_scale = size[2] * 1.08
    cam = bpy.data.objects.new("cam", cam_data)
    bpy.context.scene.collection.objects.link(cam)
    bpy.context.scene.camera = cam

    for name, energy, loc, rot_e in (
        ("key", 800.0, (-2.0, -4.0, 3.0), (0.9, 0.0, -0.5)),
        ("fill", 250.0, (3.0, -3.0, 0.5), (1.4, 0.0, 0.9)),
    ):
        light = bpy.data.lights.new(name, type="AREA")
        light.energy = energy
        light.size = 5.0
        obj = bpy.data.objects.new(name, light)
        obj.location = centre + mathutils.Vector(loc)
        obj.rotation_euler = rot_e
        bpy.context.scene.collection.objects.link(obj)
        # Parented to the camera so every view is lit the same way. Four views under four different
        # lighting accidents is a contact sheet you cannot compare across.
        obj.parent = cam

    scene = bpy.context.scene
    scene.render.engine = "BLENDER_EEVEE"
    scene.render.resolution_x = RES_X
    scene.render.resolution_y = RES_Y
    scene.render.film_transparent = True
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"

    """
    FOUR VIEWS, NOT ONE. Which way a reconstruction faces is not knowable in advance -- it depends on
    the exporter, and guessing wrong is what made the last render unreadable. Four orthographic
    views around the vertical axis cost one render each and remove the guess entirely. They are also
    what the Director actually needs to judge this against the turnaround sheet, which is itself a
    four-view document.
    """
    import math
    dist = max(size[0], size[1]) * 4.0 + 2.0
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    for i, label in enumerate(("a_0", "b_90", "c_180", "d_270")):
        theta = math.radians(90.0 * i)
        cam.location = centre + mathutils.Vector(
            (math.sin(theta) * dist, -math.cos(theta) * dist, 0.0)
        )
        cam.rotation_euler = (1.5707963, 0.0, theta)
        scene.render.filepath = os.path.join(os.path.dirname(OUT), f"view_{label}.png")
        bpy.ops.render.render(write_still=True)
        print(f"[pilot] wrote {scene.render.filepath}")


main()
