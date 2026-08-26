"""
Cut the cardinal views out of the QUARK turnaround sheet for multi-view 3D conditioning.

WHY THIS EXISTS. `Hunyuan3Dv2ConditioningMultiView` takes exactly four images -- front, left, back,
right -- and the Director's turnaround sheet already contains all four, drawn, at one scale under one
lighting setup. That is the difference between a reconstruction whose back is INVENTED and one whose
back is OBSERVED, and it is the single biggest reason this pilot is worth running at all.

ALL FOUR VIEWS COME FROM THE SAME SHEET, deliberately, even though `QUARK_HiRes1.png` is a cleaner
and much larger front. Multi-view conditioning is a statement that these four images are the same
object from four angles; feeding a 560x1536 matted render as the front and 200px dark-ground panels
as the sides breaks that premise in the one place the model is least able to notice. Consistency
between the views beats resolution within one of them.

Panels are found by projection rather than by hard-coded pixel boxes: the sheet's ground is a near
uniform dark navy and the figures are bright, so a column-sum of "distance from the ground colour"
inside the figure band has six clean humps with gaps between them. Hard-coded boxes would silently
cut a limb off the moment the Director re-exports the sheet at another size -- and re-exporting
reference art is a thing that happens on this track (see the log's shared-crop-box finding, which is
the same lesson one layer down).

    python comfy/turnaround_slice.py

Writes renders/turnaround/{front,left,back,right}.png
"""
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SHEET = os.path.join(HERE, "reference", "QUARK_Turnaround.png")
OUT = os.path.join(HERE, "renders", "turnaround")

# The figure band, as a fraction of sheet height: below the QUARK wordmark, above the view labels.
# Fractions rather than pixels for the same reason the panels are found rather than hard-coded.
BAND_TOP, BAND_BOTTOM = 0.05, 0.725

# The sheet's left column is a spec panel and its right column is detail insets. Only the middle
# carries the turnaround itself.
STRIP_LEFT, STRIP_RIGHT = 0.11, 0.83

# Which of the six panels are the cardinal views. The sheet's order is
# FRONT / 3-4 LEFT / LEFT SIDE / BACK / RIGHT SIDE / 3-4 RIGHT.
CARDINAL = {0: "front", 2: "left", 3: "back", 4: "right"}

# Padding around each figure's tight box, as a fraction of the box's larger side. Hunyuan3D wants the
# subject to breathe; a figure cropped hard to its silhouette reconstructs with its extremities
# clipped, and hands and feet are exactly where this character's detail lives.
#
# HORIZONTAL PADDING IS CLAMPED TO THE GAP, which the first run got wrong and the contact sheet
# caught: 8% of a 777px box is 62px, and the turnaround's panels are closer together than that, so
# the front view came out with the spec panel down one side and a slice of the 3/4 LEFT figure down
# the other. Multi-view conditioning asserts "these four images are the same object" -- handing it a
# frame with a SECOND figure in it corrupts exactly the premise the whole approach rests on.
PAD = 0.08


def main():
    sheet = Image.open(SHEET).convert("RGB")
    a = np.asarray(sheet).astype(np.int16)
    h, w, _ = a.shape

    # The ground colour, sampled from a corner rather than assumed. The sheet has been re-exported
    # once already and its navy is not the same navy in every version.
    ground = a[5:25, 5:25].reshape(-1, 3).mean(axis=0)
    dist = np.abs(a - ground).sum(axis=2)

    top, bot = int(h * BAND_TOP), int(h * BAND_BOTTOM)
    left, right = int(w * STRIP_LEFT), int(w * STRIP_RIGHT)
    band = dist[top:bot, left:right]

    # A column is "occupied" if it holds a meaningful number of clearly non-ground pixels. The count
    # threshold, not just the intensity one, is what stops a caption's thin stroke reading as a body.
    occupied = (band > 60).sum(axis=0) > (band.shape[0] * 0.04)

    runs = []
    start = None
    for i, on in enumerate(occupied):
        if on and start is None:
            start = i
        elif not on and start is not None:
            if i - start > band.shape[1] * 0.02:      # ignore specks
                runs.append((start, i))
            start = None
    if start is not None:
        runs.append((start, len(occupied)))

    print(f"sheet {w}x{h}  ground {ground.round(1)}  panels found: {len(runs)}")
    for i, (s, e) in enumerate(runs):
        print(f"  panel {i}: x {left + s}..{left + e}  ({e - s}px)")

    if len(runs) != 6:
        raise SystemExit(
            f"expected 6 turnaround panels, found {len(runs)}. The sheet layout changed -- look at "
            f"it before adjusting the constants, because a wrong split here poisons every view."
        )

    os.makedirs(OUT, exist_ok=True)
    for idx, name in CARDINAL.items():
        s, e = runs[idx]
        col = dist[top:bot, left + s:left + e]
        rows = np.where((col > 60).sum(axis=1) > 2)[0]
        y0, y1 = top + rows[0], top + rows[-1] + 1
        x0, x1 = left + s, left + e

        pad = int(max(x1 - x0, y1 - y0) * PAD)
        # Never cross the midpoint of the gap to a neighbouring panel, and never leave the strip.
        gap_l = (s - runs[idx - 1][1]) // 2 if idx > 0 else s
        gap_r = (runs[idx + 1][0] - e) // 2 if idx + 1 < len(runs) else (right - left) - e
        x0 = max(left, x0 - min(pad, max(0, gap_l)))
        x1 = min(right, x1 + min(pad, max(0, gap_r)))
        y0, y1 = max(0, y0 - pad), min(h, y1 + pad)

        crop = sheet.crop((x0, y0, x1, y1))

        # Square, on the sheet's own ground. Hunyuan3D's vision encoder squashes to a square anyway;
        # doing it here with the correct fill means the aspect is preserved instead of the figure
        # being stretched wide, which would put the reconstruction's proportions off before it starts
        # -- and proportion is the one thing Era 1 got wrong and had to be told about.
        side = max(crop.size)
        square = Image.new("RGB", (side, side), tuple(int(v) for v in ground))
        square.paste(crop, ((side - crop.width) // 2, (side - crop.height) // 2))

        path = os.path.join(OUT, f"{name}.png")
        square.save(path)
        print(f"  -> {name:5s} {crop.width}x{crop.height} -> {side}x{side}  {path}")


if __name__ == "__main__":
    main()
