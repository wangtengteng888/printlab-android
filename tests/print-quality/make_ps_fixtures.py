"""Generate PostScript regression PDFs from the shared print-quality specimen."""
from pathlib import Path
import sys

import pymupdf

base = Path(__file__).resolve().parent
support = Path(sys.argv[1]).resolve() if len(sys.argv) > 1 else base
sys.path.insert(0, str(support))
from make_fixtures import SAMPLE_START, add_page

# These three DeviceRGB patches all have Rec. 601 luma within one level.
PATCHES = ((208, 31, 51), (23, 127, 44), (31, 86, 232), (0, 0, 0), (255, 255, 255))
PATCH_TOP = 738
PATCH_BOTTOM = 755

def patch_rect(width, index):
    step = (width - 2 * SAMPLE_START) / len(PATCHES)
    x = SAMPLE_START + index * step
    return pymupdf.Rect(x, PATCH_TOP, x + step - 5, PATCH_BOTTOM)

def load_controls():
    for filename, papers in (("ps-color-a4.pdf", ("a4",)), ("ps-color-letter.pdf", ("letter",)),
                             ("ps-color-mixed.pdf", ("a4", "letter"))):
        with pymupdf.open() as document:
            for paper in papers:
                page = add_page(document, paper)
                page.insert_text((SAMPLE_START, 733), "Equal-luminance hues | red, green, blue, black, white", fontsize=8)
                for index, color in enumerate(PATCHES):
                    page.draw_rect(patch_rect(page.rect.width, index), color=None, fill=tuple(c / 255 for c in color))
            document.save(base / filename, no_new_id=True, deflate=True, garbage=4)

if __name__ == "__main__":
    load_controls()