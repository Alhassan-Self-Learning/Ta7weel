"""Makes the picture samples in testing/src/main/assets/samples, and the large one for the tests of the app.

They are drawn here, so nobody else has rights in them and no real person or place is in them. The tests use the
committed files. Run this again only to add a sample, and look at what it makes:

    pip install pillow==13.0.0 pillow-heif==1.9.0
    python3 testing/samples/make_samples.py
"""

import base64
import io
import math
import pathlib
import struct

import pillow_heif
from PIL import Image, ImageCms, ImageDraw, ImageFilter, TiffImagePlugin

pillow_heif.register_heif_opener()

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "testing/src/main/assets/samples"
LARGE = ROOT / "app/src/androidTest/assets/large-photo.jpg"
WIDTH, HEIGHT = 640, 480

# A point in the middle of the Arabian Sea.
LATITUDE = ((15.0, 30.0, 0.0), "N")
LONGITUDE = ((65.0, 15.0, 0.0), "E")
SERIAL_NUMBER = "SERIAL-0001"


def photo() -> Image.Image:
    """Looks like a photo to an encoder, and different from every side and in a mirror."""
    picture = Image.new("RGB", (WIDTH, HEIGHT))
    pixels = picture.load()
    for y in range(HEIGHT):
        for x in range(WIDTH):
            across, down = x / WIDTH, y / HEIGHT
            wave = 12 * math.sin(x / 9) * math.cos(y / 13)
            pixels[x, y] = (
                round(60 + 150 * across + wave),
                round(90 + 110 * (1 - down) + wave),
                round(190 - 120 * across * down + wave),
            )
    draw = ImageDraw.Draw(picture)
    draw.ellipse((60, 50, 200, 190), fill=(240, 200, 70))
    draw.polygon([(330, 420), (470, 150), (610, 420)], fill=(40, 90, 60))
    draw.rectangle((90, 300, 250, 420), fill=(170, 50, 50))
    draw.rectangle((150, 350, 190, 420), fill=(60, 30, 30))
    return picture.filter(ImageFilter.GaussianBlur(1))


def details(picture: Image.Image, orientation: int = 1) -> Image.Exif:
    """Everything a phone writes into a photo, and some that name the owner."""
    exif = Image.Exif()
    exif[0x010F] = "Ta7weel"  # Make
    exif[0x0110] = "Sample camera"  # Model
    exif[0x0112] = orientation
    exif[0x0132] = "2026:07:15 18:30:45"  # Date
    exif[0x013B] = "Sample owner"  # Artist
    exif[0x8769] = {
        0x829A: TiffImagePlugin.IFDRational(1, 125),  # Exposure time
        0x829D: TiffImagePlugin.IFDRational(18, 10),  # Aperture
        0x8827: 200,  # Sensitivity
        0x9003: "2026:07:15 18:30:45",
        0x9011: "+04:00",
        0x927C: b"maker note with a place",
        0xA431: SERIAL_NUMBER,
    }
    exif[0x8825] = {1: LATITUDE[1], 2: LATITUDE[0], 3: LONGITUDE[1], 4: LONGITUDE[0], 5: 0, 6: 12.0}
    return exif


XMP = b"""<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
<rdf:Description xmlns:exif="http://ns.adobe.com/exif/1.0/" exif:GPSLatitude="15,30.0N" exif:GPSLongitude="65,15.0E"/>
</rdf:RDF></x:xmpmeta>"""

# How a camera stores a picture that has to be shown with each orientation.
STORED = {
    2: Image.Transpose.FLIP_LEFT_RIGHT,
    3: Image.Transpose.ROTATE_180,
    4: Image.Transpose.FLIP_TOP_BOTTOM,
    5: Image.Transpose.TRANSPOSE,
    6: Image.Transpose.ROTATE_90,
    7: Image.Transpose.TRANSVERSE,
    8: Image.Transpose.ROTATE_270,
}


def display_p3() -> bytes:
    """A colour profile with the wider red, green and blue of new phones."""

    def fixed(value: float) -> bytes:
        return struct.pack(">i", round(value * 65536))

    def xyz(*values: float) -> bytes:
        return b"XYZ \0\0\0\0" + b"".join(map(fixed, values))

    curve = b"para\0\0\0\0\0\3\0\0" + b"".join(map(fixed, (2.4, 1 / 1.055, 0.055 / 1.055, 1 / 12.92, 0.04045)))
    name = "Display P3".encode("utf-16-be")
    text = b"mluc\0\0\0\0" + struct.pack(">II2s2sII", 1, 12, b"en", b"US", len(name), 28) + name
    tags = {
        b"desc": text,
        b"cprt": text,
        b"wtpt": xyz(0.9642, 1.0, 0.8249),
        b"rXYZ": xyz(0.51512, 0.24120, -0.00105),
        b"gXYZ": xyz(0.29198, 0.69225, 0.04189),
        b"bXYZ": xyz(0.15710, 0.06657, 0.78407),
        b"rTRC": curve,
        b"gTRC": curve,
        b"bTRC": curve,
    }
    table, data = b"", b""
    start = 128 + 4 + 12 * len(tags)
    for tag, value in tags.items():
        table += tag + struct.pack(">II", start + len(data), len(value))
        data += value + b"\0" * (-len(value) % 4)
    size = start + len(data)
    header = struct.pack(
        ">I4sI4s4s4s12s4s4sI4s4sQI12s4s44s",
        size, b"\0\0\0\0", 0x04300000, b"mntr", b"RGB ", b"XYZ ", b"\7\xea\0\1\0\1\0\0\0\0\0\0", b"acsp",
        b"\0\0\0\0", 0, b"\0\0\0\0", b"\0\0\0\0", 0, 0, fixed(0.9642) + fixed(1.0) + fixed(0.8249), b"\0\0\0\0",
        b"\0" * 44,
    )
    return header + struct.pack(">I", len(tags)) + table + data


def see_through() -> Image.Image:
    picture = Image.new("RGBA", (320, 240), (0, 0, 0, 0))
    draw = ImageDraw.Draw(picture)
    draw.rectangle((40, 40, 160, 200), fill=(200, 40, 40, 255))
    draw.rectangle((160, 40, 280, 200), fill=(40, 40, 200, 128))
    return picture


def moving() -> list[Image.Image]:
    frames = []
    for index, color in enumerate([(200, 60, 50), (60, 170, 80), (50, 80, 190)]):
        frame = Image.new("RGB", (160, 120), color)
        ImageDraw.Draw(frame).rectangle((20 + 40 * index, 40, 50 + 40 * index, 80), fill="white")
        frames.append(frame)
    return frames


DRAWING = """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE svg PUBLIC "-//W3C//DTD SVG 1.1//EN" "http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd" [
  <!ENTITY ns_svg "http://www.w3.org/2000/svg">
]>
<svg xmlns="&ns_svg;" xmlns:xlink="http://www.w3.org/1999/xlink" width="64" height="48" viewBox="0 0 64 48">
  <style>.house { fill: #aa3232 }</style>
  <defs>
    <linearGradient id="sky" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#3cc8be"/><stop offset="1" stop-color="#3c5abe"/>
    </linearGradient>
  </defs>
  <rect width="48" height="48" fill="url(#sky)"/>
  <circle cx="13" cy="12" r="7" fill="#f0c846"/>
  <rect class="house" x="9" y="30" width="16" height="12"/>
  <image x="50" y="2" width="12" height="12" xlink:href="https://example.org/tracker.png"/>
</svg>
"""


def photo_in_drawing(picture: Image.Image) -> str:
    """The same photo as an SVG. It is inside of the file, because nothing outside of it is loaded."""
    packed = io.BytesIO()
    picture.save(packed, "JPEG", quality=88)
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" '
        f'width="{WIDTH}" height="{HEIGHT}"><image width="{WIDTH}" height="{HEIGHT}" '
        f'xlink:href="data:image/jpeg;base64,{base64.b64encode(packed.getvalue()).decode()}"/></svg>\n'
    )


def for_other_engines(save, picture: Image.Image) -> None:
    """What Android does not open: TIFF, as scanners and phones write it, and an SVG."""
    save("photo.tiff", picture, compression="tiff_lzw")
    save("turned.tiff", picture.transpose(STORED[6]), compression="tiff_adobe_deflate", tiffinfo={0x0112: 6})
    save("see-through.tiff", see_through(), compression="tiff_lzw")
    save("jpeg-inside.tiff", picture, compression="jpeg")
    (OUT / "drawing.svg").write_text(DRAWING, encoding="utf-8")
    (OUT / "photo.svg").write_text(photo_in_drawing(photo()), encoding="utf-8")


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    picture = photo()

    def save(name: str, image: Image.Image, **options) -> None:
        image.save(OUT / name, **options)

    save("photo.jpg", picture, quality=88)
    save("photo.png", picture.quantize(256, dither=Image.Dither.NONE).convert("RGB"), optimize=True)
    save("photo.webp", picture, quality=85)
    save("photo.heic", picture, quality=80)
    save("photo.avif", picture, quality=80)
    save("photo.gif", picture.quantize(256, dither=Image.Dither.NONE))
    save("photo.bmp", picture.resize((WIDTH // 2, HEIGHT // 2)))

    small = picture.resize((WIDTH // 2, HEIGHT // 2))
    for orientation, transpose in STORED.items():
        save(f"turned-{orientation}.jpg", small.transpose(transpose), quality=80, exif=details(small, orientation))

    save("details.jpg", picture, quality=85, exif=details(picture), xmp=XMP)
    save("details.png", small.quantize(64), exif=details(small))
    save("details.webp", small, quality=80, exif=details(small), xmp=XMP)
    save("details.heic", small, quality=80, exif=details(small), xmp=XMP)
    save("turned.heic", small.transpose(STORED[6]), quality=80, exif=details(small, 6).tobytes())

    red = Image.new("RGB", (320, 240), (255, 0, 0))
    save("wide-color.jpg", red, quality=95, icc_profile=display_p3())
    save("gray.jpg", picture.convert("L"), quality=85)
    save("progressive.jpg", picture, quality=85, progressive=True)
    save("cmyk.jpg", small.convert("CMYK"), quality=85)
    save("see-through.png", see_through())
    save("see-through.webp", see_through(), lossless=True)
    palette = Image.new("P", (320, 240), 0)
    palette.putpalette([0, 0, 0, 200, 40, 40])
    ImageDraw.Draw(palette).rectangle((40, 40, 160, 200), fill=1)
    save("see-through-palette.png", palette, transparency=0)
    for_other_engines(save, small)
    first, *others = moving()
    save("moving.gif", first, save_all=True, append_images=others, duration=200, loop=0)
    save("moving.webp", first, save_all=True, append_images=others, duration=200, loop=0)

    whole = io.BytesIO()
    picture.save(whole, "JPEG", quality=88)
    (OUT / "cut-off.jpg").write_bytes(whole.getvalue()[: len(whole.getvalue()) // 3])
    (OUT / "empty.jpg").write_bytes(b"")
    (OUT / "wrong-name.jpg").write_bytes((OUT / "photo.png").read_bytes())
    (OUT / "not-a-picture.jpg").write_bytes(b"\xff\xd8\xff\xe0" + bytes(range(256)) * 8)

    # 48 megapixels, taken with the phone upright, which needs the most memory.
    LARGE.parent.mkdir(parents=True, exist_ok=True)
    large = small.transpose(STORED[6]).resize((6000, 8000), Image.Resampling.BICUBIC)
    large.save(LARGE, quality=60, exif=details(large, 6))

    ImageCms.ImageCmsProfile(io.BytesIO(display_p3()))
    for file in sorted(OUT.iterdir()):
        print(f"{file.stat().st_size:>8} {file.name}")


if __name__ == "__main__":
    main()
