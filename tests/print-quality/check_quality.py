"""Render captured PCL jobs and check printed content, not a successful write alone."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

import numpy as np
from PIL import Image, ImageDraw
import pymupdf

from make_fixtures import CHARTS, FRAME, HORIZONTAL, PAPER, SAMPLE_START, TEXT, TONE, VERTICAL

PAPER_RASTER = {(595, 842): (2480, 3507), (612, 792): (2550, 3300)}

def ratio(signal):
    return round(float(signal.mean()), 4)

def line_metrics(signal):
    assert signal.size
    holes = np.flatnonzero(np.diff(np.r_[False, ~signal, False]))
    max_gap = int((holes[1::2] - holes[::2]).max(initial=0))
    return {"coverage": ratio(signal), "max_blank_run_px": max_gap}

def text_counters(ink):
    """Count enclosed white spaces that are wider than printer halftone pinholes."""
    regions = Image.fromarray(np.where(ink, 0, 255).astype(np.uint8)).copy()
    width, height = regions.size
    for x, y in ((0, 0), (width - 1, 0), (0, height - 1), (width - 1, height - 1)):
        ImageDraw.floodfill(regions, (x, y), 127)
    count = 0
    while True:
        ys, xs = np.where(np.asarray(regions) == 255)
        if not len(xs):
            break
        start = int(xs[0]), int(ys[0])
        ImageDraw.floodfill(regions, start, 128)
        count += np.count_nonzero(np.asarray(regions) == 128) >= 6
        ImageDraw.floodfill(regions, start, 127)
    return int(count)

def inspect_page(path, page):
    width, height = round(page.rect.width), round(page.rect.height)
    paper = next(name for name, size in PAPER.items() if size == (width, height))
    monochrome = np.asarray(Image.open(path).convert("L")) < 128
    assert monochrome.shape[::-1] == PAPER_RASTER[(width, height)], (paper, monochrome.shape)
    ys, xs = np.where(monochrome)
    x0, x1 = int(xs.min()), int(xs.max())
    y0, y1 = int(ys.min()), int(ys.max())
    sx = (x1 - x0) / (width - 2 * FRAME)
    sy = (y1 - y0) / (height - 2 * FRAME)

    def x(value): return round(x0 + (value - FRAME) * sx)
    def y(value): return round(y0 + (value - FRAME) * sy)

    def band(line, start, end, vertical=False, radius=3):
        if vertical:
            return monochrome[y(start):y(end), x(line)-radius:x(line)+radius+1].any(axis=1)
        return monochrome[y(line)-radius:y(line)+radius+1, x(start):x(end)].any(axis=0)

    result = {"paper": paper, "paper_raster_px": list(monochrome.shape[::-1]), "checks": {}, "failures": []}
    checks = result["checks"]
    failures = result["failures"]
    margins = [x0, monochrome.shape[1] - 1 - x1, y0, monochrome.shape[0] - 1 - y1]
    checks["margins_px_left_right_top_bottom"] = margins
    if min(margins) < 40 or abs(margins[0] - margins[1]) > 4:
        failures.append("paper margins or X centering")

    outer = [
        line_metrics(band(FRAME, FRAME + 3, width - FRAME - 3)),
        line_metrics(band(height - FRAME, FRAME + 3, width - FRAME - 3)),
        line_metrics(band(FRAME, FRAME + 3, height - FRAME - 3, True)),
        line_metrics(band(width - FRAME, FRAME + 3, height - FRAME - 3, True)),
    ]
    checks["outer_black_frame"] = outer
    if any(edge["coverage"] < 0.995 for edge in outer):
        failures.append("incomplete black frame")

    checks["charts"] = []
    for number, (top, bottom, _, hgray, vgray) in enumerate(CHARTS, 1):
        left, right = SAMPLE_START, width - SAMPLE_START
        axes = [band(t, left + 4, right - 4) for t in (top, bottom)]
        axes += [band(t, top + 4, bottom - 4, True) for t in (left, right)]
        hlines = [band(top + part * (bottom - top), left+4, right-4) for part in HORIZONTAL]
        vlines = [band(left + part * (right - left), top+4, bottom-4, True) for part in VERTICAL]
        axes = [line_metrics(z) for z in axes]
        grid = [dict(gray=level, **line_metrics(z)) for level, z in zip(hgray + vgray, hlines + vlines, strict=True)]
        # Follow the known source trace away from the frame. Grid intersections
        # alone cannot satisfy the required coverage along the curve.
        columns = np.arange(x(left + 5), x(right - 5))
        fraction = (columns - x(left)) / (x(right) - x(left))
        curve_height = (0.55 - 0.20 * np.sin(fraction * 12) - 0.09 * fraction) * (bottom - top)
        centers = np.rint(y(top) + curve_height * sy).astype(np.int32)
        curve = line_metrics(monochrome[centers[:, None] + np.arange(-3, 4), columns[:, None]].any(axis=1))
        checks["charts"].append({
            "axes_top_bottom_left_right": axes, "grid_horizontal_then_vertical": grid, "dark_curve": curve,
        })
        if curve["coverage"] < 0.95 or curve["max_blank_run_px"] > 8:
            failures.append(f"chart {number} dark curve")
        if any(edge["coverage"] < 0.8 or edge["max_blank_run_px"] > 12 for edge in axes):
            failures.append(f"chart {number} gray axes")
        if any(line["coverage"] < min(0.4, 0.9 * (255 - line["gray"]) / 255)
               or line["max_blank_run_px"] > 12 for line in grid):
            failures.append(f"chart {number} gray grid")

    checks["fine_vector_rules"] = [
        line_metrics(band(552 + i * 15, SAMPLE_START + 4, width - SAMPLE_START - 4))
        for i in range(3)
    ]
    if any(m["coverage"] < 0.4 or m["max_blank_run_px"] > 12 for m in checks["fine_vector_rules"]):
        failures.append("fine vector rules")

    checks["small_vector_text"] = []
    for baseline, size, _, content in TEXT:
        char_width = size * 0.6
        text_end = SAMPLE_START + len(content) * char_width
        clip = pymupdf.Rect(SAMPLE_START - 2, baseline - size - 2, text_end + 2, baseline + 3)
        reference = page.get_pixmap(matrix=pymupdf.Matrix(sx, sy), clip=clip, colorspace=pymupdf.csGRAY)
        ref_darkness = (1 - np.asarray(reference.samples_mv, dtype=np.uint8) / 255).sum()
        raster_text = monochrome[y(clip.y0):y(clip.y1), x(clip.x0):x(clip.x1)]
        darkness_ratio = round(float(raster_text.sum() / ref_darkness), 4)
        glyphs = []
        for i, char in enumerate(content):
            if char != " ":
                start = SAMPLE_START + i * char_width
                cell = monochrome[y(baseline - size - 1):y(baseline + 2),
                                  x(start + 0.10 * char_width):x(start + 0.90 * char_width)]
                glyphs.append(ratio(cell))
        glyph_fraction = ratio(np.asarray(glyphs) >= 0.025)
        counters = text_counters(raster_text)
        # Keep the holes in 0, 6, 8, 9, B and p. A few can open in hinted small type.
        expected_counters = sum(content.count(c) for c in "069p") + 2 * sum(content.count(c) for c in "8B")
        min_counters = max(5, round(expected_counters * 0.60))
        max_ink_in_cell = max(glyphs)
        checks["small_vector_text"].append({
            "pt": size, "visible_glyph_cells": glyph_fraction, "enclosed_white_counters": counters,
            "min_counters": min_counters, "max_ink_in_cell": max_ink_in_cell,
            "ink_to_desktop_font_ratio_info_only": darkness_ratio,
        })
        if glyph_fraction < 0.95 or counters < min_counters or max_ink_in_cell > 0.67:
            failures.append(f"{size}pt vector text lost strokes, holes or contrast")

    step = (width - 2 * SAMPLE_START) / len(TONE)
    densities = [
        ratio(monochrome[y(636):y(650), x(SAMPLE_START + i * step + 4):x(SAMPLE_START + (i + 1) * step - 9)])
        for i in range(len(TONE))
    ]
    checks["swatches"] = dict(zip(TONE, densities, strict=True))
    if any(abs(black - (255 - level) / 255) > 0.11 for level, black in zip(TONE, densities, strict=True)):
        failures.append("gray swatch density outside tolerance")
    if not all(a - b >= 0.012 for a, b in zip(densities[:7], densities[1:8], strict=True)):
        failures.append("32 through 232 gray swatches collapse together")
    if densities[-1] != 0 or monochrome[y(681):y(704), x(SAMPLE_START):x(width - SAMPLE_START)].any():
        failures.append("white background gained ink")
    return result

def run(args):
    with TemporaryDirectory(prefix="printlab-quality-check-") as temp, pymupdf.open(args.pdf) as document:
        output = Path(temp)
        subprocess.run(
            [str(args.ghost), "-q", "-dSAFER", "-dBATCH", "-dNOPAUSE", "-sDEVICE=pnggray", "-r300",
             f"-sOutputFile={output / 'page-%03d.png'}", str(args.prn)],
            check=True,
            capture_output=True,
        )
        images = sorted(output.glob("page-*.png"))
        assert len(images) == len(document), f"Expected {len(document)} pages, got {len(images)}"
        results = []
        for image, page in zip(images, document, strict=True):
            assert len(page.get_images()) == 2 and "PrintLab PDF quality specimen" in page.get_text()
            results.append(inspect_page(image, page))
            if args.preview:
                args.preview.mkdir(parents=True, exist_ok=True)
                (args.preview / image.name).write_bytes(image.read_bytes())
    result = {
        "pdf_sha256": sha256(args.pdf.read_bytes()).hexdigest(),
        "prn_sha256": sha256(args.prn.read_bytes()).hexdigest(),
        "pages": results,
        "passed": all(not row["failures"] for row in results),
    }
    text = json.dumps(result, indent=2)
    if args.output:
        args.output.write_text(text + "\n", encoding="utf-8")
    print(text)
    return 0 if result["passed"] else 1

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pdf", type=Path)
    parser.add_argument("prn", type=Path)
    parser.add_argument("--ghost", required=True, type=Path)
    parser.add_argument("--output", type=Path)
    parser.add_argument("--preview", type=Path)
    raise SystemExit(run(parser.parse_args()))