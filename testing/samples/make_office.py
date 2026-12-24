"""Makes the Office samples in testing/src/main/assets/office.

Everything in them is made up. They come from three writers: python-docx and its relatives, LibreOffice, and Microsoft's
own format for locked files. The tests use the committed files. Run this again only to add a sample, and look at what it
makes:

    pip install python-docx==1.2.0 python-pptx==1.0.2 openpyxl==3.1.5 msoffcrypto-tool==6.1.2
    python3 testing/samples/make_office.py      # needs soffice of LibreOffice 24.2 or later
"""

import datetime
import io
import pathlib
import re
import subprocess
import tempfile
import zipfile

import docx
import openpyxl
import pptx
from docx.enum.text import WD_BREAK
from docx.opc.constants import RELATIONSHIP_TYPE
from docx.opc.packuri import PackURI
from docx.opc.part import Part
from docx.oxml import OxmlElement, parse_xml
from docx.oxml.ns import qn
from openpyxl.chart import PieChart, Reference
from openpyxl.chart.label import DataLabel, DataLabelList
from openpyxl.comments import Comment
from msoffcrypto.format.ooxml import OOXMLFile
from openpyxl.styles import Font
from openpyxl.utils import get_column_letter
from PIL import Image
from pptx.util import Inches

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "testing/src/main/assets/office"
PASSWORD = "open-me"
WORD = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
NAMESPACES = (
    f'xmlns:w="{WORD}" '
    'xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006" '
    'xmlns:wps="http://schemas.microsoft.com/office/word/2010/wordprocessingShape" '
    'xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" '
    'xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
    'xmlns:v="urn:schemas-microsoft-com:vml" '
    'xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math"'
)
DAY = datetime.datetime(2026, 7, 15, 14, 30)


def xml(text: str):
    return parse_xml(re.sub(r"^<[\w:]+", lambda name: f"{name[0]} {NAMESPACES}", text))


def right_to_left(paragraph):
    paragraph._p.get_or_add_pPr().append(OxmlElement("w:bidi"))
    for run in paragraph.runs:
        run._r.get_or_add_rPr().append(OxmlElement("w:rtl"))
    return paragraph


def add_link(document, paragraph, text: str, address: str) -> None:
    link = OxmlElement("w:hyperlink")
    link.set(qn("r:id"), document.part.relate_to(address, RELATIONSHIP_TYPE.HYPERLINK, is_external=True))
    run = OxmlElement("w:r")
    words = OxmlElement("w:t")
    words.text = text
    run.append(words)
    link.append(run)
    paragraph._p.append(link)


def add_footnotes(document, texts: list[str]) -> None:
    notes = "".join(
        f'<w:footnote w:id="{number}"><w:p><w:r><w:footnoteRef/></w:r>'
        f'<w:r><w:t xml:space="preserve"> {text}</w:t></w:r></w:p></w:footnote>'
        for number, text in enumerate(texts, 2)
    )
    part = Part(
        PackURI("/word/footnotes.xml"),
        "application/vnd.openxmlformats-officedocument.wordprocessingml.footnotes+xml",
        f'<?xml version="1.0" encoding="UTF-8"?><w:footnotes xmlns:w="{WORD}">{notes}</w:footnotes>'.encode(),
        document.part.package,
    )
    document.part.relate_to(part, RELATIONSHIP_TYPE.FOOTNOTES)


def set_numbers(document) -> int:
    """A list as contracts have it: 1. and then 1.1 and then (a)."""
    numbering = document.part.numbering_part.element
    levels = "".join(
        f'<w:lvl w:ilvl="{level}"><w:start w:val="1"/><w:numFmt w:val="{kind}"/><w:lvlText w:val="{text}"/></w:lvl>'
        for level, (kind, text) in enumerate([("decimal", "%1."), ("decimal", "%1.%2"), ("lowerLetter", "(%3)")])
    )
    kind = xml(f'<w:abstractNum w:abstractNumId="90"><w:multiLevelType w:val="multilevel"/>{levels}</w:abstractNum>')
    numbering.insert(0, kind)
    numbering.append(xml('<w:num w:numId="90"><w:abstractNumId w:val="90"/></w:num>'))
    return 90


def number(paragraph, list_id: int, level: int) -> None:
    paragraph._p.get_or_add_pPr().append(
        xml(f'<w:numPr><w:ilvl w:val="{level}"/><w:numId w:val="{list_id}"/></w:numPr>')
    )


def report() -> docx.document.Document:
    document = docx.Document()
    document.core_properties.author = "Ta7weel samples"
    document.add_heading("Harbour report تقرير الميناء", 0)
    opening = document.add_paragraph("This report has ")
    opening.add_run("bold").bold = True
    opening.add_run(" and ")
    opening.add_run("italic").italic = True
    opening.add_run(" words, a note")
    opening._p.append(xml('<w:r><w:footnoteReference w:id="2"/></w:r>'))
    opening.add_run(" and a ")
    add_link(document, opening, "link", "https://example.com/harbour?a=1&b=2")
    opening.add_run(".")
    right_to_left(document.add_paragraph("هذا تقرير قصير عن الميناء، كُتب في 15 يوليو 2026."))

    document.add_heading("Goods البضائع", 1)
    for text, style in [
        ("Dates تمر", "List Bullet"),
        ("Medjool", "List Bullet 2"),
        ("Coffee", "List Bullet"),
    ]:
        document.add_paragraph(text, style=style)
    list_id = set_numbers(document)
    for text, level in [
        ("Terms الشروط", 0),
        ("Payment in 30 days", 1),
        ("by bank", 2),
        ("in cash", 2),
        ("Delivery", 1),
        ("Signatures", 0),
    ]:
        number(document.add_paragraph(text), list_id, level)

    document.add_heading("Prices", 2)
    table = document.add_table(rows=4, cols=3)
    for row, texts in enumerate(
        [("الصنف Item", "Price السعر", ""), ("", "Old", "New"), ("Dates", "1.250", "1.400"), ("Coffee", "", "3.000")]
    ):
        for column, text in enumerate(texts):
            table.cell(row, column).text = text
    table.cell(0, 1).merge(table.cell(0, 2)).text = "Price السعر"
    table.cell(0, 0).merge(table.cell(1, 0)).text = "الصنف Item"
    table.cell(3, 1).text = "two\nlines"
    inner = table.cell(2, 0).add_table(rows=1, cols=2)
    inner.cell(0, 0).text, inner.cell(0, 1).text = "A", "B"

    changes = document.add_paragraph("Changes: ")
    changes._p.append(
        xml('<w:ins w:id="1" w:author="Sample"><w:r><w:t xml:space="preserve">added </w:t></w:r></w:ins>')
    )
    changes._p.append(xml('<w:del w:id="2" w:author="Sample"><w:r><w:delText>DELETED</w:delText></w:r></w:del>'))
    changes.add_run("HIDDEN").font.hidden = True
    changes.add_run("end")
    document.add_comment(changes.runs, text="COMMENT", author="Sample")

    signs = document.add_paragraph("Tab:\there, line")
    signs.add_run().add_break(WD_BREAK.LINE)
    signs.add_run("break, box ")
    signs._p.append(xml('<w:r><w:sym w:font="Wingdings" w:char="F0FE"/></w:r>'))
    signs._p.append(xml('<w:r><w:t xml:space="preserve"> &lt;signs&gt; &amp; </w:t></w:r>'))
    signs._p.append(
        xml(
            "<m:oMath><m:f><m:num><m:r><m:t>a+b</m:t></m:r></m:num><m:den><m:r><m:t>2</m:t></m:r></m:den></m:f></m:oMath>"
        )
    )
    # New programs read the first part and old ones the second, and both say the same.
    box = "<w:txbxContent><w:p><w:r><w:t>In a text box</w:t></w:r></w:p></w:txbxContent>"
    document.add_paragraph("Beside a box")._p.append(
        xml(
            '<w:r><mc:AlternateContent><mc:Choice Requires="wps"><w:drawing><wp:inline><a:graphic><a:graphicData '
            'uri="http://schemas.microsoft.com/office/word/2010/wordprocessingShape">'
            f"<wps:wsp><wps:txbx>{box}</wps:txbx></wps:wsp></a:graphicData></a:graphic></wp:inline></w:drawing></mc:Choice>"
            f"<mc:Fallback><w:pict><v:textbox>{box}</v:textbox></w:pict></mc:Fallback></mc:AlternateContent></w:r>"
        )
    )
    last = document.add_paragraph("The end")
    last._p.append(xml('<w:r><w:footnoteReference w:id="3"/></w:r>'))
    add_footnotes(document, ["The first note", "ملاحظة ثانية"])
    return document


def only_picture() -> docx.document.Document:
    document = docx.Document()
    data = io.BytesIO()
    Image.new("RGB", (40, 30), "#2471a3").save(data, "PNG")
    data.seek(0)
    document.add_picture(data)
    return document


def slides():
    deck = pptx.Presentation()
    deck.core_properties.author = "Ta7weel samples"
    first = deck.slides.add_slide(deck.slide_layouts[0])
    first.placeholders[1].text = "A short talk\nعرض قصير"
    first.shapes.title.text = "Ships السفن"
    first.notes_slide.notes_text_frame.text = "NOTES OF THE SPEAKER"

    second = deck.slides.add_slide(deck.slide_layouts[1])
    second.shapes.title.text = "Points"
    body = second.placeholders[1].text_frame
    body.text = "One & <two>"
    inner = body.add_paragraph()
    inner.text, inner.level = "Deeper", 1
    arabic = body.add_paragraph()
    arabic.text = "نقطة عربية"
    arabic._p.get_or_add_pPr().set("rtl", "1")
    link = body.add_paragraph().add_run()
    link.text = "example.com"
    link.hyperlink.address = "https://example.com/"
    box = second.shapes.add_textbox(Inches(1), Inches(5), Inches(4), Inches(1)).text_frame
    box.text = "First step"
    box.add_paragraph().text = "Second step"
    for paragraph in box.paragraphs:
        steps = paragraph._p.get_or_add_pPr()
        steps.append(pptx.oxml.parse_xml(
            '<a:buAutoNum xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" type="arabicParenR"/>'
        ))
    hidden_box = second.shapes.add_textbox(Inches(1), Inches(6), Inches(4), Inches(1))
    hidden_box.text_frame.text = "HIDDEN BOX"
    hidden_box._element.nvSpPr.cNvPr.set("hidden", "1")

    hidden = deck.slides.add_slide(deck.slide_layouts[5])
    hidden.shapes.title.text = "HIDDEN SLIDE"
    hidden._element.set("show", "0")

    fourth = deck.slides.add_slide(deck.slide_layouts[5])
    fourth.shapes.title.text = "Table"
    table = fourth.shapes.add_table(3, 3, Inches(1), Inches(2), Inches(6), Inches(2)).table
    for row, texts in enumerate([("Ship سفينة", "2026", ""), ("", "In", "Out"), ("Noor نور", "5", "7")]):
        for column, text in enumerate(texts):
            table.cell(row, column).text = text
    table.cell(0, 1).merge(table.cell(0, 2))
    table.cell(0, 0).merge(table.cell(1, 0))
    group = fourth.shapes.add_group_shape()
    group.shapes.add_textbox(Inches(1), Inches(6), Inches(4), Inches(1)).text_frame.text = "In a group"
    return deck


def tables() -> openpyxl.Workbook:
    book = openpyxl.Workbook()
    book.properties.creator = "Ta7weel samples"
    sales = book.active
    sales.title = "المبيعات Sales"
    rows = [
        ["Day التاريخ", "Item الصنف", "Amount", "Share", "Paid", "Code", "Start", "Length", "Total"],
        [DAY.date(), "تمر، فاخر", 1250.5, 0.125, True, 42, DAY.time(), datetime.timedelta(hours=30, minutes=15), None],
        [DAY, 'Coffee "dark", 1 kg', 0.1 + 0.2, 1, False, 7, datetime.time(0, 5, 9), datetime.timedelta(seconds=59), None],
        [None, "two\nlines", -12345678.9, 0.0725, None, 12345, None, None, None],
        [datetime.date(1999, 12, 31), "  =not a formula", 1e-7, None, None, None, None, None, None],
    ]
    for row in rows:
        sales.append(row)
    for row in range(2, 5):
        sales.cell(row, 9).value = f"=C{row}*2"
        sales.cell(row, 4).number_format = "0.0%"
        sales.cell(row, 6).number_format = "00000"
        sales.cell(row, 8).number_format = "[h]:mm:ss"
    sales["A2"].number_format = "dd/mm/yyyy"
    sales["A3"].number_format = '[$-409]d "of" mmmm yyyy h:mm AM/PM'
    sales["A5"].number_format = "mmm-yy"
    sales["C2"].number_format = '#,##0.000 "ر.ع."'
    sales["C4"].number_format = '#,##0.00;[Red]"days" -0'
    sales["B5"].data_type = "s"
    sales["B7"] = "Merged مدمجة"
    sales.merge_cells("B7:D8")
    sales["B7"].comment = Comment("COMMENT", "Sample")
    sales["F7"] = "=1/0"
    sales["B7"].font = Font(bold=True)
    sales["A9"] = "In a hidden row"
    sales.row_dimensions[9].hidden = True

    book.create_sheet("Empty")
    book.create_sheet("Lists")["A1"] = "HIDDEN SHEET"
    book["Lists"].sheet_state = "hidden"
    small = book.create_sheet("Small")
    small["B2"] = "only cell"
    return book


def overflowing() -> openpyxl.Workbook:
    """A sheet that needs a little more than its paper, one that needs much more, and a chart."""
    book = openpyxl.Workbook()
    book.properties.creator = "Ta7weel samples"
    little = book.active
    little.title = "A little"
    wide = book.create_sheet("Wide")
    chart_sheet = book.create_sheet("Chart")
    for sheet in book:
        sheet.page_setup.paperSize = sheet.PAPERSIZE_A4
    for sheet, rows, columns in [(little, 50, 8), (wide, 20, 20)]:
        for row in range(1, rows + 1):
            for column in range(1, columns + 1):
                sheet.cell(row, column).value = row * column
        for column in range(1, columns + 1):
            sheet.column_dimensions[get_column_letter(column)].width = 11.5
    little["H3"].comment = Comment("ALWAYS SHOWN", "Sample", width=400, height=200)

    for row in [("Item", "Boxes"), ("Dates", 8), ("Coffee", 5), ("Salt", 3)]:
        chart_sheet.append(row)
    pie = PieChart()
    pie.add_data(Reference(chart_sheet, min_col=2, min_row=1, max_row=4), titles_from_data=True)
    pie.set_categories(Reference(chart_sheet, min_col=1, min_row=2, max_row=4))
    only_value = dict(showVal=True, showLegendKey=False, showCatName=False, showSerName=False, showPercent=False)
    pie.dataLabels = DataLabelList(**only_value)
    pie.dataLabels.dLbl = [DataLabel(idx=index, **only_value) for index in range(3)]
    pie.width, pie.height = 9, 7
    chart_sheet.add_chart(pie, "A6")
    return book


def as_excel_does(data: bytes) -> bytes:
    """Adds what openpyxl cannot write: a comment that is always shown, and labels placed from the edge of the chart."""
    def shown(drawing: str) -> str:
        assert drawing.count("visibility:hidden") == 1
        return drawing.replace("visibility:hidden", "visibility:visible").replace(
            "</x:ClientData>", "<x:Visible/></x:ClientData>")

    def placed(chart: str) -> str:
        for index, (x, y) in enumerate([(0.7, 0.5), (0.4, 0.8), (0.3, 0.4)]):
            start = f'<dLbl><idx val="{index}"/>'
            assert chart.count(start) == 1
            chart = chart.replace(start, f'{start}<layout><manualLayout><xMode val="edge"/><yMode val="edge"/>'
                                         f'<x val="{x}"/><y val="{y}"/></manualLayout></layout>')
        return chart

    result = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(data)) as old, zipfile.ZipFile(result, "w", zipfile.ZIP_DEFLATED) as new:
        for entry in old.infolist():
            content = old.read(entry)
            if entry.filename.endswith(".vml"):
                content = shown(content.decode()).encode()
            elif entry.filename.startswith("xl/charts/chart"):
                content = placed(content.decode()).encode()
            new.writestr(entry, content)
    return result.getvalue()


def by_libreoffice(source: pathlib.Path, target: str, folder: pathlib.Path) -> bytes:
    out = folder / "converted"
    subprocess.run(
        ["soffice", f"-env:UserInstallation=file://{folder}/profile", "--headless", "--convert-to", target,
         "--outdir", str(out), str(source)],
        check=True, capture_output=True, timeout=180,
    )
    return (out / f"{source.stem}.{target.split(':')[0]}").read_bytes()


def locked(data: bytes) -> bytes:
    result = io.BytesIO()
    OOXMLFile(io.BytesIO(data)).encrypt(PASSWORD, result)
    return result.getvalue()


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    files: dict[str, bytes] = {}
    for name, document in [
        ("report.docx", report()),
        ("only-picture.docx", only_picture()),
        ("slides.pptx", slides()),
        ("formulas.xlsx", tables()),
        ("overflowing.xlsx", overflowing()),
    ]:
        data = io.BytesIO()
        document.save(data)
        files[name] = data.getvalue()
    with tempfile.TemporaryDirectory() as name:
        folder = pathlib.Path(name)
        for made, target in [("report.docx", "odt"), ("formulas.xlsx", "xlsx:Calc MS Excel 2007 XML"), ("formulas.xlsx", "ods")]:
            source = folder / made
            source.write_bytes(files[made])
            stem = "report" if made == "report.docx" else "table"
            files[f"{stem}.{target.split(':')[0]}"] = by_libreoffice(source, target, folder)
        # The formats of Office 97 to 2003, which only LibreOffice reads.
        for made, target in [("report.docx", "doc:MS Word 97"), ("slides.pptx", "ppt"), ("formulas.xlsx", "xls")]:
            source = folder / made
            source.write_bytes(files[made])
            old = target.split(":")[0]
            files[f"old.{old}"] = by_libreoffice(source, target, folder)
    files["overflowing.xlsx"] = as_excel_does(files["overflowing.xlsx"])
    files["locked.docx"] = locked(files["report.docx"])
    for name, content in files.items():
        (OUT / name).write_bytes(content)
        print(f"{name}: {len(content)} bytes")


if __name__ == "__main__":
    main()
