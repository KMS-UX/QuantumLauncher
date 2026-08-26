"""
Reconstruct one head per QUARK state, from the Director's face close-ups.

    python comfy/head_states.py                # all states that have their own art
    python comfy/head_states.py focus warm     # just these

Each state goes: magenta chroma key -> white ground -> crop to subject -> letterbox square ->
Hunyuan3D v2.1 single-view -> surface net @ 512 -> export/quark_head_<state>.glb

WHY A DRIVER RATHER THAN EDITING CONSTANTS BY HAND. Four states, and ALERT is coming later once its
art is redrawn -- so this gets re-run with one state name, months from now, by someone who does not
remember which six module-level constants had to be right. `hunyuan3d_reference_to_mesh` stays the
single definition of the graph; this only chooses the input and the output name.

THE PREP IS NOT INCIDENTAL, it is two hard-won findings from Phase 40:

  * **Letterbox to square before encoding.** `CLIPVisionEncode` resizes to a square WITHOUT
    preserving aspect. Feeding a tall portrait directly gives a squat, wide reconstruction -- it cost
    a run to find and it is invisible unless you measure the result.
  * **Key on R-G, not luminance.** The art is delivered on flat magenta and `chroma_key.py` already
    established the separation (background about +223, subject about +24). A luminance key would eat
    the graphite panels and the darker hair, which are genuinely part of her.

ALERT ARRIVED LATE, AND THE REASON IS WORTH KEEPING. The Director's first three state close-ups came
in on a DIFFERENT DESIGN -- a hard crest plate instead of the jewelled circlet, violet instead of
cyan -- and reconstructing all four would have put two different characters into one state set.
FOCUS and WARM were redrawn on canon immediately; ALERT followed later and was deliberately NOT
reconstructed from its old file in the meantime, borrowing FOCUS's asset as a marked placeholder.
It is on canon now and has its own entry above. Every new state file gets the same eyeball against
the other three before it is fed to anything.
"""
import os
import sys
import time

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hunyuan3d_reference_to_mesh as h3d
from comfy_client import COMFY, post, upload

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PREP = os.path.join(HERE, "renders", "heads")
EXPORT = os.path.join(HERE, "export")

# state -> the Director's close-up. ALERT is absent on purpose; see the module doc.
SOURCES = {
    "neutral": "QUARK_CloseupFrontview.png",
    "focus": "QUARK_Closeup_FOCUS.png",
    "warm": "QUARK_Closeup_WARM.png",
    "alert": "QUARK_Closeup_ALERT.png",
}

# Below this R-G the pixel is subject rather than magenta ground. The delivered separation is wide
# (about +223 against +24), so this sits in the middle of a gap rather than on a boundary.
KEY_RG = 100

# Fraction of the square the subject fills. The model expects the subject to sit well inside the
# frame; touching the border reads as cropped geometry and gets closed off with a flat face.
SUBJECT_SCALE = 0.88


def prep(state, filename):
    """Key, crop and letterbox one close-up. Returns the prepared path."""
    src = os.path.join(HERE, "reference", filename)
    im = Image.open(src).convert("RGB")
    a = np.asarray(im).astype(np.int16)

    mask = (a[:, :, 0] - a[:, :, 1]) < KEY_RG
    out = np.array(Image.new("RGB", im.size, (255, 255, 255)))
    out[mask] = a[mask]
    # Despill exactly as chroma_key.py does: clamp R to G. Safe because the subject never has R > G.
    np.minimum(out[:, :, 0], out[:, :, 1], out=out[:, :, 0])

    ys, xs = np.where(mask)
    if len(ys) == 0:
        raise SystemExit(f"{state}: keyed to nothing -- check KEY_RG against this file")
    sub = Image.fromarray(out[ys.min():ys.max() + 1, xs.min():xs.max() + 1].astype(np.uint8))

    side = int(max(sub.size) / SUBJECT_SCALE)
    square = Image.new("RGB", (side, side), (255, 255, 255))
    square.paste(sub, ((side - sub.width) // 2, (side - sub.height) // 2))

    os.makedirs(PREP, exist_ok=True)
    path = os.path.join(PREP, f"{state}_prepped.png")
    square.save(path)
    print(f"[{state}] {im.size} -> subject {sub.size} ({100.0 * mask.mean():.1f}%) "
          f"-> {side}x{side}")
    return path


def reconstruct(state, prepped):
    stored = upload(prepped)
    prefix = f"quark_head_{state}"
    graph = h3d.graph({"front": stored})
    graph["save"]["inputs"]["filename_prefix"] = prefix

    pid = post("/prompt", {"prompt": graph, "client_id": f"heads-{state}"})["prompt_id"]
    print(f"[{state}] queued {pid}")

    import json
    import urllib.request
    t0 = time.time()
    while time.time() - t0 < 1800:
        h = json.loads(urllib.request.urlopen(f"{COMFY}/history/{pid}", timeout=30).read())
        if pid in h:
            status = h[pid]["status"].get("status_str")
            # SaveGLB reports a dict with "filename" (and an empty "subfolder"), not a bare
            # string. The first cut filtered for strings, so a run that had ALREADY produced a
            # perfectly good mesh reported "did not produce a mesh" -- 353 seconds thrown away by
            # the reader, not the writer. Both shapes are accepted now.
            files = []
            for out in h[pid].get("outputs", {}).values():
                for items in out.values():
                    if not isinstance(items, list):
                        continue
                    for it in items:
                        if isinstance(it, dict) and "filename" in it:
                            files.append(it["filename"])
                        elif isinstance(it, str):
                            files.append(it.lstrip("/"))
            print(f"[{state}] {status} in {int(time.time() - t0)}s -> {files}")
            if status != "success" or not files:
                raise SystemExit(f"{state} did not produce a mesh")
            return files[0]
        time.sleep(5)
    raise TimeoutError(f"{state} did not finish within 1800s")


def fetch(state, filename):
    import urllib.parse
    import urllib.request
    q = urllib.parse.urlencode({"filename": filename, "type": "output", "subfolder": ""})
    data = urllib.request.urlopen(f"{COMFY}/view?{q}", timeout=600).read()
    os.makedirs(EXPORT, exist_ok=True)
    path = os.path.join(EXPORT, f"quark_head_{state}.glb")
    with open(path, "wb") as f:
        f.write(data)
    print(f"[{state}] {len(data) / 1e6:.1f} MB -> {path}")
    return path


def main():
    wanted = [a.lower() for a in sys.argv[1:]] or list(SOURCES)
    unknown = [w for w in wanted if w not in SOURCES]
    if unknown:
        raise SystemExit(f"no art for {unknown}. Known: {list(SOURCES)} (alert borrows focus)")

    print(f"settings: {h3d.MESH_ALGORITHM} @ octree {h3d.OCTREE_RESOLUTION}, "
          f"latent {h3d.LATENT_RESOLUTION}, shift {h3d.AURAFLOW_SHIFT}, seed {h3d.SEED}\n")
    for state in wanted:
        fetch(state, reconstruct(state, prep(state, SOURCES[state])))
        print()


if __name__ == "__main__":
    main()
