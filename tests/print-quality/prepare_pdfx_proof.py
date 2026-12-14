"""Create a local 300 dpi sRGB proof for a PDF/X job with a CMYK output intent."""
import argparse
from io import BytesIO
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

from PIL import Image, ImageCms
from pypdf import PdfReader
import pymupdf


def profile(reader):
    profiles = []
    if "/OutputIntents" not in reader.root_object:
        raise ValueError("Expected one embedded PDF/X CMYK output profile.")
    for ref in reader.root_object["/OutputIntents"]:
        item = ref.get_object()
        if item.get("/S") == "/GTS_PDFX" and "/DestOutputProfile" in item:
            data = item["/DestOutputProfile"].get_data()
            if data[16:20] == b"CMYK":
                profiles.append(data)
    if len(profiles) != 1:
        raise ValueError("Expected one embedded PDF/X CMYK output profile.")
    return profiles[0]


def make(source, destination):
    if destination.exists() or destination.suffix.lower() != ".pdf":
        raise ValueError("Choose a new output PDF. Existing files are never replaced.")
    reader = PdfReader(source)
    if reader.is_encrypted or not reader.pages:
        raise ValueError("Expected a readable, unencrypted PDF.")
    embedded = profile(reader)
    srgb = ImageCms.createProfile("sRGB")
    worker = Path(__file__).with_suffix(".cjs")
    with TemporaryDirectory() as tmp, pymupdf.open() as result:
        subprocess.run(["node", str(worker), str(source.resolve()), tmp], check=True)
        if len(list(Path(tmp).glob("page-*.tif"))) != len(reader.pages):
            raise ValueError("Incomplete separation output.")
        for n in range(1, len(reader.pages)+1):
            with Image.open(Path(tmp)/f"page-{n:02d}.tif") as image:
                if image.mode != "CMYK":
                    raise ValueError(f"Unexpected raster on page {n}")
                # Composite images with spot plates may lack the TIFF profile tag.
                icc = image.info.get("icc_profile") or embedded
                rgb = ImageCms.profileToProfile(
                    image, BytesIO(icc), srgb, outputMode="RGB",
                    renderingIntent=ImageCms.Intent.RELATIVE_COLORIMETRIC,
                    flags=ImageCms.Flags.BLACKPOINTCOMPENSATION)
                page = result.new_page(width=image.width*72/300, height=image.height*72/300)
                pix = pymupdf.Pixmap(pymupdf.csRGB, rgb.width, rgb.height, rgb.tobytes(), False)
                page.insert_image(page.rect, pixmap=pix)
                del pix, rgb
        data = result.tobytes(deflate=True, garbage=3)
    with pymupdf.open(stream=data, filetype="pdf") as check:
        if len(check) != len(reader.pages) or any(len(p.get_images()) != 1 for p in check):
            raise ValueError("Incomplete proof")
    with destination.open("xb") as stream:
        stream.write(data)
    print(f"Created {len(reader.pages)} raster pages. Check the proof before printing.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    make(args.source, args.destination)
