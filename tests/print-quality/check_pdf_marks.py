"""Generate the rotation/annotation fixture or check four decoded 300 dpi pages."""
import argparse
from pathlib import Path

import numpy as np
from PIL import Image
import pymupdf


POINTS = ((.16, .20), (.67, .29), (.25, .70), (.66, .81))
ROTATIONS = (0, 90, 180, 270)


def create(output):
    with pymupdf.open() as doc:
        for angle in ROTATIONS:
            w, h = (842, 595) if angle % 180 else (595, 842)
            page = doc.new_page(width=w+96, height=h+144)
            for i, (u, v) in enumerate(POINTS):
                x, y = 37 + u*w, 63 + v*h
                rect = pymupdf.Rect(x-12, y-12, x+12, y+12)
                if i == 0:
                    page.draw_rect(rect, fill=(0, 0, 0))
                    continue
                mark = page.add_rect_annot(rect)
                mark.set_colors(stroke=(0, 0, 0), fill=(0, 0, 0))
                flags = pymupdf.PDF_ANNOT_IS_PRINT if i != 2 else 0
                if i == 3:
                    flags |= pymupdf.PDF_ANNOT_IS_HIDDEN
                mark.set_flags(flags)
                mark.update()
            page.set_cropbox(pymupdf.Rect(37, 63, 37+w, 63+h))
            page.set_rotation(angle)
        doc.save(output, deflate=True)


def check(paths, route):
    valid = True
    for angle, path in zip(ROTATIONS, paths, strict=True):
        with Image.open(path) as image:
            gray = np.asarray(image.convert("L"))
        h, w = gray.shape
        if abs(w-2480) > 6 or abs(h-3508) > 6:
            raise ValueError(f"{path}: expected an A4 page at 300 dpi, got {w} x {h}")
        if route == "ps":
            pw, ph, cy = w, h, h/2
        else:
            width, height, top = (2336, 3350, 65) if route == "m329" else (2288, 3320, 88)
            scale = min(width/595, height/842)
            pw, ph, cy = 595*scale, 842*scale, top+height/2
        ratios = []
        for u, v in POINTS:
            for _ in range(angle // 90):
                u, v = 1-v, u
            x, y = round(w/2+(u-.5)*pw), round(cy+(v-.5)*ph)
            ratios.append(float((gray[y-24:y+24, x-24:x+24] < 128).mean()))
        passed = min(ratios[:2]) >= .99 and max(ratios[2:]) == 0
        print(angle, "PASS" if passed else "FAIL", ratios)
        valid &= passed
    return valid


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    command = parser.add_subparsers(dest="mode", required=True)
    make = command.add_parser("make")
    make.add_argument("output", type=Path)
    verify = command.add_parser("check")
    verify.add_argument("route", choices=("ps", "m329", "generic"))
    verify.add_argument("pages", nargs=4, type=Path)
    args = parser.parse_args()
    if args.mode == "make":
        create(args.output)
    elif not check(args.pages, args.route):
        raise SystemExit(1)
