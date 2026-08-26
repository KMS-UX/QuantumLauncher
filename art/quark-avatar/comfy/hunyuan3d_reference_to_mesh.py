"""
PILOT (Phase 40) — reconstruct QUARK's geometry from the reference turnaround with Hunyuan3D v2.1.

READ THIS BEFORE RUNNING IT, because what this pilot is FOR is not what it looks like.

It is NOT a revival of Era 1. Era 1 built QUARK as a 3D character to SHIP, lost on craft against the
Director's reference art, and was deleted in Phase 15. Era 2 then closed reconstruction for a reason
that no better reconstructor can touch: the specified presentation is a projection housing, front-on,
static at rest, and "never needs a viewing angle the plate does not already contain". That decision
still stands and this pilot does not reopen it. Nothing here ships. No mesh enters the APK, no 3D
renderer comes back, `SceneView` and its 24.98 MB of native libraries stay deleted.

WHAT IT IS FOR is the live plate pipeline's one documented weakness: IDENTITY DRIFT. Every state
plate is a Flux 2 edit of the approved reference at denoise 0.30-0.45, and those numbers are low for
one reason -- at 0.45 the model redraws her face. HAPPY had to come down to 0.30 because "smile" was
read as a different mouth on a subtly different person. The shared crop box exists because keying
each plate independently makes her jump. Every new expression is a negotiation with a diffusion model
about whether this is still the same character.

A mesh is an identity lock. If the geometry is genuinely hers, it can constrain the plate pipeline
instead of hoping -- depth and normal passes that say where the face IS, rendered from one canonical
source, at one canonical camera, for every state. That is an AUTHORING tool, upstream of
`chroma_key.py`, and it is invisible at runtime.

WHAT THIS MODEL ACTUALLY GIVES US, stated plainly because it decides the whole test: **geometry
only.** Hunyuan3D v2.1 as installed here is the shape stage. There is no local texture stage -- the
texture nodes present in this ComfyUI (`Tencent3DTextureEditNode`, `MeshyTextureNode`,
`TripoTextureNode`) are PAID CLOUD API nodes that would upload the Director's unreleased character
art to a third party, which is a decision for the Director and not a step in a script. So the output
is grey clay, and the pilot's question is not "does it look like her" -- it cannot -- but:

    IS THE GEOMETRY HERS?

Silhouette, proportion, the jaw and shoulder line, where the eyes sit. Measured against a plate the
build already ships, at the crop box the build already uses.

MULTI-VIEW, NOT SINGLE-VIEW, and that is the whole reason this is worth a session. Single-view
reconstruction invents the back and sides, and inventing this character is precisely the failure Era
1 died of. The Director's turnaround sheet has front, left, back and right DRAWN, at one scale under
one lighting setup, and the sheet's own notes say the design is symmetrical. `turnaround_slice.py`
cuts them; this conditions on all four.

    python comfy/turnaround_slice.py            # first, once
    python comfy/hunyuan3d_reference_to_mesh.py

Writes export/quark_pilot_<seed>.glb and prints where ComfyUI put it.
"""
import json
import os
import sys
import time
import urllib.request
import uuid

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from comfy_client import COMFY, post, upload

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
VIEWS = os.path.join(HERE, "renders", "turnaround")

CKPT = "hunyuan_3d_v2.1.safetensors"

# Seed is fixed and printed. A pilot whose result cannot be reproduced is an anecdote, and this
# track has a standing rule against those.
SEED = 20260824

# ─────────────────────────────────────────────────────────────────────────────────────
# THE DIRECTOR'S WORKING GRAPH, REPRODUCED EXACTLY BEFORE ANYTHING IS VARIED.
#
# My first four runs produced fragments -- a solid 2x2x2 cube at threshold 0.0, clouds of horizontal
# shards at 0.5 and 0.6 -- and I spent two of them on the wrong suspects: the background contract
# (real, but not the cause) and the mesh iso-level (not the cause either; 0.6 was right all along).
# The Director sent a screenshot of a graph that works, and the difference was a NODE I DID NOT HAVE:
#
#   **ModelSamplingAuraFlow.** Hunyuan3D v2 is a flow-matching model. Without this wrapper the
#   sampler runs on the wrong sigma schedule, so the latent never properly denoises and the decoded
#   field is noise. That is why NO threshold worked: there was no surface in there to find. Every
#   threshold I tried was a different way of slicing the same garbage, and the "correctly proportioned
#   bounding box" I read as encouraging at 0.6 was the extent of the noise, not of a body.
#
# The lesson is the one this project keeps relearning and it is worth writing down again: I inferred a
# cause from a plausible-looking symptom and tuned against it, twice, instead of getting a known-good
# reference to diff against. A working example beats a good hypothesis. The Director had one.
#
# Four smaller deltas came with it, all adopted: scheduler `normal` not `simple`, CLIP-vision crop
# `none` not `center`, latent resolution 4096 not 3072, and `basic` meshing at 0.60 rather than
# `surface net`.
# ─────────────────────────────────────────────────────────────────────────────────────

# ModelSamplingAuraFlow's own default is 1.73; the Director's graph runs 1.00 and that is the value
# proven to produce a body on this checkpoint. Not "corrected" to the node default.
AURAFLOW_SHIFT = 1.00

STEPS = 50
CFG = 5.0
SCHEDULER = "normal"
LATENT_RESOLUTION = 4096
OCTREE_RESOLUTION = 512
NUM_CHUNKS = 10000

# `basic` and 0.60 together, as a pair. `basic` thresholds occupancy into binary voxels and walks the
# boundary, which is what gives the Director's render its visible terracing -- and it is also what
# makes 0.60 the right number for it. Swapping the algorithm without revisiting the threshold would
# change two things at once.
MESH_ALGORITHM = "surface net"
MESH_THRESHOLD = 0.60

# Single-view, from the already-matted 560x1536 front. The multi-view path is not abandoned -- it is
# simply not what has been shown to work here yet, and the whole point of this file now is to
# reproduce a known-good result before varying anything. VIEW_MODE = "multi" switches it back.
VIEW_MODE = "single"
# LETTERBOXED TO SQUARE, and this is the pilot's one authorised tuning pass.
#
# `QUARK_HiRes1.png` is 560 x 1536. `CLIPVisionEncode` resizes its input to a square WITHOUT
# preserving aspect, so a figure two and a half times taller than she is wide arrives at the model
# squashed to a third of her height -- and the reconstruction faithfully returns a squat, wide
# person. The first reproduction measured 128 cm across at 167 cm tall, and the same signature
# (thick thighs, wide hips, a head with no detail in it) is visible in the Director's own render.
#
# Padding to square first costs nothing and is the difference between conditioning on QUARK and
# conditioning on a picture of QUARK that has been stood on.
SINGLE_VIEW = os.path.join(HERE, "renders", "turnaround", "head_square.png")


def graph(uploaded):
    """The shape graph. `uploaded` maps view name -> the name ComfyUI stored it under."""
    g = {
        "ckpt": {
            "class_type": "ImageOnlyCheckpointLoader",
            "inputs": {"ckpt_name": CKPT},
        },
        # THE NODE THE FIRST FOUR RUNS WERE MISSING. See the block above.
        "sampling": {
            "class_type": "ModelSamplingAuraFlow",
            "inputs": {"model": ["ckpt", 0], "shift": AURAFLOW_SHIFT},
        },
        "latent": {
            "class_type": "EmptyLatentHunyuan3Dv2",
            "inputs": {"resolution": LATENT_RESOLUTION, "batch_size": 1},
        },
    }

    for name, stored in uploaded.items():
        g[f"load_{name}"] = {"class_type": "LoadImage", "inputs": {"image": stored}}
        g[f"vis_{name}"] = {
            "class_type": "CLIPVisionEncode",
            # `none`, matching the Director's graph. A centre crop on an already-matted subject
            # throws away the padding the model expects to see around it.
            "inputs": {"clip_vision": ["ckpt", 1], "image": [f"load_{name}", 0], "crop": "none"},
        }

    if VIEW_MODE == "single":
        g["cond"] = {
            "class_type": "Hunyuan3Dv2Conditioning",
            "inputs": {"clip_vision_output": ["vis_front", 0]},
        }
    else:
        g["cond"] = {
            "class_type": "Hunyuan3Dv2ConditioningMultiView",
            "inputs": {n: [f"vis_{n}", 0] for n in uploaded},
        }

    g["sampler"] = {
        "class_type": "KSampler",
        "inputs": {
            "model": ["sampling", 0],
            "seed": SEED,
            "steps": STEPS,
            "cfg": CFG,
            "sampler_name": "euler",
            "scheduler": SCHEDULER,
            "positive": ["cond", 0],
            "negative": ["cond", 1],
            "latent_image": ["latent", 0],
            "denoise": 1.0,
        },
    }
    g["voxel"] = {
        "class_type": "VAEDecodeHunyuan3D",
        "inputs": {
            "samples": ["sampler", 0],
            "vae": ["ckpt", 2],
            "num_chunks": NUM_CHUNKS,
            "octree_resolution": OCTREE_RESOLUTION,
        },
    }
    g["mesh"] = {
        "class_type": "VoxelToMesh",
        "inputs": {"voxel": ["voxel", 0], "algorithm": MESH_ALGORITHM,
                   "threshold": MESH_THRESHOLD},
    }
    g["save"] = {
        "class_type": "SaveGLB",
        "inputs": {"mesh": ["mesh", 0], "filename_prefix": f"quark_head_{VIEW_MODE}_sn512"},
    }
    return g


def main():
    uploaded = {}
    if VIEW_MODE == "single":
        if not os.path.exists(SINGLE_VIEW):
            raise SystemExit(f"missing {SINGLE_VIEW}")
        uploaded["front"] = upload(SINGLE_VIEW)
        print(f"  uploaded front -> {uploaded['front']}  (single view)")
    else:
        missing = [n for n in ("front", "left", "back", "right")
                   if not os.path.exists(os.path.join(VIEWS, f"{n}.png"))]
        if missing:
            raise SystemExit(
                f"missing views: {missing}. Run turnaround_slice.py then pilot_matte_views.py, and "
                f"LOOK at renders/turnaround/_contact_matted.png before running this."
            )
        for name in ("front", "left", "back", "right"):
            uploaded[name] = upload(os.path.join(VIEWS, f"{name}.png"))
            print(f"  uploaded {name:5s} -> {uploaded[name]}")

    print(f"\nmode {VIEW_MODE} | seed {SEED} | shift {AURAFLOW_SHIFT} | steps {STEPS} | "
          f"cfg {CFG} | sched {SCHEDULER} | latent {LATENT_RESOLUTION} | "
          f"octree {OCTREE_RESOLUTION} | {MESH_ALGORITHM} @ {MESH_THRESHOLD}")

    pid = post("/prompt", {"prompt": graph(uploaded), "client_id": str(uuid.uuid4())})["prompt_id"]
    print(f"queued {pid}\n")

    # Polled rather than websocketed, matching `flux2_state_plates.py`. The timeout is generous: a
    # 3072-token latent through 50 steps plus a 256-octree decode is minutes, not seconds, and a
    # pilot that timed out during the decode would look exactly like a pilot that failed.
    t0 = time.time()
    while time.time() - t0 < 1800:
        h = json.loads(urllib.request.urlopen(f"{COMFY}/history/{pid}", timeout=30).read())
        if pid in h:
            status = h[pid]["status"]
            print(f"status: {status.get('status_str')} in {int(time.time() - t0)}s")
            for node, out in h[pid].get("outputs", {}).items():
                for key, items in out.items():
                    if not isinstance(items, list):
                        continue
                    for it in items:
                        if isinstance(it, dict) and "filename" in it:
                            sub = it.get("subfolder", "")
                            print(f"  {node}.{key}: {sub}/{it['filename']}")
                        elif isinstance(it, str):
                            print(f"  {node}.{key}: {it}")
            if status.get("status_str") != "success":
                # The failure itself, not a tidy summary. A pilot's negative result is only worth
                # anything if the reason survives into the log.
                print(json.dumps(status.get("messages", []), indent=1)[:4000])
            return
        time.sleep(5)
    raise TimeoutError("reconstruction did not finish within 1800s")


if __name__ == "__main__":
    main()
