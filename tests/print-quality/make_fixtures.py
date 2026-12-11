"""Generate the deterministic synthetic A4, Letter and mixed-page PDF specimens."""
from io import BytesIO
from pathlib import Path

import numpy as np
from PIL import Image
import pymupdf

PAPER = {"a4": (595, 842), "letter": (612, 792)}
FRAME = 24
SAMPLE_START = 49
HORIZONTAL = (0.15, 0.35, 0.55, 0.75)
VERTICAL = (0.22, 0.40, 0.58, 0.76)
TONE = (32, 64, 96, 128, 152, 184, 208, 232, 244, 255)
CHARTS = (
    (124, 234, 128, (128, 144, 172, 192), (144, 172, 192, 208)),
    (274, 384, 144, (144, 172, 192, 208), (128, 144, 172, 192)),
)
TEXT = (
    (460, 6, 70, "6pt 0123456789  HhMmIiEF  8B00  x-y+z"),
    (480, 8, 0, "8pt 0123456789  HhMmIiEF  8B00  x-y+z"),
    (500, 10, 35, "10pt 0123456789  HhMmIiEF  8B00  x-y+z"),
)

def gray(level):
    return (level / 255,) * 3

def chart_png(rect, axis, hgray, vgray):
    width, height = round(rect.width * 4), round(rect.height * 4)
    pixels = np.full((height, width, 3), 255, dtype=np.uint8)
    # A 0.5pt frame and 0.25pt grid at source scale. The offset curve
    # intersects some grid lines, giving weak line detectors a negative control.
    for fraction, level in zip(HORIZONTAL, hgray, strict=True):
        y = round(fraction * (height - 1))
        pixels[y, 2:-2] = level
    for fraction, level in zip(VERTICAL, vgray, strict=True):
        x = round(fraction * (width - 1))
        pixels[2:-2, x] = level
    pixels[:2] = pixels[-2:] = axis
    pixels[:, :2] = pixels[:, -2:] = axis
    for x in range(10, width - 10):
        y = round(height * (0.55 - 0.20 * np.sin(x / width * 12) - 0.09 * x / width))
        pixels[y:y + 4, x] = (25, 52, 82)
    result = BytesIO()
    Image.fromarray(pixels).save(result, "PNG")
    return result.getvalue()

def add_page(doc, name):
    width, height = PAPER[name]
    page = doc.new_page(width=width, height=height)
    page.draw_rect((FRAME, FRAME, width - FRAME, height - FRAME), color=gray(0), width=0.8)
    page.insert_text((43, 60), f"PrintLab PDF quality specimen - {name.upper()}", fontsize=15)
    page.insert_text((43, 85), "Synthetic report | inspect axes, grid, small text and shades", fontsize=9)
    for index, (top, bottom, axis, hgray, vgray) in enumerate(CHARTS, 1):
        page.insert_text((SAMPLE_START, top - 10), f"RGB bitmap chart {index} | frame {axis}/255", fontsize=9)
        rect = pymupdf.Rect(SAMPLE_START, top, width - SAMPLE_START, bottom)
        page.insert_image(rect, stream=chart_png(rect, axis, hgray, vgray))
    page.insert_text((SAMPLE_START, 426), "Small vector text with narrow strokes and enclosed glyphs", fontsize=9)
    for y, size, level, sample in TEXT:
        page.insert_text((SAMPLE_START, y), sample, fontsize=size, fontname="cour", color=gray(level))
    page.insert_text((SAMPLE_START, 536), "Fine vector rules (0.20, 0.35, 0.50 pt)", fontsize=9)
    for i, (weight, level) in enumerate(((0.20, 112), (0.35, 144), (0.50, 192))):
        y = 552 + i * 15
        page.draw_line((SAMPLE_START, y), (width-SAMPLE_START, y), width=weight, color=gray(level))
    page.insert_text((SAMPLE_START, 620), "Tonal steps | labels give source gray values", fontsize=9)
    step = (width - 2 * SAMPLE_START) / len(TONE)
    for i, level in enumerate(TONE):
        x = SAMPLE_START + i * step
        page.draw_rect((x, 631, x + step - 5, 655), color=None, fill=gray(level))
        page.insert_text((x + 2, 668), str(level), fontsize=7)
    page.insert_text((SAMPLE_START, 712), "White control spans the empty region below the tone strip.", fontsize=8)
    return page

def make(out):
    for filename, pages in (("quality-a4.pdf", ["a4"]), ("quality-letter.pdf", ["letter"]),
                            ("quality-mixed.pdf", ["a4", "letter"])):
        with pymupdf.open() as doc:
            for page in pages:
                add_page(doc, page)
            doc.save(out / filename, no_new_id=True, deflate=True, garbage=4)

if __name__ == "__main__":
    make(Path(__file__).resolve().parent)