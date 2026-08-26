"""
Matte the sliced turnaround views onto a clean ground for Hunyuan3D conditioning.

WHY THIS EXISTS, and it is worth being precise because it decides how the pilot's first run is
reported. Hunyuan3D's input contract is a BACKGROUND-REMOVED subject on a clean ground -- its
reference implementation runs background removal and composites onto white before the vision encoder
ever sees the image. The first pilot run skipped that and fed the sliced panels as they came off the
sheet: a small figure on a large field of dark navy, squared up.

It reconstructed a flat card. 1.958 x 0.096 x 0.749 units -- at the sheet's stated 167 cm, a slab
167 cm across, 64 cm tall and 8 cm deep, with the long axis horizontal. That is not a failed attempt
at a person. It is a rather good attempt at A DARK RECTANGULAR PANEL WITH SOMETHING ON IT, which is
exactly what it was shown four times over.

So the first run is INVALID, not NEGATIVE, and the distinction is the whole reason this file has a
comment this long. The Director's stop rule allows one tuning pass for a result that is close but not
there; spending it on a harness that fed the model out-of-contract input would be misreporting a bug
as a finding. This restores the contract. The tuning pass stays unspent.

THE KEY IS THE SAME TECHNIQUE `chroma_key.py` ALREADY USES, for the same reason: distance from a
sampled ground colour, not a luminance threshold. Luminance would eat the graphite armour panels
(#2B2031) and the darker hair, which are genuinely dark and genuinely part of her -- and losing the
graphite would remove precisely the panel geometry this reconstruction is being asked about.

    python comfy/pilot_matte_views.py

Rewrites renders/turnaround/{front,left,back,right}.png in place and writes _contact_matted.png.
"""
import os

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
VIEWS = os.path.join(HERE, "renders", "turnaround")
NAMES = ("front", "left", "back", "right")

# Distance from the sampled ground, summed over RGB, above which a pixel is the subject. The sheet's
# navy is around (18, 22, 27) and her darkest armour is around (43, 32, 49) -- a sum-distance of ~60.
# 45 sits below that and well above sensor noise in the flat ground.
KEY_THRESHOLD = 45

# White, per the model's own convention. Not the sheet's navy and not transparent: the vision encoder
# sees RGB, an alpha channel it ignores would leave the navy behind, and a dark ground is the thing
# that caused the slab.
GROUND = (255, 255, 255)

# Fraction of the final square the subject's larger side occupies. The reference implementation
# leaves the subject well short of the frame edge; a subject touching the border reads as cropped
# geometry and the reconstruction closes it off with a flat face.
SUBJECT_SCALE = 0.82


def largest_component(mask):
    """Keep only the biggest blob. Kills the view labels and any stray sheet furniture."""
    h, w = mask.shape
    seen = np.zeros_like(mask, dtype=bool)
    best, best_size = None, 0
    for sy in range(0, h, 4):
        for sx in range(0, w, 4):
            if not mask[sy, sx] or seen[sy, sx]:
                continue
            # Iterative flood fill; recursion would blow the stack on a 780px figure.
            stack = [(sy, sx)]
            seen[sy, sx] = True
            cells = []
            while stack:
                y, x = stack.pop()
                cells.append((y, x))
                for dy, dx in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                    ny, nx = y + dy, x + dx
                    if 0 <= ny < h and 0 <= nx < w and mask[ny, nx] and not seen[ny, nx]:
                        seen[ny, nx] = True
                        stack.append((ny, nx))
            if len(cells) > best_size:
                best, best_size = cells, len(cells)
    out = np.zeros_like(mask)
    if best:
        ys, xs = zip(*best)
        out[np.array(ys), np.array(xs)] = True
    return out


def main():
    for name in NAMES:
        path = os.path.join(VIEWS, f"{name}.png")
        im = Image.open(path).convert("RGB")
        a = np.asarray(im).astype(np.int16)

        ground = a[2:12, 2:12].reshape(-1, 3).mean(axis=0)
        mask = np.abs(a - ground).sum(axis=2) > KEY_THRESHOLD
        mask = largest_component(mask)

        ys, xs = np.where(mask)
        if len(ys) == 0:
            raise SystemExit(f"{name}: keyed to nothing — look at the threshold before trusting this")
        y0, y1, x0, x1 = ys.min(), ys.max() + 1, xs.min(), xs.max() + 1

        subject = np.array(Image.new("RGB", (x1 - x0, y1 - y0), GROUND))
        crop_px = a[y0:y1, x0:x1]
        crop_mask = mask[y0:y1, x0:x1]
        subject[crop_mask] = crop_px[crop_mask]

        side = int(max(subject.shape[0], subject.shape[1]) / SUBJECT_SCALE)
        square = Image.new("RGB", (side, side), GROUND)
        sub_im = Image.fromarray(subject.astype(np.uint8))
        square.paste(sub_im, ((side - sub_im.width) // 2, (side - sub_im.height) // 2))
        square.save(path)

        pct = 100.0 * mask.sum() / mask.size
        print(f"  {name:5s} ground {ground.round(1)}  subject {pct:5.1f}% of frame  "
              f"-> {sub_im.width}x{sub_im.height} on {side}x{side} white")

    ims = [Image.open(os.path.join(VIEWS, f"{n}.png")) for n in NAMES]
    h = 420
    ims = [i.resize((int(i.width * h / i.height), h)) for i in ims]
    sheet = Image.new("RGB", (sum(i.width for i in ims), h), GROUND)
    x = 0
    for i in ims:
        sheet.paste(i, (x, 0))
        x += i.width
    sheet.save(os.path.join(VIEWS, "_contact_matted.png"))
    print(f"  contact sheet -> {os.path.join(VIEWS, '_contact_matted.png')}")


if __name__ == "__main__":
    main()
