"""Makes the document samples in testing/src/main/assets/documents.

Everything in them is made up. The PDFs come from other programs than the one Ta7weel uses, as the user's will.
The tests use the committed files. Run this again only to add a sample, and look at what it makes:

    pip install reportlab==5.2.0 pikepdf==10.18.5 pillow==13.0.0
    python3 testing/samples/make_documents.py
"""

import io
import pathlib

import pikepdf
from PIL import Image, ImageDraw
from reportlab.lib.colors import HexColor
from reportlab.lib.pagesizes import A4
from reportlab.lib.utils import ImageReader
from reportlab.pdfgen import canvas

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "testing/src/main/assets/documents"
OPEN_PASSWORD = "open-me"
OWNER_PASSWORD = "owner-only"

MIXED = """Ta7weel تحويل

هذا ملف نصي قصير لاختبار الحروف العربية المتصلة.
This is a short text file with English and Arabic.
اسم التطبيق Ta7weel ويعمل على Android 10 وما بعده.
The word مرحبا means hello, and شكرا means thank you.
الأرقام: 123 و ٤٥٦، والتاريخ 2026-07-15.
السعر 12.50 ريال (شامل الضريبة 5%).
Email: someone@example.com، الهاتف: +968 0000 0000
لا إله إلا الله، الله، لأن، الآن، مُشَكَّلٌ
"""

MARKDOWN = """# Trip notes ملاحظات

A paragraph with **bold**, *italic*, ~~struck out~~ and `code`.
It goes on in the next line. A [link](https://example.com/page) has its address behind it.

## قائمة المشتريات

- خبز و**حليب**
- Coffee
  1. Dark
  2. فاتح
- تمر

> A quotation. اقتباس قصير.
>
> > Inside another one.

| Item | السعر | Count |
|:-----|------:|:-----:|
| Bread خبز | 0.500 | 2 |
| Dates تمر | 1.250 | 1 |

```
fun main() {
    println("Hello")   // مرحبا
}
```

---

![A picture of a harbour](https://example.com/harbour.jpg)
"""

CSV = """الاسم,City,Amount,ملاحظة
سالم,Muscat,"1,250.50",دفع نقدا
Dana,صلالة,300,"Said ""later"", and left"
مريم,Sohar,45,
"""

HTML = """<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="utf-8">
<title>Report</title>
<style>h1 { color: #0b6b57 } td { border: 1px solid #888; padding: 4px }</style>
</head>
<body>
<h1>تقرير قصير Report</h1>
<p>هذه صفحة ويب محفوظة على الهاتف، with some English inside.</p>
<table><tr><td>المبلغ</td><td>120</td></tr><tr><td>Total</td><td>٣٤٠</td></tr></table>
<p dir="ltr">A last line in English.</p>
</body>
</html>
"""


def draw_page(page: canvas.Canvas, number: int, color: str) -> None:
    """A different colour in each corner tells how a page is turned."""
    width, height = A4
    page.setFillColor(HexColor(color))
    page.rect(40, height - 160, width - 80, 100, fill=1, stroke=0)
    page.setFillColor(HexColor("#202020"))
    page.rect(40, 40, 60, 60, fill=1, stroke=0)
    page.setFont("Helvetica-Bold", 40)
    page.drawString(60, height - 260, f"Page {number}")
    page.setFont("Helvetica", 12)
    page.drawString(60, height - 300, f"Only page {number} has the word {WORDS[number - 1]}.")


WORDS = ["apple", "banana", "cherry", "date", "elder"]
COLORS = ["#c0392b", "#2471a3", "#1e8449", "#b7950b", "#6c3483"]


def pages(count: int, extras: bool) -> bytes:
    data = io.BytesIO()
    page = canvas.Canvas(data, pagesize=A4, invariant=1)
    page.setTitle("Sample")
    for number in range(1, count + 1):
        draw_page(page, number, COLORS[number - 1])
        if extras:
            page.bookmarkPage(f"p{number}")
            page.addOutlineEntry(f"Chapter {WORDS[number - 1]}", f"p{number}", level=0)
            page.acroForm.textfield(
                name=f"field-{WORDS[number - 1]}", x=60, y=300, width=200, height=24, value=f"filled {number}"
            )
            if number == 1:
                page.linkRect("", f"p{count}", (60, 200, 200, 230))
                page.linkURL("https://example.com/", (60, 160, 200, 190))
        page.showPage()
    page.save()
    return data.getvalue()


def scanned() -> bytes:
    """What a scanner makes: a picture of text, and no text."""
    picture = Image.new("L", (827, 1169), 245)
    pen = ImageDraw.Draw(picture)
    for line in range(20):
        pen.rectangle((90, 120 + line * 45, 700 - line % 4 * 70, 132 + line * 45), fill=60)
    jpeg = io.BytesIO()
    picture.save(jpeg, "JPEG", quality=60)
    data = io.BytesIO()
    page = canvas.Canvas(data, pagesize=A4, invariant=1)
    page.drawImage(ImageReader(jpeg), 0, 0, *A4)
    page.showPage()
    page.save()
    return data.getvalue()


def protected(data: bytes, encryption: pikepdf.Encryption) -> bytes:
    result = io.BytesIO()
    with pikepdf.open(io.BytesIO(data)) as pdf:
        pdf.save(result, encryption=encryption)
    return result.getvalue()


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    three, five = pages(3, extras=False), pages(5, extras=True)
    nothing = pikepdf.Permissions(
        accessibility=False,
        extract=False,
        modify_annotation=False,
        modify_assembly=False,
        modify_form=False,
        modify_other=False,
        print_lowres=False,
        print_highres=False,
    )
    # New programs put the list of objects into a stream of its own, and that is another way to read a file.
    modern = io.BytesIO()
    with pikepdf.open(io.BytesIO(three)) as pdf:
        pdf.save(modern, object_stream_mode=pikepdf.ObjectStreamMode.generate, linearize=True)
    files = {
        "three-pages.pdf": three,
        "three-pages-modern.pdf": modern.getvalue(),
        "five-pages.pdf": five,
        "scanned.pdf": scanned(),
        "locked.pdf": protected(three, pikepdf.Encryption(user=OPEN_PASSWORD, owner=OWNER_PASSWORD, R=6)),
        "locked-old.pdf": protected(
            three, pikepdf.Encryption(user=OPEN_PASSWORD, owner=OWNER_PASSWORD, R=3, aes=False, metadata=False)
        ),
        "restricted.pdf": protected(three, pikepdf.Encryption(user="", owner=OWNER_PASSWORD, R=6, allow=nothing)),
        "cut-off.pdf": five[: len(five) * 2 // 3],
        "not-a-pdf.pdf": b"This is only a line of text with the name of a PDF.\n",
        "mixed.txt": MIXED.encode(),
        "mixed-1256.txt": MIXED.splitlines()[2].encode("cp1256"),
        "notes.md": MARKDOWN.encode(),
        "table.csv": CSV.encode(),
        "page.html": HTML.encode(),
    }
    for name, content in files.items():
        (OUT / name).write_bytes(content)
        print(f"{name}: {len(content)} bytes")


if __name__ == "__main__":
    main()
