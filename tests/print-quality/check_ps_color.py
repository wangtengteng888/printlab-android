"""Validate actual USB PostScript bytes and independently rendered paper pixels."""
import argparse
from hashlib import sha256
import json
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory

import numpy as np
from PIL import Image, ImageDraw
import pymupdf

from make_fixtures import CHARTS, FRAME, HORIZONTAL, SAMPLE_START, TEXT, TONE, VERTICAL
from make_ps_fixtures import PATCHES, patch_rect

DPI = 300
RE_PAGE = re.compile(rb"^%%Page:\s+(\d+)\s+(\d+)", re.M)
RE_MEDIA = re.compile(rb"/PageSize\s*\[\s*(\d+)\s+(\d+)\s*\]")
RE_BPC = re.compile(rb"/BitsPerComponent\s+(\d+)")
RE_IMAGE = re.compile(rb"/Width\s+(\d+)\s+/Height\s+(\d+)")
RE_FALLBACK_IMAGE = re.compile(rb"^\s*(\d+)\s+(\d+)\s+(\d+)\s+\[\d", re.M)

def unpack_level2_image(page, raster, samples):
    marker = b"/RunLengthDecode filter >> image"
    start = page.index(marker) + len(marker)
    packed = bytes.fromhex(page[start:page.index(b">", start)].decode("ascii"))
    raw = bytearray()
    cursor = 0
    while cursor < len(packed):
        control = packed[cursor]
        cursor += 1
        if control == 128:
            break
        if control <= 127:
            count = control + 1
            raw.extend(packed[cursor:cursor + count])
            cursor += count
        else:
            raw.extend(bytes([packed[cursor]]) * (257 - control))
            cursor += 1
    width, height = raster
    if control != 128 or cursor != len(packed) or len(raw) != width * height * samples:
        raise ValueError("Malformed PostScript RunLength image or premature end")
    points = np.frombuffer(raw, dtype=np.uint8).reshape(height, width, samples)
    return len(raw), points
def wire_pages(job):
    ps = job[job.index(b"%!PS-Adobe"):]
    starts = list(RE_PAGE.finditer(ps))
    for i, start in enumerate(starts):
        end = starts[i + 1].start() if i + 1 < len(starts) else len(ps)
        page = ps[start.start():end]
        media = RE_MEDIA.search(page)
        if not media:
            raise ValueError("Missing PostScript page geometry")
        image = RE_IMAGE.search(page)
        depth = RE_BPC.search(page)
        if not image or not depth:
            image = RE_FALLBACK_IMAGE.search(page)
            if not image:
                raise ValueError("Missing PostScript image description")
            raster = list(map(int, image.groups()[:2]))
            bits = int(image[3])
        else:
            raster, bits = list(map(int, image.groups())), int(depth[1])
        space = "rgb" if b"/DeviceRGB" in page else "gray"
        unpacked_bytes = None
        if bits == 8 and b"/ASCIIHexDecode filter /RunLengthDecode filter" in page:
            unpacked_bytes, _ = unpack_level2_image(page, raster, 3 if space == "rgb" else 1)
        yield {
            "sequence": int(start[1]), "ordinal": int(start[2]), "paper_pt": list(map(int, media.groups())),
            "raster_px": raster, "bits_per_component": bits,
            "space": space, "independently_decoded_image_bytes": unpacked_bytes,
        }

def trace(signal):
    jumps = np.flatnonzero(np.diff(np.r_[False, ~signal, False]))
    return round(float(signal.mean()), 4), int((jumps[1::2] - jumps[::2]).max(initial=0))

def counters(ink):
    white = Image.fromarray(np.where(ink, 0, 255).astype(np.uint8)).copy()
    w, h = white.size
    for corner in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
        ImageDraw.floodfill(white, corner, 127)
    total = 0
    while True:
        ys, xs = np.where(np.asarray(white) == 255)
        if not len(xs):
            return total
        corner = (int(xs[0]), int(ys[0]))
        ImageDraw.floodfill(white, corner, 128)
        total += int(np.count_nonzero(np.asarray(white) == 128) >= 6)
        ImageDraw.floodfill(white, corner, 127)

def inspect(page, path, wire, mode):
    with Image.open(path) as im:
        rgb = np.asarray(im.convert("RGB"))
        gray = np.asarray(im.convert("L"))
    h, w = gray.shape
    pw, ph = page.rect.width, page.rect.height
    sx, sy = w / pw, h / ph
    x, y = lambda pt: round(pt * sx), lambda pt: round(pt * sy)
    fail = []
    def guard(condition, label):
        if not condition:
            fail.append(label)
    width, height = wire["paper_pt"]
    guard(abs(width - pw) <= 1 and abs(height - ph) <= 1, "wire paper dimensions")
    guard(abs(w - pw * DPI / 72) <= 1 and abs(h - ph * DPI / 72) <= 1, "rendered paper dimensions")
    guard(wire["bits_per_component"] == 8 and wire["space"] == mode, "8-bit " + mode + " wire mode")
    guard(max(abs(v - p * DPI / 72) for v, p in zip(wire["raster_px"], wire["paper_pt"])) <= 1, "300-dpi raster dimensions")

    def band(line, start, end, vertical=False, limit=245):
        if vertical:
            return trace((gray[y(start):y(end), x(line)-4:x(line)+5] < limit).any(axis=1))
        return trace((gray[y(line)-4:y(line)+5, x(start):x(end)] < limit).any(axis=0))
    frame = [band(p, FRAME + 4, pw - FRAME - 4, limit=120) for p in (FRAME, ph - FRAME)]
    frame += [band(p, FRAME + 4, ph - FRAME - 4, True, 120) for p in (FRAME, pw - FRAME)]
    guard(all(v >= .99 and n <= 6 for v, n in frame), "black frame continuity and position")

    axes, grids, curves = [], [], []
    left, right = SAMPLE_START, pw - SAMPLE_START
    for top, bottom, _, _, _ in CHARTS:
        axes += [band(v, left + 4, right - 4) for v in (top, bottom)]
        axes += [band(v, top + 4, bottom - 4, True) for v in (left, right)]
        grids += [band(top + p * (bottom - top), left + 4, right - 4) for p in HORIZONTAL]
        grids += [band(left + p * (right - left), top + 4, bottom - 4, True) for p in VERTICAL]
        xs = np.arange(x(left + 5), x(right - 5))
        frac = (xs - x(left)) / (x(right) - x(left))
        ys = np.rint(y(top) + (0.55 - 0.20 * np.sin(frac * 12) - 0.09 * frac) * (bottom - top) * sy).astype(int)
        curves.append(trace((gray[ys[:, None] + np.arange(-4, 5), xs[:, None]] < 120).any(axis=1)))
    guard(all(v >= .98 and n <= 8 for v, n in axes), "gray axes")
    guard(all(v >= .98 and n <= 8 for v, n in grids), "gray chart grids")
    guard(all(v >= .97 and n <= 8 for v, n in curves), "dark chart curves")
    rules = [band(552 + i * 15, left + 4, right - 4) for i in range(3)]
    guard(all(v >= .98 and n <= 8 for v, n in rules), "fine vector rules")

    text = []
    for baseline, size, _, sample in TEXT:
        cells = []
        for i, char in enumerate(sample):
            if char.strip():
                a = left + size * .6 * i
                cell = gray[y(baseline-size-1):y(baseline+2), x(a+size*.06):x(a+size*.54)] < 170
                cells.append(float(cell.mean()))
        strip = gray[y(baseline-size-2):y(baseline+3), x(left-2):x(left+len(sample)*size*.6+2)] < 170
        holes = counters(strip)
        visible = float(np.mean(np.asarray(cells) >= .025))
        text.append(dict(pt=size, counters=holes, glyph_fraction=visible, max_cell_ink=max(cells)))
        guard(visible >= .95 and holes >= 7 and max(cells) <= .70, f"{size}-pt text")

    step = (right - left) / len(TONE)
    tones = [int(np.median(gray[y(636):y(650), x(left+i*step+4):x(left+(i+1)*step-9)])) for i in range(len(TONE))]
    guard(all(abs(a-b) <= 8 for a, b in zip(tones, TONE)), "grayscale steps")
    guard(np.all(rgb[y(681):y(704), x(left):x(right)] == 255), "unprinted white area")
    hues = []
    for i, src in enumerate(PATCHES):
        box = patch_rect(pw, i)
        rgb_patch = rgb[y(box.y0+3):y(box.y1-3), x(box.x0+5):x(box.x1-5)]
        measured = [int(c) for c in np.median(rgb_patch, axis=(0, 1))]
        hues.append(measured)
        if mode == "rgb":
            goal = src
        else:
            level = round(sum(a*b for a,b in zip(src, (.299, .587, .114))))
            goal = (level,)*3
        guard(max(abs(a-b) for a,b in zip(measured, goal)) <= 10, f"{mode} patch {i+1}")
    return dict(wire=wire, paper_pixels=[w,h], frame=frame, axes=axes, grids=grids, curves=curves,
                rules=rules, text=text, grayscale=tones, patches=hues, failures=fail)

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pdf", type=Path)
    parser.add_argument("job", type=Path)
    parser.add_argument("--mode", choices=("color", "gray"), required=True)
    parser.add_argument("--output", type=Path, required=True)
    engine = parser.add_mutually_exclusive_group(required=True)
    engine.add_argument("--ghost")
    engine.add_argument("--wasm", type=Path)
    args = parser.parse_args()
    job = args.job.read_bytes()
    mode = "rgb" if args.mode == "color" else "gray"
    with TemporaryDirectory(prefix="printlab-ps-check-") as temp, pymupdf.open(args.pdf) as doc:
        directory = Path(temp)
        if args.wasm:
            subprocess.run(["node", str(args.wasm), str(args.job), str(directory)], check=True)
        else:
            subprocess.run([args.ghost, "-q", "-dSAFER", "-dBATCH", "-dNOPAUSE", "-sDEVICE=png16m", "-r300",
                            f"-sOutputFile={directory/'page-%02d.png'}", str(args.job)], check=True)
        pages = sorted(directory.glob("page-*.png"))
        headers = list(wire_pages(job))
        if len(doc) != len(pages) or len(doc) != len(headers):
            raise ValueError(f"Page count mismatch: source {len(doc)}, rendered {len(pages)}, PS {len(headers)}")
        reports = []
        for i, (page, image, header) in enumerate(zip(doc, pages, headers, strict=True), 1):
            report = inspect(page, image, header, mode)
            if header["sequence"] != i or header["ordinal"] != i:
                report["failures"].append("PostScript page order")
            reports.append(report)
    result = dict(input_pdf_sha256=sha256(args.pdf.read_bytes()).hexdigest(),
                  job_bytes=len(job), job_sha256=sha256(job).hexdigest(), mode=args.mode, pages=reports)
    result["passed"] = all(not p["failures"] for p in reports)
    args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    for i, page in enumerate(reports, 1):
        print(f"page {i}:", ", ".join(page["failures"]) or "PASS")
    return 0 if result["passed"] else 1

if __name__ == "__main__":
    raise SystemExit(main())