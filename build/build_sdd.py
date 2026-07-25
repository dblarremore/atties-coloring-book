from __future__ import annotations

import math
import os
from pathlib import Path
from typing import Iterable, Sequence

from PIL import Image, ImageDraw, ImageFont
from docx import Document
from docx.enum.section import WD_SECTION
from docx.enum.style import WD_STYLE_TYPE
from docx.enum.table import WD_ALIGN_VERTICAL, WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import nsdecls, qn
from docx.shared import Inches, Pt, RGBColor


ROOT = Path(__file__).resolve().parent.parent
ASSET_DIR = ROOT / "build" / "sdd_assets"
OUTPUT = ROOT / "Avery's Coloring Book - Software Design Document.docx"
ASSET_DIR.mkdir(parents=True, exist_ok=True)


# compact_reference_guide design preset, resolved to explicit tokens.
PAGE_WIDTH_DXA = 12240
PAGE_HEIGHT_DXA = 15840
CONTENT_WIDTH_DXA = 9360
TABLE_INDENT_DXA = 120
CELL_TOP_DXA = 80
CELL_BOTTOM_DXA = 80
CELL_START_DXA = 120
CELL_END_DXA = 120
FONT_BODY = "Calibri"
FONT_CODE = "Courier New"
NAVY = "0B2545"
BLUE = "2E74B5"
DARK_BLUE = "1F4D78"
MUTED = "5B6775"
LIGHT_BLUE = "E8EEF5"
LIGHT_GRAY = "F4F6F9"
MID_GRAY = "D7DEE8"
WHITE = "FFFFFF"
BLACK = "1B1F23"
GREEN = "2C6E49"
GOLD = "7A5A00"
RED = "9B1C1C"


def rgb(hex_color: str) -> RGBColor:
    return RGBColor.from_string(hex_color)


def set_run_font(
    run,
    *,
    name: str = FONT_BODY,
    size: float | None = None,
    color: str | None = None,
    bold: bool | None = None,
    italic: bool | None = None,
):
    run.font.name = name
    run._element.get_or_add_rPr().rFonts.set(qn("w:ascii"), name)
    run._element.get_or_add_rPr().rFonts.set(qn("w:hAnsi"), name)
    if size is not None:
        run.font.size = Pt(size)
    if color is not None:
        run.font.color.rgb = rgb(color)
    if bold is not None:
        run.bold = bold
    if italic is not None:
        run.italic = italic


def set_cell_margins(cell):
    tc_pr = cell._tc.get_or_add_tcPr()
    tc_mar = tc_pr.first_child_found_in("w:tcMar")
    if tc_mar is None:
        tc_mar = OxmlElement("w:tcMar")
        tc_pr.append(tc_mar)
    for side, value in (
        ("top", CELL_TOP_DXA),
        ("bottom", CELL_BOTTOM_DXA),
        ("start", CELL_START_DXA),
        ("end", CELL_END_DXA),
    ):
        node = tc_mar.find(qn(f"w:{side}"))
        if node is None:
            node = OxmlElement(f"w:{side}")
            tc_mar.append(node)
        node.set(qn("w:w"), str(value))
        node.set(qn("w:type"), "dxa")


def set_cell_shading(cell, fill: str):
    tc_pr = cell._tc.get_or_add_tcPr()
    shd = tc_pr.find(qn("w:shd"))
    if shd is None:
        shd = OxmlElement("w:shd")
        tc_pr.append(shd)
    shd.set(qn("w:fill"), fill)
    shd.set(qn("w:val"), "clear")


def set_repeat_table_header(row):
    tr_pr = row._tr.get_or_add_trPr()
    tbl_header = OxmlElement("w:tblHeader")
    tbl_header.set(qn("w:val"), "true")
    tr_pr.append(tbl_header)


def set_row_cant_split(row):
    tr_pr = row._tr.get_or_add_trPr()
    cant_split = OxmlElement("w:cantSplit")
    tr_pr.append(cant_split)


def set_table_geometry(table, widths_dxa: Sequence[int]):
    if sum(widths_dxa) != CONTENT_WIDTH_DXA:
        raise ValueError(f"Table widths must sum to {CONTENT_WIDTH_DXA}: {widths_dxa}")
    table.autofit = False
    table.alignment = WD_TABLE_ALIGNMENT.LEFT
    tbl_pr = table._tbl.tblPr

    tbl_w = tbl_pr.find(qn("w:tblW"))
    if tbl_w is None:
        tbl_w = OxmlElement("w:tblW")
        tbl_pr.insert(0, tbl_w)
    tbl_w.set(qn("w:w"), str(CONTENT_WIDTH_DXA))
    tbl_w.set(qn("w:type"), "dxa")

    tbl_ind = tbl_pr.find(qn("w:tblInd"))
    if tbl_ind is None:
        tbl_ind = OxmlElement("w:tblInd")
        tbl_pr.append(tbl_ind)
    tbl_ind.set(qn("w:w"), str(TABLE_INDENT_DXA))
    tbl_ind.set(qn("w:type"), "dxa")

    layout = tbl_pr.find(qn("w:tblLayout"))
    if layout is None:
        layout = OxmlElement("w:tblLayout")
        tbl_pr.append(layout)
    layout.set(qn("w:type"), "fixed")

    borders = tbl_pr.find(qn("w:tblBorders"))
    if borders is None:
        borders = OxmlElement("w:tblBorders")
        tbl_pr.append(borders)
    for edge in ("top", "left", "bottom", "right", "insideH", "insideV"):
        node = borders.find(qn(f"w:{edge}"))
        if node is None:
            node = OxmlElement(f"w:{edge}")
            borders.append(node)
        node.set(qn("w:val"), "single")
        node.set(qn("w:sz"), "4")
        node.set(qn("w:space"), "0")
        node.set(qn("w:color"), MID_GRAY)

    grid = table._tbl.tblGrid
    for child in list(grid):
        grid.remove(child)
    for width in widths_dxa:
        col = OxmlElement("w:gridCol")
        col.set(qn("w:w"), str(width))
        grid.append(col)

    for row in table.rows:
        for idx, cell in enumerate(row.cells):
            tc_pr = cell._tc.get_or_add_tcPr()
            tc_w = tc_pr.find(qn("w:tcW"))
            if tc_w is None:
                tc_w = OxmlElement("w:tcW")
                tc_pr.insert(0, tc_w)
            tc_w.set(qn("w:w"), str(widths_dxa[idx]))
            tc_w.set(qn("w:type"), "dxa")
            cell.width = Inches(widths_dxa[idx] / 1440)
            cell.vertical_alignment = WD_ALIGN_VERTICAL.CENTER
            set_cell_margins(cell)


def configure_cell_text(cell, *, header: bool = False, size: float = 9.0):
    for p in cell.paragraphs:
        p.paragraph_format.space_before = Pt(0)
        p.paragraph_format.space_after = Pt(0)
        p.paragraph_format.line_spacing = 1.05
        for run in p.runs:
            set_run_font(
                run,
                size=size,
                color=NAVY if header else BLACK,
                bold=header,
            )


def add_table(
    doc: Document,
    headers: Sequence[str],
    rows: Sequence[Sequence[str]],
    widths_dxa: Sequence[int],
    *,
    font_size: float = 8.7,
):
    table = doc.add_table(rows=1, cols=len(headers))
    set_table_geometry(table, widths_dxa)
    header_row = table.rows[0]
    set_repeat_table_header(header_row)
    set_row_cant_split(header_row)
    for idx, text in enumerate(headers):
        header_row.cells[idx].text = text
        set_cell_shading(header_row.cells[idx], LIGHT_BLUE)
        configure_cell_text(header_row.cells[idx], header=True, size=font_size)
    for row_data in rows:
        row = table.add_row()
        set_row_cant_split(row)
        for idx, text in enumerate(row_data):
            row.cells[idx].text = text
            configure_cell_text(row.cells[idx], size=font_size)
    set_table_geometry(table, widths_dxa)
    after = doc.add_paragraph()
    after.paragraph_format.space_before = Pt(2)
    after.paragraph_format.space_after = Pt(0)
    return table


def add_numbering_definition(doc: Document, *, kind: str) -> int:
    numbering = doc.part.numbering_part.element
    abstract_ids = [
        int(el.get(qn("w:abstractNumId")))
        for el in numbering.findall(qn("w:abstractNum"))
    ]
    num_ids = [int(el.get(qn("w:numId"))) for el in numbering.findall(qn("w:num"))]
    abstract_id = max(abstract_ids or [0]) + 1
    num_id = max(num_ids or [0]) + 1

    abstract = OxmlElement("w:abstractNum")
    abstract.set(qn("w:abstractNumId"), str(abstract_id))
    multi = OxmlElement("w:multiLevelType")
    multi.set(qn("w:val"), "singleLevel")
    abstract.append(multi)

    lvl = OxmlElement("w:lvl")
    lvl.set(qn("w:ilvl"), "0")
    start = OxmlElement("w:start")
    start.set(qn("w:val"), "1")
    lvl.append(start)
    num_fmt = OxmlElement("w:numFmt")
    num_fmt.set(qn("w:val"), "bullet" if kind == "bullet" else "decimal")
    lvl.append(num_fmt)
    lvl_text = OxmlElement("w:lvlText")
    lvl_text.set(qn("w:val"), "•" if kind == "bullet" else "%1.")
    lvl.append(lvl_text)
    suff = OxmlElement("w:suff")
    suff.set(qn("w:val"), "tab")
    lvl.append(suff)
    p_pr = OxmlElement("w:pPr")
    tabs = OxmlElement("w:tabs")
    tab = OxmlElement("w:tab")
    tab.set(qn("w:val"), "num")
    tab.set(qn("w:pos"), "540")
    tabs.append(tab)
    p_pr.append(tabs)
    ind = OxmlElement("w:ind")
    ind.set(qn("w:left"), "540")
    ind.set(qn("w:hanging"), "270")
    p_pr.append(ind)
    spacing = OxmlElement("w:spacing")
    spacing.set(qn("w:after"), "80")
    spacing.set(qn("w:line"), "300")
    spacing.set(qn("w:lineRule"), "auto")
    p_pr.append(spacing)
    lvl.append(p_pr)
    r_pr = OxmlElement("w:rPr")
    fonts = OxmlElement("w:rFonts")
    fonts.set(qn("w:ascii"), FONT_BODY)
    fonts.set(qn("w:hAnsi"), FONT_BODY)
    r_pr.append(fonts)
    lvl.append(r_pr)
    abstract.append(lvl)
    numbering.append(abstract)

    num = OxmlElement("w:num")
    num.set(qn("w:numId"), str(num_id))
    abs_ref = OxmlElement("w:abstractNumId")
    abs_ref.set(qn("w:val"), str(abstract_id))
    num.append(abs_ref)
    numbering.append(num)
    return num_id


def apply_numbering(paragraph, num_id: int):
    p_pr = paragraph._p.get_or_add_pPr()
    num_pr = p_pr.find(qn("w:numPr"))
    if num_pr is None:
        num_pr = OxmlElement("w:numPr")
        p_pr.append(num_pr)
    ilvl = OxmlElement("w:ilvl")
    ilvl.set(qn("w:val"), "0")
    num = OxmlElement("w:numId")
    num.set(qn("w:val"), str(num_id))
    num_pr.append(ilvl)
    num_pr.append(num)


def add_bullets(doc: Document, items: Iterable[str], *, compact: bool = False):
    for item in items:
        p = doc.add_paragraph(style="Normal")
        apply_numbering(p, doc._bullet_num_id)
        p.paragraph_format.space_after = Pt(2 if compact else 4)
        p.paragraph_format.line_spacing = 1.18 if compact else 1.25
        p.add_run(item)


def add_steps(doc: Document, items: Iterable[str]):
    num_id = add_numbering_definition(doc, kind="decimal")
    for item in items:
        p = doc.add_paragraph(style="Normal")
        apply_numbering(p, num_id)
        p.paragraph_format.space_after = Pt(4)
        p.paragraph_format.line_spacing = 1.25
        p.add_run(item)


def add_para(
    doc: Document,
    text: str,
    *,
    bold_lead: str | None = None,
    italic: bool = False,
    after: float | None = None,
):
    p = doc.add_paragraph(style="Normal")
    if bold_lead and text.startswith(bold_lead):
        lead = p.add_run(bold_lead)
        lead.bold = True
        p.add_run(text[len(bold_lead) :])
    else:
        run = p.add_run(text)
        run.italic = italic
    if after is not None:
        p.paragraph_format.space_after = Pt(after)
    return p


def add_callout(doc: Document, label: str, text: str, *, color: str = BLUE):
    p = doc.add_paragraph()
    p.paragraph_format.left_indent = Inches(0.15)
    p.paragraph_format.right_indent = Inches(0.08)
    p.paragraph_format.space_before = Pt(6)
    p.paragraph_format.space_after = Pt(8)
    p.paragraph_format.line_spacing = 1.18
    p_pr = p._p.get_or_add_pPr()
    shd = OxmlElement("w:shd")
    shd.set(qn("w:fill"), LIGHT_GRAY)
    p_pr.append(shd)
    p_bdr = OxmlElement("w:pBdr")
    left = OxmlElement("w:left")
    left.set(qn("w:val"), "single")
    left.set(qn("w:sz"), "18")
    left.set(qn("w:space"), "8")
    left.set(qn("w:color"), color)
    p_bdr.append(left)
    p_pr.append(p_bdr)
    label_run = p.add_run(f"{label}: ")
    set_run_font(label_run, size=10.5, color=color, bold=True)
    text_run = p.add_run(text)
    set_run_font(text_run, size=10.5, color=BLACK)
    return p


def add_code(doc: Document, code: str, *, caption: str | None = None):
    if caption:
        p = doc.add_paragraph(style="Caption")
        p.add_run(caption)
    p = doc.add_paragraph()
    p.paragraph_format.left_indent = Inches(0.12)
    p.paragraph_format.right_indent = Inches(0.08)
    p.paragraph_format.space_before = Pt(2)
    p.paragraph_format.space_after = Pt(8)
    p.paragraph_format.line_spacing = 1.0
    p.paragraph_format.keep_together = True
    p_pr = p._p.get_or_add_pPr()
    shd = OxmlElement("w:shd")
    shd.set(qn("w:fill"), LIGHT_GRAY)
    p_pr.append(shd)
    p_bdr = OxmlElement("w:pBdr")
    for side in ("top", "bottom"):
        border = OxmlElement(f"w:{side}")
        border.set(qn("w:val"), "single")
        border.set(qn("w:sz"), "12")
        border.set(qn("w:space"), "6")
        border.set(qn("w:color"), LIGHT_GRAY)
        p_bdr.append(border)
    p_pr.append(p_bdr)
    for idx, line in enumerate(code.splitlines()):
        run = p.add_run(line)
        set_run_font(run, name=FONT_CODE, size=8.2, color=BLACK)
        if idx < len(code.splitlines()) - 1:
            run.add_break()
    return p


def add_hyperlink(paragraph, text: str, url: str):
    part = paragraph.part
    rel_id = part.relate_to(
        url,
        "http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink",
        is_external=True,
    )
    hyperlink = OxmlElement("w:hyperlink")
    hyperlink.set(qn("r:id"), rel_id)
    new_run = OxmlElement("w:r")
    r_pr = OxmlElement("w:rPr")
    color = OxmlElement("w:color")
    color.set(qn("w:val"), BLUE)
    underline = OxmlElement("w:u")
    underline.set(qn("w:val"), "single")
    r_pr.append(color)
    r_pr.append(underline)
    new_run.append(r_pr)
    text_node = OxmlElement("w:t")
    text_node.text = text
    new_run.append(text_node)
    hyperlink.append(new_run)
    paragraph._p.append(hyperlink)
    return hyperlink


def add_page_field(paragraph):
    paragraph.alignment = WD_ALIGN_PARAGRAPH.RIGHT
    label_run = paragraph.add_run("Page ")
    set_run_font(label_run, size=9, color=MUTED)
    field_run = paragraph.add_run()
    set_run_font(field_run, size=9, color=MUTED)
    begin = OxmlElement("w:fldChar")
    begin.set(qn("w:fldCharType"), "begin")
    instr = OxmlElement("w:instrText")
    instr.set(qn("xml:space"), "preserve")
    instr.text = " PAGE "
    separate = OxmlElement("w:fldChar")
    separate.set(qn("w:fldCharType"), "separate")
    value = OxmlElement("w:t")
    value.text = "1"
    end = OxmlElement("w:fldChar")
    end.set(qn("w:fldCharType"), "end")
    field_run._r.extend([begin, instr, separate, value, end])


def set_document_properties(doc: Document):
    props = doc.core_properties
    props.title = "Avery's Coloring Book - Software Design Document"
    props.subject = "Build-ready Android software design for Amazon Fire HD 10 (2023)"
    props.author = "Project team"
    props.keywords = "Android, Fire OS, coloring app, SDD, toddler, offline"
    props.comments = "Implementation baseline v1.0"
    props.last_modified_by = "Project team"


def setup_styles(doc: Document):
    styles = doc.styles
    normal = styles["Normal"]
    normal.font.name = FONT_BODY
    normal._element.rPr.rFonts.set(qn("w:ascii"), FONT_BODY)
    normal._element.rPr.rFonts.set(qn("w:hAnsi"), FONT_BODY)
    normal.font.size = Pt(11)
    normal.font.color.rgb = rgb(BLACK)
    normal.paragraph_format.space_before = Pt(0)
    normal.paragraph_format.space_after = Pt(6)
    normal.paragraph_format.line_spacing = 1.25

    title = styles["Title"]
    title.font.name = FONT_BODY
    title._element.rPr.rFonts.set(qn("w:ascii"), FONT_BODY)
    title._element.rPr.rFonts.set(qn("w:hAnsi"), FONT_BODY)
    title.font.size = Pt(28)
    title.font.bold = True
    title.font.color.rgb = rgb(NAVY)
    title.paragraph_format.space_before = Pt(0)
    title.paragraph_format.space_after = Pt(8)

    subtitle = styles["Subtitle"]
    subtitle.font.name = FONT_BODY
    subtitle._element.rPr.rFonts.set(qn("w:ascii"), FONT_BODY)
    subtitle._element.rPr.rFonts.set(qn("w:hAnsi"), FONT_BODY)
    subtitle.font.size = Pt(14)
    subtitle.font.color.rgb = rgb(MUTED)
    subtitle.paragraph_format.space_before = Pt(0)
    subtitle.paragraph_format.space_after = Pt(18)

    h1 = styles["Heading 1"]
    h1.font.name = FONT_BODY
    h1._element.rPr.rFonts.set(qn("w:ascii"), FONT_BODY)
    h1._element.rPr.rFonts.set(qn("w:hAnsi"), FONT_BODY)
    h1.font.size = Pt(16)
    h1.font.bold = True
    h1.font.color.rgb = rgb(BLUE)
    h1.paragraph_format.space_before = Pt(18)
    h1.paragraph_format.space_after = Pt(10)
    h1.paragraph_format.keep_with_next = True
    h1.paragraph_format.page_break_before = False

    h2 = styles["Heading 2"]
    h2.font.name = FONT_BODY
    h2._element.rPr.rFonts.set(qn("w:ascii"), FONT_BODY)
    h2._element.rPr.rFonts.set(qn("w:hAnsi"), FONT_BODY)
    h2.font.size = Pt(13)
    h2.font.bold = True
    h2.font.color.rgb = rgb(BLUE)
    h2.paragraph_format.space_before = Pt(14)
    h2.paragraph_format.space_after = Pt(7)
    h2.paragraph_format.keep_with_next = True

    h3 = styles["Heading 3"]
    h3.font.name = FONT_BODY
    h3._element.rPr.rFonts.set(qn("w:ascii"), FONT_BODY)
    h3._element.rPr.rFonts.set(qn("w:hAnsi"), FONT_BODY)
    h3.font.size = Pt(12)
    h3.font.bold = True
    h3.font.color.rgb = rgb(DARK_BLUE)
    h3.paragraph_format.space_before = Pt(10)
    h3.paragraph_format.space_after = Pt(5)
    h3.paragraph_format.keep_with_next = True

    caption = styles["Caption"]
    caption.font.name = FONT_BODY
    caption._element.rPr.rFonts.set(qn("w:ascii"), FONT_BODY)
    caption._element.rPr.rFonts.set(qn("w:hAnsi"), FONT_BODY)
    caption.font.size = Pt(9)
    caption.font.italic = True
    caption.font.color.rgb = rgb(MUTED)
    caption.paragraph_format.space_before = Pt(4)
    caption.paragraph_format.space_after = Pt(5)
    caption.paragraph_format.keep_with_next = True

    if "ACB Kicker" not in styles:
        kicker = styles.add_style("ACB Kicker", WD_STYLE_TYPE.PARAGRAPH)
    else:
        kicker = styles["ACB Kicker"]
    kicker.font.name = FONT_BODY
    kicker._element.rPr.rFonts.set(qn("w:ascii"), FONT_BODY)
    kicker._element.rPr.rFonts.set(qn("w:hAnsi"), FONT_BODY)
    kicker.font.size = Pt(9)
    kicker.font.bold = True
    kicker.font.color.rgb = rgb(BLUE)
    kicker.paragraph_format.space_after = Pt(7)

    if "ACB TOC" not in styles:
        toc = styles.add_style("ACB TOC", WD_STYLE_TYPE.PARAGRAPH)
    else:
        toc = styles["ACB TOC"]
    toc.font.name = FONT_BODY
    toc._element.rPr.rFonts.set(qn("w:ascii"), FONT_BODY)
    toc._element.rPr.rFonts.set(qn("w:hAnsi"), FONT_BODY)
    toc.font.size = Pt(10.5)
    toc.font.color.rgb = rgb(NAVY)
    toc.paragraph_format.space_after = Pt(5)
    toc.paragraph_format.left_indent = Inches(0.18)


def setup_sections(doc: Document):
    for section in doc.sections:
        section.page_width = Inches(8.5)
        section.page_height = Inches(11)
        section.top_margin = Inches(1)
        section.bottom_margin = Inches(1)
        section.left_margin = Inches(1)
        section.right_margin = Inches(1)
        section.header_distance = Inches(0.492)
        section.footer_distance = Inches(0.492)
        section.different_first_page_header_footer = True

        header = section.header
        p = header.paragraphs[0]
        p.text = "AVERY'S COLORING BOOK   /   SOFTWARE DESIGN DOCUMENT"
        p.alignment = WD_ALIGN_PARAGRAPH.LEFT
        p.paragraph_format.space_after = Pt(0)
        for run in p.runs:
            set_run_font(run, size=8.5, color=MUTED, bold=True)

        footer = section.footer
        p = footer.paragraphs[0]
        add_page_field(p)

        first_header = section.first_page_header
        first_header.paragraphs[0].text = ""
        first_footer = section.first_page_footer
        p = first_footer.paragraphs[0]
        p.alignment = WD_ALIGN_PARAGRAPH.CENTER
        p.add_run("Implementation baseline v1.0  |  25 July 2026")
        for run in p.runs:
            set_run_font(run, size=9, color=MUTED)


def get_font(size: int, *, bold: bool = False):
    candidates = [
        "/System/Library/Fonts/Supplemental/Arial Bold.ttf"
        if bold
        else "/System/Library/Fonts/Supplemental/Arial.ttf",
        "/System/Library/Fonts/Helvetica.ttc",
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
        if bold
        else "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
    ]
    for path in candidates:
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default()


def wrapped_lines(draw: ImageDraw.ImageDraw, text: str, font, max_width: int):
    words = text.split()
    lines: list[str] = []
    current = ""
    for word in words:
        candidate = f"{current} {word}".strip()
        if draw.textbbox((0, 0), candidate, font=font)[2] <= max_width:
            current = candidate
        else:
            if current:
                lines.append(current)
            current = word
    if current:
        lines.append(current)
    return lines


def box(
    draw: ImageDraw.ImageDraw,
    xy,
    title: str,
    detail: str,
    *,
    fill: str,
    outline: str = NAVY,
    title_size: int = 32,
    detail_size: int = 24,
):
    x1, y1, x2, y2 = xy
    draw.rounded_rectangle(xy, radius=22, fill=f"#{fill}", outline=f"#{outline}", width=4)
    title_font = get_font(title_size, bold=True)
    detail_font = get_font(detail_size)
    title_lines = wrapped_lines(draw, title, title_font, x2 - x1 - 40)
    detail_lines = wrapped_lines(draw, detail, detail_font, x2 - x1 - 40)
    y = y1 + 22
    for line in title_lines:
        bbox = draw.textbbox((0, 0), line, font=title_font)
        draw.text(((x1 + x2 - (bbox[2] - bbox[0])) / 2, y), line, font=title_font, fill=f"#{NAVY}")
        y += 38
    y += 8
    for line in detail_lines:
        bbox = draw.textbbox((0, 0), line, font=detail_font)
        draw.text(((x1 + x2 - (bbox[2] - bbox[0])) / 2, y), line, font=detail_font, fill=f"#{MUTED}")
        y += 31


def arrow(draw: ImageDraw.ImageDraw, start, end, *, color: str = BLUE, width: int = 7):
    draw.line([start, end], fill=f"#{color}", width=width)
    angle = math.atan2(end[1] - start[1], end[0] - start[0])
    length = 22
    wing = 0.6
    pts = [
        end,
        (
            end[0] - length * math.cos(angle - wing),
            end[1] - length * math.sin(angle - wing),
        ),
        (
            end[0] - length * math.cos(angle + wing),
            end[1] - length * math.sin(angle + wing),
        ),
    ]
    draw.polygon(pts, fill=f"#{color}")


def draw_architecture(path: Path):
    img = Image.new("RGB", (1800, 1160), "white")
    draw = ImageDraw.Draw(img)
    title_font = get_font(42, bold=True)
    draw.text((60, 35), "Runtime architecture", font=title_font, fill=f"#{NAVY}")

    layers = [
        (
            120,
            "Presentation",
            [
                ("Compose screens", "Catalog, coloring chrome, settings"),
                ("DrawingSurface", "Custom View for pointer input and Canvas rendering"),
            ],
        ),
        (
            330,
            "Application",
            [
                ("ViewModels", "Immutable UI state and event routing"),
                ("Use cases", "Open, color, save, export, recover"),
            ],
        ),
        (
            540,
            "Domain",
            [
                ("Drawing model", "Regions, paths, styles, commands"),
                ("Engine services", "Hit test, clip, render, undo/redo"),
            ],
        ),
        (
            750,
            "Data",
            [
                ("Repositories", "Catalog, progress, settings"),
                ("Serializers", "Definition JSON and journal binary"),
            ],
        ),
        (
            960,
            "Storage",
            [
                ("Packaged assets", "Catalog, paths, thumbnails"),
                ("Local persistence", "Room + DataStore + internal files"),
            ],
        ),
    ]
    label_font = get_font(26, bold=True)
    for y, label, entries in layers:
        draw.text((60, y + 64), label, font=label_font, fill=f"#{BLUE}")
        for idx, (name, detail) in enumerate(entries):
            x = 300 + idx * 650
            box(draw, (x, y, x + 560, y + 160), name, detail, fill=LIGHT_GRAY)
        if y < 960:
            arrow(draw, (1230, y + 165), (1230, y + 205))

    box(
        draw,
        (1540, 410, 1760, 750),
        "Content toolchain",
        "SVG authoring -> validator -> drawing JSON -> packaged assets",
        fill="FFF8E8",
        title_size=29,
        detail_size=22,
    )
    arrow(draw, (1540, 680), (1355, 995), color=GOLD)
    img.save(path, quality=95)


def draw_render_stack(path: Path):
    img = Image.new("RGB", (1500, 1050), "white")
    draw = ImageDraw.Draw(img)
    draw.text((55, 35), "Per-frame rendering stack", font=get_font(42, bold=True), fill=f"#{NAVY}")
    bands = [
        ("6  Interaction overlay", "Touch cursor, selection pulse; never persisted", "F4F6F9"),
        ("5  Outline overlay", "Black line art always drawn last so edges stay crisp", "E8EEF5"),
        ("4  Effects", "Deterministic sparkle stamps and optional highlights", "FFF8E8"),
        ("3  Stroke raster", "Brush and eraser commands; clipped to a region in strict mode", "EAF6EF"),
        ("2  Region fills", "Solid, linear gradient, or radial gradient by region ID", "F2EAF7"),
        ("1  Background", "Paper color and optional non-fillable backdrop", "F7F7F7"),
    ]
    y = 135
    for title, detail, fill in bands:
        draw.rounded_rectangle((130, y, 1370, y + 120), radius=18, fill=f"#{fill}", outline=f"#{MID_GRAY}", width=3)
        draw.text((170, y + 22), title, font=get_font(29, bold=True), fill=f"#{NAVY}")
        draw.text((170, y + 67), detail, font=get_font(22), fill=f"#{MUTED}")
        y += 142
    draw.text(
        (130, 1000),
        "A single viewport-sized ARGB buffer and reusable scratch resources keep the app inside the 128 MB default heap.",
        font=get_font(21),
        fill=f"#{MUTED}",
    )
    img.save(path, quality=95)


def draw_save_flow(path: Path):
    img = Image.new("RGB", (1800, 900), "white")
    draw = ImageDraw.Draw(img)
    draw.text((55, 35), "Durable save and recovery flow", font=get_font(42, bold=True), fill=f"#{NAVY}")
    items = [
        ("1  Action ends", "Stroke, fill, erase, undo, or clear"),
        ("2  Journal append", "Length + payload + CRC; background I/O"),
        ("3  State update", "Region styles, undo tail, progress"),
        ("4  Preview + metadata", "Debounced preview; Room transaction"),
        ("5  Checkpoint", "Compact older commands at 100 actions / 4 MB"),
    ]
    x = 70
    for idx, (title, detail) in enumerate(items):
        box(draw, (x, 190, x + 300, 430), title, detail, fill=LIGHT_GRAY, title_size=27, detail_size=21)
        if idx < len(items) - 1:
            arrow(draw, (x + 305, 310), (x + 345, 310))
        x += 350
    draw.rounded_rectangle((175, 570, 1625, 800), radius=24, fill="#EAF6EF", outline=f"#{GREEN}", width=4)
    draw.text((225, 605), "Recovery rule", font=get_font(31, bold=True), fill=f"#{GREEN}")
    recovery = (
        "On open, load the last valid checkpoint, replay journal records whose CRC passes, "
        "ignore an incomplete tail, then repair preview and metadata. A crash may lose an "
        "unfinished in-progress stroke, but not the last completed action."
    )
    lines = wrapped_lines(draw, recovery, get_font(24), 1320)
    y = 660
    for line in lines:
        draw.text((225, y), line, font=get_font(24), fill=f"#{BLACK}")
        y += 34
    img.save(path, quality=95)


def draw_wireframe(path: Path):
    img = Image.new("RGB", (1800, 1125), "white")
    draw = ImageDraw.Draw(img)
    draw.text((55, 28), "Landscape coloring workspace (1920 x 1200 target)", font=get_font(40, bold=True), fill=f"#{NAVY}")
    frame = (80, 120, 1720, 1050)
    draw.rounded_rectangle(frame, radius=24, fill="#F7F8FA", outline=f"#{NAVY}", width=5)
    draw.rectangle((80, 120, 1720, 220), fill=f"#{NAVY}")
    draw.text((115, 148), "Home", font=get_font(26, bold=True), fill="white")
    draw.text((280, 148), "Friendly Lion", font=get_font(27, bold=True), fill="white")
    draw.text((1280, 148), "Undo    Redo    Parent", font=get_font(25), fill="white")

    draw.rounded_rectangle((110, 250, 300, 1015), radius=18, fill=f"#{LIGHT_BLUE}", outline=f"#{MID_GRAY}", width=3)
    for idx, label in enumerate(["Brush", "Fill", "Eraser", "Magic"]):
        y = 310 + idx * 150
        draw.rounded_rectangle((140, y, 270, y + 105), radius=16, fill="white", outline=f"#{BLUE}", width=3)
        bbox = draw.textbbox((0, 0), label, font=get_font(23, bold=True))
        draw.text((205 - (bbox[2] - bbox[0]) / 2, y + 38), label, font=get_font(23, bold=True), fill=f"#{NAVY}")

    draw.rounded_rectangle((330, 250, 1380, 1015), radius=18, fill="white", outline=f"#{MID_GRAY}", width=3)
    draw.ellipse((620, 355, 1090, 875), fill="#FFF7DD", outline=f"#{NAVY}", width=12)
    draw.ellipse((775, 510, 835, 570), fill="white", outline=f"#{NAVY}", width=8)
    draw.ellipse((930, 510, 990, 570), fill="white", outline=f"#{NAVY}", width=8)
    draw.arc((790, 560, 980, 735), start=15, end=165, fill=f"#{NAVY}", width=9)
    draw.text((690, 895), "Drawing canvas", font=get_font(27, bold=True), fill=f"#{MUTED}")

    draw.rounded_rectangle((1410, 250, 1690, 1015), radius=18, fill=f"#{LIGHT_GRAY}", outline=f"#{MID_GRAY}", width=3)
    draw.text((1462, 282), "Colors", font=get_font(27, bold=True), fill=f"#{NAVY}")
    colors = ["F94144", "F3722C", "F9C74F", "90BE6D", "43AA8B", "577590", "9B5DE5", "F15BB5"]
    for idx, color in enumerate(colors):
        cx = 1470 + (idx % 2) * 115
        cy = 345 + (idx // 2) * 105
        draw.ellipse((cx, cy, cx + 75, cy + 75), fill=f"#{color}", outline=f"#{NAVY}", width=3)
    draw.text((1460, 790), "Thickness", font=get_font(25, bold=True), fill=f"#{NAVY}")
    for idx, width in enumerate([6, 13, 24]):
        y = 850 + idx * 55
        draw.line((1470, y, 1635, y), fill=f"#{NAVY}", width=width)
    img.save(path, quality=95)


def add_figure(doc: Document, path: Path, caption: str, *, width: float = 6.3):
    p = doc.add_paragraph()
    p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    p.paragraph_format.keep_with_next = True
    p.paragraph_format.space_before = Pt(5)
    p.paragraph_format.space_after = Pt(2)
    p.add_run().add_picture(str(path), width=Inches(width))
    c = doc.add_paragraph(style="Caption")
    c.alignment = WD_ALIGN_PARAGRAPH.CENTER
    c.add_run(caption)


def add_cover(doc: Document):
    p = doc.add_paragraph(style="ACB Kicker")
    p.paragraph_format.space_before = Pt(24)
    p.add_run("SOFTWARE DESIGN DOCUMENT")

    p = doc.add_paragraph(style="Title")
    p.add_run("Avery's Coloring Book")
    p = doc.add_paragraph(style="Subtitle")
    p.add_run("Offline toddler coloring app for Amazon Fire HD 10 (2023, 13th generation)")

    add_callout(
        doc,
        "Recommended implementation",
        "Native Kotlin Android app with a Jetpack Compose UI shell, a custom Canvas-based drawing surface, "
        "versioned vector drawing packages, and crash-safe local progress. The app has no ads, accounts, "
        "analytics, or network dependency.",
    )

    meta = [
        ("Document version", "1.0"),
        ("Status", "Implementation baseline"),
        ("Prepared", "25 July 2026"),
        ("Target device", "Amazon Fire HD 10 (2023), model KFTUWI"),
        ("Target runtime", "Fire OS 8 / Android 11 / API level 30"),
        ("Working package", "com.avery.coloringbook"),
        ("Primary orientation", "Adaptive; landscape-optimized 16:10 workspace"),
    ]
    for label, value in meta:
        p = doc.add_paragraph()
        p.paragraph_format.space_before = Pt(0)
        p.paragraph_format.space_after = Pt(3)
        lead = p.add_run(f"{label}: ")
        set_run_font(lead, size=10.5, color=NAVY, bold=True)
        run = p.add_run(value)
        set_run_font(run, size=10.5, color=BLACK)

    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(18)
    p.paragraph_format.space_after = Pt(0)
    p.paragraph_format.line_spacing = 1.25
    p.paragraph_format.left_indent = Inches(0.08)
    p.paragraph_format.right_indent = Inches(0.08)
    p_pr = p._p.get_or_add_pPr()
    shd = OxmlElement("w:shd")
    shd.set(qn("w:fill"), NAVY)
    p_pr.append(shd)
    p_bdr = OxmlElement("w:pBdr")
    for edge in ("top", "bottom"):
        border = OxmlElement(f"w:{edge}")
        border.set(qn("w:val"), "single")
        border.set(qn("w:sz"), "24")
        border.set(qn("w:space"), "0")
        border.set(qn("w:color"), NAVY)
        p_bdr.append(border)
    p_pr.append(p_bdr)
    run = p.add_run("Build goal: a signed APK that can be installed and updated on the tablet with ADB.")
    set_run_font(run, size=11, color=WHITE, bold=True)


def add_front_matter(doc: Document):
    doc.add_heading("Document guide", level=1)
    add_para(
        doc,
        "This SDD is the implementation contract for the first family release. It specifies observable behavior, "
        "module boundaries, content formats, persistence, performance budgets, verification, and tablet installation. "
        "When implementation reveals a conflict, record the decision in an architecture decision record and update "
        "this document before changing the contract."
    )
    add_callout(
        doc,
        "Scope convention",
        "P0 is required for a usable first release, P1 is the next family-ready increment, and P2 is optional. "
        "The engine must be capable of a 250-item catalog, while the content plan may grow in stages.",
        color=DARK_BLUE,
    )

    doc.add_heading("Revision history", level=2)
    add_table(
        doc,
        ["Version", "Date", "Status", "Summary"],
        [["1.0", "25 Jul 2026", "Baseline", "Initial comprehensive design for implementation and tablet sideloading."]],
        [1100, 1550, 1650, 5060],
        font_size=9,
    )

    doc.add_heading("Contents", level=2)
    sections = [
        "Executive summary",
        "Product definition",
        "Platform baseline and constraints",
        "Users, experience principles, and journeys",
        "Functional requirements",
        "UX and interaction specification",
        "System architecture",
        "Coloring engine design",
        "Content model and authoring pipeline",
        "Persistence, progress, and recovery",
        "Security, privacy, and child safety",
        "Performance and resource budgets",
        "Testing and verification",
        "Build, signing, and Fire tablet installation",
        "Delivery plan, risks, and definition of done",
        "Appendices",
    ]
    for idx, section in enumerate(sections, 1):
        p = doc.add_paragraph(style="ACB TOC")
        p.add_run(f"{idx:02d}   {section}")


def add_executive_summary(doc: Document):
    doc.add_heading("Executive summary", level=1)
    add_para(
        doc,
        "Avery's Coloring Book is a private, offline Android application optimized for a toddler using a 2023 "
        "Amazon Fire HD 10. The child chooses a category and drawing, colors with a brush or tap-to-fill tool, "
        "selects large color/thickness/effect controls, and can resume every drawing exactly where it was left. "
        "A parent controls settings, backup, content import, and destructive actions."
    )
    add_para(
        doc,
        "The core technical choice is a segmented vector drawing format. Every fillable area is a closed path with "
        "a stable region ID, while line art is a separate overlay. In stay-within-lines mode, a stroke is assigned "
        "to the region touched at pointer-down and rendered through that region's clip path. This is deterministic, "
        "fast, and easier to author and test than pixel flood-fill or computer-vision boundary detection."
    )
    add_callout(
        doc,
        "Release strategy",
        "Prove the engine with 24 drawings in 6 categories, then reach a family release of 100 authorized drawings "
        "in 10 categories. Test catalog performance with 250 synthetic entries so adding art does not require an "
        "architectural change.",
        color=GREEN,
    )
    doc.add_heading("Success measures", level=2)
    add_bullets(
        doc,
        [
            "A toddler can open the app, choose a picture, make a visible mark, undo it, and return to the catalog without adult instruction.",
            "Every completed action is recovered after app backgrounding, force-stop, or a simulated truncated journal write.",
            "Brush feedback remains visually immediate on the target Fire HD 10 during a 30-minute stress session.",
            "Stay-within-lines mode never paints outside the selected region except beneath the final outline anti-alias fringe.",
            "A signed release APK installs with ADB, and an update signed by the same key preserves all progress.",
            "The release manifest contains no INTERNET, advertising ID, contacts, location, camera, or microphone permission.",
        ]
    )


def add_product_definition(doc: Document):
    doc.add_heading("Product definition", level=1)
    doc.add_heading("Goals", level=2)
    add_bullets(
        doc,
        [
            "Provide a calm, forgiving, offline coloring experience with large touch targets and minimal reading.",
            "Support freehand coloring, tap-to-fill, solid colors, gradients, sparkles, multiple thicknesses, erasing, undo, and redo.",
            "Allow a parent to switch between free drawing and strict region clipping.",
            "Preserve independent progress and a live preview for every drawing.",
            "Scale the catalog by adding validated content packages instead of changing application code.",
            "Run reliably within the target device's 128 MB default heap without requesting largeHeap.",
            "Produce a reproducible, signed APK that can be sideloaded and updated on the family's tablet.",
        ]
    )
    doc.add_heading("Non-goals for the first release", level=2)
    add_bullets(
        doc,
        [
            "Cloud accounts, cloud sync, social sharing, leaderboards, chat, ads, subscriptions, or in-app purchases.",
            "On-device generative AI, camera-based drawing capture, handwriting recognition, or multiplayer drawing.",
            "A full vector editor for creating new line art on the tablet.",
            "Support for Fire OS versions below 8 or phones smaller than a 7-inch tablet.",
            "Amazon Appstore publication; the architecture allows it later, but the first delivery is a privately signed APK.",
            "Animated GPU shaders as a dependency for correctness. Sparkles are deterministic static marks in P0/P1; subtle animation is P2.",
        ]
    )

    doc.add_heading("Catalog content plan", level=2)
    add_table(
        doc,
        ["Stage", "Drawing count", "Categories", "Purpose"],
        [
            ("Engine prototype", "8", "3", "Validate path clipping, persistence, and device performance."),
            ("Usability build", "24", "6", "Toddler/parent testing and content-authoring feedback."),
            ("Family release", "100", "10", "Large everyday catalog with saved progress on every item."),
            ("Capacity test", "250 synthetic", "12", "Verify catalog scrolling, indexing, storage, and startup."),
        ],
        [1900, 1400, 1550, 4510],
        font_size=8.8,
    )
    add_para(
        doc,
        "Suggested categories are Animals, Dinosaurs, Vehicles, Ocean, Space, Nature, Food, Shapes, Fantasy, and "
        "Seasonal. All artwork must be original, public domain, or licensed for the intended distribution."
    )


def add_platform(doc: Document):
    doc.add_heading("Platform baseline and constraints", level=1)
    add_para(
        doc,
        "The following device facts are the performance and compatibility baseline, verified against Amazon's "
        "developer documentation on 25 July 2026. Source identifiers are listed in the appendix."
    )
    add_table(
        doc,
        ["Constraint", "Verified target value", "Design implication"],
        [
            ("Device", "Fire HD 10 (2023), 13th Gen; KFTUWI [S1]", "Use the physical tablet as the release gate."),
            ("Display", "10.1 in; 1920 x 1200; 16:10; 224 PPI [S1]", "Landscape workspace, adaptive layout, 64 dp minimum child targets."),
            ("CPU/GPU", "2 x A76 + 6 x A55; ARM G52; OpenGL ES 3.2 [S1]", "Android Canvas is sufficient; avoid a game engine."),
            ("Memory", "3 GB RAM; 128 MB default app heap [S1]", "Cap bitmaps/caches; no largeHeap; stream and checkpoint."),
            ("Touch", "Five simultaneous touch points [S1]", "Track one drawing pointer; reserve multi-touch for optional zoom."),
            ("OS", "Fire OS 8; Android 11; API 30 [S1][S2]", "minSdk 30; test feature parity on hardware."),
            ("Services", "Google services unavailable on Fire OS [S2]", "No Play Services, Firebase, Play Billing, or Google sign-in."),
            ("Storage", "32/64 GB internal; microSD up to 1 TB [S1]", "Keep critical state internal; use SAF for explicit export/import."),
        ],
        [1900, 2950, 4510],
        font_size=8.4,
    )
    add_callout(
        doc,
        "SDK baseline",
        "Set minSdk = 30. Baseline compileSdk/targetSdk = 37 with Android Gradle Plugin 9.2.x, Gradle 9.4.1, and "
        "JDK 17 as of this document date. Pin exact stable versions in libs.versions.toml at project creation; "
        "do not accept dependency upgrades during the MVP unless they fix a blocking defect. [S9][S10]",
    )
    doc.add_heading("Compatibility principles", level=2)
    add_bullets(
        doc,
        [
            "Use AndroidX libraries that run locally; their Maven origin does not imply a Google service dependency at runtime.",
            "Declare only android.permission.VIBRATE if haptics are used and hardware supports them. Do not declare INTERNET.",
            "Use app-specific internal files and Room for progress; no broad storage permission is required. [S5][S6]",
            "Use the Storage Access Framework only after a parent explicitly chooses Export, Import, or Backup.",
            "Support both arm64-v8a and armeabi-v7a only if native code is introduced. The proposed implementation is Kotlin-only and needs no ABI split.",
            "Treat Fire OS feature parity as something verified on KFTUWI, not inferred solely from an Android emulator.",
        ]
    )


def add_users_and_journeys(doc: Document):
    doc.add_heading("Users, experience principles, and journeys", level=1)
    doc.add_heading("Primary user: toddler", level=2)
    add_para(
        doc,
        "The child may not read, may rest a palm on the screen, may tap repeatedly, and may leave the app unexpectedly. "
        "The interface therefore prioritizes visual recognition, immediate feedback, forgiveness, and the absence of "
        "irreversible actions."
    )
    doc.add_heading("Secondary user: parent or caregiver", level=2)
    add_para(
        doc,
        "The adult installs and updates the app, changes stay-within-lines behavior, manages content and backups, and "
        "recovers from errors. Parent actions may use text and denser controls, but must be behind an age gate."
    )
    doc.add_heading("Experience principles", level=2)
    add_bullets(
        doc,
        [
            "One obvious action per screen: choose a picture in the catalog; color it in the workspace.",
            "No dead taps: every enabled control gives visible state feedback within 100 ms.",
            "No punishment: undo is always available, leaving always saves, and accidental taps cannot delete work.",
            "Prefer icons plus shape/color previews; use short labels only as reinforcement.",
            "Keep child controls at least 64 dp, with 12 dp separation and no tiny overflow menus.",
            "Use low-motion transitions and optional sound; never use flashing or reward loops that block coloring.",
        ]
    )
    doc.add_heading("Core child journey", level=2)
    add_steps(
        doc,
        [
            "Launch directly into the category catalog; show recent drawings first if progress exists.",
            "Tap a category tile, then a drawing thumbnail. The thumbnail visibly indicates untouched, in progress, or completed.",
            "Open the coloring workspace with Brush selected, a cheerful default color, medium thickness, and the entire drawing fitted.",
            "Draw or switch to Fill. If strict mode is enabled, marks stay inside the first region touched.",
            "Use Undo/Redo as needed. The app saves after every completed action without showing a blocking dialog.",
            "Tap Home. The catalog immediately displays the updated preview and progress badge.",
        ]
    )
    doc.add_heading("Core parent journey", level=2)
    add_steps(
        doc,
        [
            "Long-press the Parent control for three seconds and answer a randomized two-number comparison, or enter the optional four-digit parent PIN.",
            "Change stay-within-lines, sound, immersive mode, default tool, zoom availability, and backup settings.",
            "Import a validated content pack, export a progress backup, or clear one drawing after an explicit confirmation.",
            "Exit parent mode; child controls return to their simplified layout.",
        ]
    )


def add_requirements(doc: Document):
    doc.add_heading("Functional requirements", level=1)
    add_para(
        doc,
        "Acceptance is based on observable behavior. P0 requirements are mandatory for the first usable build; P1 "
        "completes the family release; P2 may be deferred without changing saved-data compatibility."
    )
    rows = [
        ("FR-CAT-001", "P0", "Show an offline category catalog with thumbnail, title, and item count.", "Cold start works in airplane mode."),
        ("FR-CAT-002", "P0", "Show recent/in-progress drawings before untouched items.", "Most recent progress appears within 1 s."),
        ("FR-CAT-003", "P0", "Show untouched, in-progress, and complete state per drawing.", "State survives force-stop/relaunch."),
        ("FR-CAT-004", "P1", "Allow parent-managed favorites without typing.", "Favorite filter is deterministic and persistent."),
        ("FR-CAT-005", "P0", "Index at least 250 catalog entries without loading full artwork.", "Capacity catalog scroll passes performance test."),
        ("FR-DRW-001", "P0", "Draw continuous freehand strokes from touch input.", "No visible gaps at normal toddler speed."),
        ("FR-DRW-002", "P0", "Tap a fillable region to apply the active fill style.", "Only the selected region changes."),
        ("FR-DRW-003", "P0", "Offer at least 12 curated colors and 3 visual thickness presets.", "Active choices remain visibly selected."),
        ("FR-DRW-004", "P0", "Undo and redo at least the latest 30 completed actions.", "Result matches deterministic replay."),
        ("FR-DRW-005", "P0", "Erase strokes without removing line art.", "Outline remains intact after erase."),
        ("FR-DRW-006", "P0", "Keep line art above fills, effects, and strokes.", "Black edges remain crisp at all times."),
        ("FR-DRW-007", "P1", "Support solid, linear-gradient, radial-gradient, and sparkle styles.", "Styles render consistently after reload/export."),
        ("FR-DRW-008", "P1", "Clear a region or full page only through a parent-gated confirmation.", "Child controls cannot invoke deletion."),
        ("FR-LIN-001", "P0", "Provide a persistent stay-within-lines setting.", "Setting applies to new strokes immediately."),
        ("FR-LIN-002", "P0", "In strict mode, bind a stroke to the region hit at pointer-down and clip every segment.", "Crossing an outline produces no outside pixels."),
        ("FR-LIN-003", "P0", "In free mode, allow a stroke to cross region boundaries.", "Same gesture visibly crosses outlines."),
        ("FR-SAV-001", "P0", "Journal each completed action and save on lifecycle stop.", "Last completed action survives force-stop."),
        ("FR-SAV-002", "P0", "Resume region styles, strokes, erasures, undo tail, and completion.", "Reloaded image is pixel-equivalent within tolerance."),
        ("FR-SAV-003", "P0", "Generate a progress preview for the catalog.", "Preview updates within 1 s of leaving workspace."),
        ("FR-SAV-004", "P0", "Recover from an incomplete journal tail or missing preview.", "Drawing opens; bad tail is ignored and repaired."),
        ("FR-SAV-005", "P1", "Export/import a parent-gated .acbbackup file.", "Round trip preserves all compatible progress."),
        ("FR-SAV-006", "P1", "Export a finished drawing to a parent-selected PNG destination.", "No broad storage permission is requested."),
        ("FR-SET-001", "P0", "Protect settings and destructive actions with a parent gate.", "Toddler test cannot open settings accidentally."),
        ("FR-SET-002", "P0", "Persist sound, immersive mode, strict mode, and default tool.", "Settings survive restart and app update."),
        ("FR-UX-001", "P0", "Use child touch targets >=64 dp and avoid text-only tool icons.", "Layout audit passes on 1920 x 1200."),
        ("FR-UX-002", "P0", "Autosave and return home without blocking confirmation dialogs.", "Home transition completes in <=300 ms."),
        ("FR-UX-003", "P0", "Handle system back and lifecycle changes without data loss.", "Back/home/lock stress sequence passes."),
        ("FR-CNT-001", "P0", "Load versioned drawing definitions with stable drawing/region IDs.", "Validator rejects missing/duplicate IDs."),
        ("FR-CNT-002", "P0", "Reject invalid or oversized content before it reaches runtime.", "Build/import validation reports actionable errors."),
        ("FR-CNT-003", "P1", "Import signed or checksum-verified local content packs.", "Corrupt pack is rejected without altering catalog."),
        ("FR-PRV-001", "P0", "Operate without network, accounts, ads, telemetry, or PII.", "Manifest/network inspection confirms zero requests."),
        ("FR-ACC-001", "P0", "Expose parent controls to accessibility services with labels and state.", "TalkBack audit covers all parent screens."),
        ("FR-ERR-001", "P0", "Show a friendly fallback card for unavailable/corrupt artwork.", "Catalog remains usable and repair is parent-gated."),
    ]
    add_table(
        doc,
        ["ID", "Priority", "Requirement", "Acceptance signal"],
        rows,
        [1350, 750, 4340, 2920],
        font_size=7.8,
    )


def add_ux(doc: Document, wireframe_path: Path):
    doc.add_heading("UX and interaction specification", level=1)
    add_figure(
        doc,
        wireframe_path,
        "Figure 1. Landscape-optimized workspace; portrait uses the same controls in collapsible bottom sheets.",
    )
    doc.add_heading("Catalog screen", level=2)
    add_bullets(
        doc,
        [
            "Top row: Recent, All, and large category tiles; no search box in child mode.",
            "Drawing cards: 2-4 columns depending on width, 4:3 preview, short title, progress ring, and completed star.",
            "Only thumbnail-sized images are decoded. Full path data is loaded after a drawing is selected.",
            "A long press on a drawing has no destructive behavior. Parent mode adds Favorite, Export, and Reset.",
            "If a content item fails validation, show a neutral puzzle-piece placeholder; do not crash or leave a blank screen.",
        ]
    )
    doc.add_heading("Coloring workspace", level=2)
    add_bullets(
        doc,
        [
            "Top bar: Home, drawing title, save indicator, Undo, Redo, and Parent. Home saves and returns immediately.",
            "Left rail: Brush, Fill, Eraser, and Effects. The active tool uses color plus a thick selection ring.",
            "Right rail: large swatches, three stroke previews, and effect choices. Swatches remain reachable without scrolling for the base palette.",
            "Center: fitted 4:3 drawing surface with neutral paper background. The child can color immediately after load.",
            "Optional two-finger pan/zoom is disabled by default. If enabled by a parent, one-finger input always colors and two-finger input only transforms.",
            "Ignore additional pointers while a drawing stroke is active to avoid palm/pinch corruption.",
        ]
    )
    doc.add_heading("Tool behavior", level=2)
    add_table(
        doc,
        ["Tool", "Pointer-down", "Move", "Pointer-up / tap"],
        [
            ("Brush", "Hit-test region if strict; start smoothed path.", "Append coalesced points; draw preview.", "Commit AddStroke command and journal it."),
            ("Fill", "Hit-test topmost region.", "No drag action.", "Commit SetRegionStyle if a region was hit."),
            ("Eraser", "Start clear stroke; region-clip if strict.", "Clear stroke-raster pixels.", "Commit EraseStroke command."),
            ("Effects", "Select effect; no drawing by itself.", "N/A", "Next brush/fill command uses selected effect."),
        ],
        [1450, 2700, 2500, 2710],
        font_size=8.3,
    )
    doc.add_heading("Parent gate and destructive actions", level=2)
    add_para(
        doc,
        "Default gate: hold Parent for three seconds, then tap the larger of two numbers from 10-99. A parent may "
        "instead configure a four-digit PIN. This is an accidental-use barrier, not an authentication system. Reset, "
        "import, and restore require a second confirmation that names the affected drawing or backup."
    )
    doc.add_heading("Accessibility and comfort", level=2)
    add_bullets(
        doc,
        [
            "Do not encode selected state by color alone; use border, check, scale, and content description.",
            "Respect system font scale on parent screens while keeping the canvas controls usable.",
            "Offer sound off by default or remembered, with no startling effects and no repeated reward loop.",
            "Avoid rapid flashing, strong parallax, or mandatory animation. Respect reduced-motion settings where available.",
            "Maintain 4.5:1 text contrast in parent UI and 3:1 for large labels; art colors are creative content, not status indicators.",
        ]
    )


def add_architecture(doc: Document, architecture_path: Path):
    doc.add_heading("System architecture", level=1)
    add_figure(doc, architecture_path, "Figure 2. Layered runtime architecture and offline content toolchain.")
    doc.add_heading("Architecture style", level=2)
    add_para(
        doc,
        "Use a single Android application module for the first release, organized by feature and layer. The UI follows "
        "unidirectional data flow: composables send events to ViewModels, ViewModels execute use cases, repositories "
        "expose Flows, and immutable UI state returns to the screen. The drawing surface is an Android custom View "
        "embedded in Compose with AndroidView so low-level Canvas and MotionEvent behavior remains explicit."
    )
    doc.add_heading("Technology decisions", level=2)
    add_table(
        doc,
        ["Decision", "Choice", "Reason / consequence"],
        [
            ("Language/platform", "Kotlin, native Android", "Smallest platform gap for Fire OS; direct Canvas, storage, and ADB tooling."),
            ("UI", "Jetpack Compose + Material 3", "Fast adaptive UI development; no Google service required at runtime."),
            ("Drawing surface", "Custom View + android.graphics.Canvas", "Predictable pointer dispatch, clipPath, bitmap reuse, and profiling."),
            ("Rendering", "Hardware Canvas with reusable offscreen bitmap", "Meets effects needs without Unity/OpenGL engine overhead."),
            ("State", "ViewModel + StateFlow + reducer", "Testable state transitions and lifecycle survival."),
            ("Structured data", "Room 2.8.x", "Compile-time query checks and migrations; store metadata, not large bitmaps. [S5][S11]"),
            ("Preferences", "DataStore Preferences 1.2.x", "Asynchronous persistent settings; no SharedPreferences races. [S8]"),
            ("Files", "Internal app-specific storage", "No permission; private and reliable while installed. [S6]"),
            ("Content", "Build-time SVG -> versioned drawing JSON", "Stable IDs and simple runtime parser; reject invalid art early."),
            ("Dependency injection", "Manual AppContainer", "Avoid unnecessary framework/plugin complexity for one app module."),
            ("Networking", "None; omit INTERNET permission", "Privacy, reliability, and Fire compatibility."),
        ],
        [1850, 2650, 4860],
        font_size=8.2,
    )
    doc.add_heading("Modules and responsibilities", level=2)
    add_table(
        doc,
        ["Package", "Primary types", "Responsibility"],
        [
            ("app", "ColoringApplication, AppContainer", "Dependency creation, process lifecycle, database, dispatchers."),
            ("ui.catalog", "CatalogScreen, CatalogViewModel", "Category filters, previews, open-drawing events."),
            ("ui.drawing", "DrawingScreen, DrawingViewModel", "Toolbar state, parent gate, surface lifecycle."),
            ("engine", "DrawingSurface, Renderer, HitTester", "Pointer input, transforms, clipping, rasterization, export replay."),
            ("domain", "DrawingDefinition, DrawingCommand, ToolStyle", "Pure models and reducers; no Android UI dependency where practical."),
            ("data.catalog", "CatalogRepository, DefinitionParser", "Index packaged/imported content and lazily load definitions."),
            ("data.progress", "ProgressRepository, JournalCodec", "Atomic state, checkpoint, preview, recovery, backup."),
            ("data.settings", "SettingsRepository", "DataStore-backed parent/child preferences."),
            ("contentvalidator", "Host-side script/tool", "Convert/validate SVG, render debug overlays, generate catalog index."),
        ],
        [1750, 2900, 4710],
        font_size=8.1,
    )
    doc.add_heading("Core interfaces", level=2)
    add_code(
        doc,
        """interface CatalogRepository {
    fun observeCatalog(): Flow<Catalog>
    suspend fun loadDefinition(drawingId: DrawingId): DrawingDefinition
}

interface ProgressRepository {
    fun observeSummaries(): Flow<Map<DrawingId, ProgressSummary>>
    suspend fun open(drawingId: DrawingId): RecoveredSession
    suspend fun append(drawingId: DrawingId, command: DrawingCommand)
    suspend fun checkpoint(drawingId: DrawingId, state: DrawingState)
    suspend fun exportBackup(destination: Uri)
}

interface DrawingRenderer {
    fun attach(definition: DrawingDefinition, recovered: DrawingState)
    fun render(canvas: Canvas, viewport: IntSize)
    fun apply(command: DrawingCommand): DirtyRect
    suspend fun renderExport(widthPx: Int, heightPx: Int): Bitmap
}""",
        caption="Representative contracts; names may change, responsibilities may not.",
    )


def add_engine(doc: Document, render_stack_path: Path):
    doc.add_heading("Coloring engine design", level=1)
    add_figure(doc, render_stack_path, "Figure 3. Draw order and persistence boundary.")
    doc.add_heading("Coordinate system and viewport", level=2)
    add_bullets(
        doc,
        [
            "Author every drawing in a canonical 2048 x 1536 (4:3) viewBox; allow another viewBox only when declared explicitly.",
            "Compute one uniform scale and translation to fit the viewBox in the available viewport; retain the inverse Matrix for hit testing.",
            "Store all command points in canonical coordinates, not pixels, so progress survives orientation, density, and export size changes.",
            "The interactive stroke bitmap matches the visible drawing viewport and is capped at 1600 px on its long edge.",
            "Export replays state at 2048 x 1536 in a temporary bitmap after evicting catalog thumbnails and reusable scratch buffers.",
        ]
    )
    doc.add_heading("Region representation and hit testing", level=2)
    add_para(
        doc,
        "Each fillable segment is a closed Android Path with a stable region ID, explicit zIndex/hitOrder, fill rule, "
        "bounds, and progress flag. At load, PathParser converts pathData and a HitTester creates an integer Region "
        "inside the canonical clip bounds. A pointer coordinate is inverse-transformed, candidates are filtered by "
        "bounding box, then tested from highest hitOrder to lowest. For nested shapes, explicit hitOrder wins; area "
        "heuristics are not part of correctness."
    )
    add_code(
        doc,
        """fun regionAt(screenPoint: Offset): RegionId? {
    val p = inverseViewportMatrix.map(screenPoint)
    return hitOrderedRegions.firstOrNull { region ->
        region.bounds.contains(p.x, p.y) &&
            region.integerRegion.contains(p.x.roundToInt(), p.y.roundToInt())
    }?.id
}""",
        caption="Hit-test sketch.",
    )
    doc.add_heading("Stay-within-lines algorithm", level=2)
    add_steps(
        doc,
        [
            "On ACTION_DOWN, map the pointer to canonical coordinates and resolve regionId. If no region is hit in strict mode, consume the gesture but create no command.",
            "Create a PendingStroke containing regionId, tool style, deterministic seed, and the first point.",
            "On ACTION_MOVE, consume historical/coalesced points, reject points closer than the resampling threshold, and smooth with a quadratic midpoint path.",
            "For preview and commit, save Canvas state, apply the viewport Matrix, clipPath(region.path) when strict, draw the stroke, and restore.",
            "On ACTION_UP, serialize a single command. Overlay line art is rendered after the stroke, hiding minor anti-alias seams at boundaries.",
            "If strict mode is off, regionId is null and no clip is applied. Changing the setting affects new commands only; old marks are not rewritten.",
        ]
    )
    add_callout(
        doc,
        "Invariant",
        "In strict mode, a completed stroke may affect pixels only inside the clip path selected at pointer-down. "
        "The stroke does not jump to a neighboring region when the pointer crosses an outline.",
        color=GREEN,
    )
    doc.add_heading("Brush and effect model", level=2)
    add_table(
        doc,
        ["Style", "Stored parameters", "Rendering rule"],
        [
            ("Solid brush", "ARGB color, width, alpha, cap/join", "Round cap/join Paint; smoothed Path."),
            ("Gradient brush", "Two colors, direction, width, seed", "LinearGradient in canonical coordinates along stroke bounds."),
            ("Sparkle brush", "Base color, density, radius, seed", "Deterministic star/dot stamps sampled along path; static after commit."),
            ("Solid fill", "Region ID, ARGB color", "drawPath with solid Paint."),
            ("Linear/radial fill", "Region ID, colors, angle/center/radius", "Shader clipped by region path."),
            ("Sparkle fill", "Region ID, base style, density, seed", "Fill base then deterministic stamps clipped to region."),
            ("Eraser", "Width, points, optional region ID", "BlendMode.CLEAR on stroke bitmap only; never on outline."),
        ],
        [1700, 3250, 4410],
        font_size=8.2,
    )
    add_para(
        doc,
        "Seeds derive from a saved 64-bit command seed, not from wall-clock time during replay. Thus resume, undo/redo, "
        "preview, and PNG export produce the same sparkle placement."
    )
    doc.add_heading("Command and undo model", level=2)
    add_bullets(
        doc,
        [
            "DrawingCommand is a versioned sealed hierarchy: AddStroke, EraseStroke, SetRegionStyle, ClearRegion, ClearPage, and RestoreState.",
            "Commands are immutable. A reducer applies them to DrawingState and records the minimal inverse data needed for the undo tail.",
            "Keep 30 committed commands/inverses in memory and persistence. Redo is cleared when a new command follows an undo.",
            "When the journal exceeds 100 commands or 4 MB, bake commands older than the 30-action tail into the stroke checkpoint and current region-style state.",
            "Undo re-renders the checkpoint plus the remaining tail. Do not retain 30 full-screen bitmap copies.",
        ]
    )
    doc.add_heading("Rendering invalidation and threading", level=2)
    add_bullets(
        doc,
        [
            "Pointer handling and visible Canvas mutation occur on the main thread.",
            "Parsing, journal I/O, thumbnail decode, preview compression, backup, and export preparation run on bounded Dispatchers.IO/Default work.",
            "Each command reports a dirty rectangle inflated by brush radius and effect size; invalidate only that rectangle when practical.",
            "Never allocate Paint, PathEffect, Shader arrays, or temporary bitmaps in onDraw. Pool or recreate only when style changes.",
            "If frame time degrades, reduce live sparkle preview density first; committed output remains deterministic at the saved quality level.",
        ]
    )


def add_content(doc: Document):
    doc.add_heading("Content model and authoring pipeline", level=1)
    doc.add_heading("Runtime package", level=2)
    add_para(
        doc,
        "Authoring starts with SVG because illustrators can edit and inspect it, but runtime does not parse arbitrary SVG. "
        "A host-side converter emits a constrained drawing JSON plus WebP thumbnails. Built-in packages live in assets; "
        "parent-imported packages are copied to app-specific storage only after full validation."
    )
    add_code(
        doc,
        """{
  "schemaVersion": 1,
  "id": "animals.friendly_lion.001",
  "contentVersion": 3,
  "title": "Friendly Lion",
  "categoryIds": ["animals"],
  "viewBox": [0, 0, 2048, 1536],
  "thumbnail": "thumbnails/animals.friendly_lion.001.webp",
  "regions": [
    {
      "id": "mane",
      "zIndex": 10,
      "hitOrder": 10,
      "pathData": "M ... Z",
      "fillRule": "EVEN_ODD",
      "defaultColor": "#FFF8E8",
      "excludeFromProgress": false
    }
  ],
  "outlinePaths": [
    {"pathData": "M ...", "strokeWidth": 14.0}
  ],
  "license": {
    "source": "Original artwork",
    "owner": "Family project",
    "licenseId": "PRIVATE"
  }
}""",
        caption="Drawing definition example (abbreviated).",
    )
    doc.add_heading("Authoring rules", level=2)
    add_bullets(
        doc,
        [
            "Use unique stable IDs. Never reuse a removed drawingId or regionId for different geometry.",
            "Every fillable region must be a closed, non-empty path. Holes use EVEN_ODD fill; open decorative lines belong in outlinePaths.",
            "Do not depend on SVG filters, masks, text, external images, CSS, embedded scripts, or runtime fonts.",
            "Place the outline on a separate layer and design it to cover tiny seams between adjacent fills.",
            "Prefer 10-80 fillable regions per toddler drawing; hard limit 250. Keep silhouettes broad enough for finger input.",
            "Limit total path commands per drawing to 12,000 and normalized JSON to 1 MB before compression.",
            "Generate a 512 x 384 WebP thumbnail and a debug thumbnail that colors each region with a distinct validation color.",
            "Include content provenance/license metadata even for private artwork.",
        ]
    )
    doc.add_heading("Validator gate", level=2)
    add_table(
        doc,
        ["Check", "Failure condition", "Output"],
        [
            ("Schema", "Unknown major version, missing required field, invalid type", "Reject with JSON pointer and message."),
            ("Identity", "Duplicate drawing/region ID or illegal ID characters", "Reject; show duplicate values."),
            ("Geometry", "Open/empty region, NaN, extreme bounds, unsupported command", "Reject and render offending path."),
            ("Complexity", "Region/path/command/byte limits exceeded", "Reject with measured vs allowed."),
            ("Hit map", "No selectable area or unintended complete overlap", "Warn/error with region debug image."),
            ("Outline", "Missing outline or invalid width/color", "Reject P0 art."),
            ("Assets", "Missing thumbnail, wrong size, checksum mismatch", "Reject."),
            ("License", "Missing source/owner/licenseId", "Reject family-release pack."),
            ("Render smoke", "Reference render fails at 1x or 2x", "Reject and retain diagnostic PNG."),
        ],
        [1800, 3900, 3660],
        font_size=8.2,
    )
    doc.add_heading("Catalog index and lazy loading", level=2)
    add_para(
        doc,
        "catalog.json contains only IDs, titles, categories, content version, thumbnail path, checksum, and lightweight "
        "metadata. The catalog screen loads this index once, then decodes sampled thumbnails into an 8 MB LRU cache. "
        "Definition path data loads only after selection and is released when a different drawing opens."
    )
    doc.add_heading("Content version migration", level=2)
    add_bullets(
        doc,
        [
            "A content update with unchanged geometry may increment contentVersion and keep all region IDs.",
            "If geometry changes but IDs still represent the same semantic regions, existing region styles and attributed strokes remain valid.",
            "If a region is removed, ignore its saved style/commands but retain them in backup for downgrade safety.",
            "If a drawing changes incompatibly, provide regionIdMap and a migration mode, or publish it under a new drawingId.",
            "Never silently map by region order; only stable IDs or an explicit migration map are valid.",
        ]
    )


def add_persistence(doc: Document, save_flow_path: Path):
    doc.add_heading("Persistence, progress, and recovery", level=1)
    add_figure(doc, save_flow_path, "Figure 4. Save, checkpoint, and crash-recovery sequence.")
    doc.add_heading("Storage allocation", level=2)
    add_table(
        doc,
        ["Store", "Contents", "Why"],
        [
            ("Room database", "Progress summary, timestamps, content version, paths, flags", "Queryable catalog state and transactional migrations."),
            ("DataStore", "Strict mode, sound, immersive UI, default tool, parent-gate config", "Small asynchronous preferences."),
            ("Internal files", "Journal, checkpoint, region state, preview, backups being built", "Efficient sequential I/O; no permission."),
            ("Cache directory", "Decoded/download-style scratch and failed export temp files", "Safe to recreate; never sole copy of progress."),
            ("SAF destination", "Parent-requested PNG or .acbbackup", "Persists outside app after explicit user choice."),
        ],
        [1700, 3600, 4060],
        font_size=8.3,
    )
    doc.add_heading("Progress entity", level=2)
    add_code(
        doc,
        """@Entity(tableName = "drawing_progress")
data class DrawingProgressEntity(
    @PrimaryKey val drawingId: String,
    val contentVersion: Int,
    val updatedAtEpochMs: Long,
    val lastOpenedAtEpochMs: Long,
    val touchedRegionCount: Int,
    val totalProgressRegionCount: Int,
    val actionCount: Long,
    val checkpointRevision: Long,
    val previewRelativePath: String?,
    val state: String,          // UNTOUCHED | IN_PROGRESS | COMPLETE
    val needsRepair: Boolean
)""",
        caption="Room stores summary metadata, not full drawing state.",
    )
    doc.add_heading("Per-drawing file layout", level=2)
    add_code(
        doc,
        """files/
  progress/
    animals.friendly_lion.001/
      journal.acbj
      region_state.json
      stroke_checkpoint.webp
      preview.webp
      session_meta.json
      tmp/""",
    )
    doc.add_heading("Journal format and durability", level=2)
    add_bullets(
        doc,
        [
            "Header: ASCII ACBJ, journal schema, drawingId hash, contentVersion, checkpoint revision.",
            "Record: command schema, monotonic sequence, payload length, payload bytes, CRC32.",
            "Append and flush on a background dispatcher after every completed action; sync at most once per second and always on onStop.",
            "During load, stop at the first incomplete/invalid record, preserve the bad file for diagnostics, and repair from the valid prefix.",
            "Write JSON/state/checkpoint/preview to a sibling .tmp file, fsync, then atomically rename over the previous file.",
            "Update Room metadata only after the referenced files are stable. A metadata mismatch sets needsRepair and triggers reconstruction.",
        ]
    )
    doc.add_heading("Completion calculation", level=2)
    add_para(
        doc,
        "A region counts as touched when it receives a non-default fill or any committed brush/effect command. Completion "
        "percentage is touched progress regions divided by total non-excluded regions. This deliberately measures exploration, "
        "not pixel coverage. Background and very small decorative regions may be excluded. A child is never blocked from leaving "
        "or shown failure for incomplete work."
    )
    doc.add_heading("Backup and restore", level=2)
    add_bullets(
        doc,
        [
            "The .acbbackup container is a ZIP with manifest.json, database export JSON, per-drawing files, and SHA-256 checksums.",
            "Backup schema and app version are mandatory. Restore validates all entries before changing live data.",
            "Restore first writes to an import staging directory, then transactionally merges by drawingId and updatedAt.",
            "Reject path traversal, duplicate paths, oversized entries, excessive expansion ratio, and unknown required major versions.",
            "Because app-specific files are deleted on uninstall, the parent should export a backup before uninstalling or changing signing identity. [S6]",
        ]
    )


def add_security(doc: Document):
    doc.add_heading("Security, privacy, and child safety", level=1)
    add_callout(
        doc,
        "Privacy posture",
        "The release is offline by construction. It collects no child name, account, voice, location, contacts, photos, "
        "advertising identifier, or behavioral analytics, and sends no data from the device.",
        color=GREEN,
    )
    doc.add_heading("Manifest and dependency rules", level=2)
    add_bullets(
        doc,
        [
            "Do not declare INTERNET, ACCESS_NETWORK_STATE, camera, microphone, contacts, location, Bluetooth, or broad storage permissions.",
            "If optional haptics are included, declare VIBRATE only and feature-detect the service.",
            "Set android:allowBackup deliberately. Recommended: false for the private MVP; use explicit encrypted/validated .acbbackup export.",
            "Set exported=false for all internal activities/providers/receivers unless an Android framework contract requires otherwise.",
            "Do not include ad, analytics, crash-upload, remote-config, or social SDKs.",
            "Generate a dependency inventory and review transitive manifests before each release.",
        ]
    )
    doc.add_heading("Child-safety interaction rules", level=2)
    add_bullets(
        doc,
        [
            "No external links, purchases, ratings prompts, notifications, or content downloads in child mode.",
            "Parent gate protects settings, import/export, reset, backup restore, licensing/source screens, and app exit confirmation if provided.",
            "Home and system lifecycle transitions always save; a child cannot be trapped behind a save dialog.",
            "Immersive mode may hide system bars, but the app must not claim kiosk security; Fire OS gestures can still expose system UI.",
            "Imported art is a parent-only local action. The app does not browse the web or accept content from another app automatically.",
        ]
    )
    doc.add_heading("Threats and mitigations", level=2)
    add_table(
        doc,
        ["Threat / failure", "Mitigation"],
        [
            ("Corrupt imported pack", "Stage, checksum, bound sizes/counts, reject unsupported schema, never execute embedded content."),
            ("ZIP path traversal / decompression bomb", "Normalize paths under staging root; enforce count, byte, and expansion limits."),
            ("Accidental reset", "Parent gate, named confirmation, optional automatic pre-reset backup."),
            ("Keystore loss / signature mismatch", "Back up release keystore securely; export progress before uninstall/re-sign."),
            ("Partial write / power loss", "Append+CRC journal, temp+fsync+rename snapshots, repair flag."),
            ("Unsupported path complexity", "Host validator limits; runtime defensive limits and friendly fallback."),
            ("Sensitive logs", "No PII exists; release logging omits file paths and command payloads; debug logging disabled in release."),
        ],
        [3100, 6260],
        font_size=8.4,
    )


def add_performance(doc: Document):
    doc.add_heading("Performance and resource budgets", level=1)
    add_para(
        doc,
        "The Fire HD 10 default heap is 128 MB, so the app must operate comfortably without android:largeHeap. Budgets "
        "are design limits and release-test assertions, not estimates to be ignored."
    )
    doc.add_heading("Memory budget", level=2)
    add_table(
        doc,
        ["Area", "Steady target", "Peak rule"],
        [
            ("Compose/UI and models", "< 22 MB", "No full definitions retained for closed drawings."),
            ("Interactive stroke bitmap", "6-8 MB", "One ARGB_8888 viewport bitmap; cap long edge at 1600 px."),
            ("Reusable scratch/masks", "< 12 MB", "Reuse; ALPHA_8 where possible; no per-region bitmap cache."),
            ("Current paths/hit regions", "< 10 MB", "Reject art above complexity limits."),
            ("Thumbnail LRU", "8 MB", "Sampled decode; clear before export/low-memory."),
            ("Database/journal buffers", "< 6 MB", "Stream commands and backups; bounded buffers."),
            ("Export temporary bitmap", "0 steady / ~13 MB peak", "Allocate only after cache eviction; release immediately."),
            ("Headroom", ">= 35 MB", "Measured app heap stays <100 MB during worst-case session."),
        ],
        [3100, 1900, 4360],
        font_size=8.4,
    )
    doc.add_heading("Performance service levels on KFTUWI", level=2)
    add_table(
        doc,
        ["Metric", "Target", "Measurement"],
        [
            ("Cold launch to usable catalog", "p95 <= 2.5 s", "30 airplane-mode launches, release build."),
            ("Open drawing after tap", "p95 <= 1.5 s", "10 simple + 10 complex drawings."),
            ("Touch-to-visible mark", "p95 <= 50 ms", "Frame timeline / high-speed observation."),
            ("Interactive frame time", ">=95% frames <= 16.7 ms; none >100 ms", "30-minute scribble trace."),
            ("Catalog scroll", ">=55 fps median with 250 entries", "Release build, cold thumbnail cache then warm."),
            ("Action durable", "<=750 ms after ACTION_UP", "Injected process kill after save acknowledgement."),
            ("Return home", "<=300 ms to responsive catalog", "Preview may finalize asynchronously."),
            ("Resume progress", "p95 <= 1.5 s", "Checkpoint plus 30-command replay."),
            ("APK size", "<100 MB for 100 drawings", "Signed universal APK."),
            ("Reliability", "0 ANR / crash / OOM in 30-minute stress", "KFTUWI repeated three times."),
        ],
        [2850, 2500, 4010],
        font_size=8.2,
    )
    doc.add_heading("Degradation policy", level=2)
    add_steps(
        doc,
        [
            "On low-memory callback, clear thumbnail and definition caches, cancel nonessential preview work, and retain active session state.",
            "If an export bitmap cannot allocate, retry once at 1600 x 1200 and explain the reduced resolution to the parent.",
            "If sparkle preview misses the frame budget, reduce preview stamps; preserve committed/export density.",
            "If a definition exceeds runtime limits despite validation, refuse to open it and keep the catalog usable.",
        ]
    )


def add_testing(doc: Document):
    doc.add_heading("Testing and verification", level=1)
    doc.add_heading("Test layers", level=2)
    add_table(
        doc,
        ["Layer", "Coverage"],
        [
            ("Pure unit", "Viewport matrices, hit order, path bounds, reducer, undo/redo, completion, style seeds."),
            ("Serialization", "Golden journal bytes, backward read, CRC failure, truncated record, unknown optional field."),
            ("Room/DataStore", "DAO behavior, migrations, transactional repair, preference defaults."),
            ("Renderer golden", "Solid/gradient/sparkle/erase at 1x and 2x; image diff with tolerance."),
            ("Content validator", "Valid fixtures and every rejection rule, including malicious ZIP cases."),
            ("Compose UI", "Catalog states, selection state, parent gate, large font scale, content descriptions."),
            ("Instrumentation", "Lifecycle, system back/home, rotation/adaptive layout, SAF export/import."),
            ("Physical Fire tablet", "Latency, memory, touch, immersive UI, long session, install/update."),
            ("Exploratory toddler/parent", "Discoverability, accidental activation, fatigue, confusing feedback."),
        ],
        [2200, 7160],
        font_size=8.4,
    )
    doc.add_heading("Critical acceptance scenarios", level=2)
    scenarios = [
        ("AT-01", "Offline first run", "Enable airplane mode, clear app data, launch.", "Catalog appears; drawing opens; no network error."),
        ("AT-02", "Strict brush", "Start in one region and drag across three outlines.", "Pixels remain in first region; outline intact."),
        ("AT-03", "Free brush", "Disable strict mode and repeat AT-02.", "Stroke crosses boundaries continuously."),
        ("AT-04", "Fill/effects replay", "Apply gradient and sparkle, force-stop, reopen.", "Same colors and sparkle placement."),
        ("AT-05", "Undo tail", "Make 35 mixed actions; undo 30; redo 30.", "State equals command replay; controls disable correctly."),
        ("AT-06", "Checkpoint", "Create 131 actions and reopen.", "Checkpoint loads; latest 30 remain undoable."),
        ("AT-07", "Crash tail", "Truncate final journal record.", "Valid prefix loads; app marks/repairs state; no crash."),
        ("AT-08", "Lifecycle stress", "Color, Home, lock/unlock, rotate, return, force-stop.", "Last completed action and tool settings survive."),
        ("AT-09", "Catalog capacity", "Install 250-item test catalog and scroll all categories.", "No OOM; performance service level met."),
        ("AT-10", "Bad art", "Open definitions with open path, duplicate ID, oversize commands.", "Build/import rejects; runtime fallback works."),
        ("AT-11", "Backup round trip", "Export, clear app data, restore backup.", "Compatible progress/previews return."),
        ("AT-12", "Signed update", "Install v1, color, install v2 with adb install -r.", "Progress retained; DB migration passes."),
        ("AT-13", "Permission/privacy", "Inspect merged manifest and network trace.", "Only approved permissions; zero network traffic."),
        ("AT-14", "Long session", "30 minutes of rapid strokes/effects across 10 drawings.", "No crash, ANR, OOM, or unrecovered work."),
        ("AT-15", "Parent protection", "Toddler-style random taps/holds, then adult gate.", "No destructive action before gate; adult completes tasks."),
    ]
    add_table(
        doc,
        ["ID", "Scenario", "Procedure", "Expected"],
        scenarios,
        [900, 1850, 3350, 3260],
        font_size=7.8,
    )
    doc.add_heading("Release evidence", level=2)
    add_bullets(
        doc,
        [
            "Signed APK SHA-256, versionName/versionCode, git commit, dependency lock/version catalog, and build command.",
            "KFTUWI device model, Fire OS build, test date, and acceptance result.",
            "Android Lint, unit, instrumentation, migration, content validator, and release-manifest reports.",
            "Memory/frame traces for the worst complex drawing and 30-minute session.",
            "Restore-tested keystore backup and a sample .acbbackup round trip.",
        ]
    )


def add_build_install(doc: Document):
    doc.add_heading("Build, signing, and Fire tablet installation", level=1)
    doc.add_heading("Project configuration baseline", level=2)
    add_code(
        doc,
        """android {
    namespace = "com.avery.coloringbook"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.avery.coloringbook"
        minSdk = 30
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }

    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

// Baseline: AGP 9.2.x, Gradle 9.4.1, JDK 17.
// Pin exact stable AndroidX versions in gradle/libs.versions.toml.""",
        caption="Configuration intent; use the exact current patch versions selected at project initialization.",
    )
    doc.add_heading("Release signing", level=2)
    add_bullets(
        doc,
        [
            "Create one release keystore outside the repository; store two encrypted backups and the passwords separately.",
            "Load signing values from a local uncommitted properties file or environment variables, never source control.",
            "Use the same package name and signing key for every update. Android rejects a differently signed in-place update.",
            "Keep minification/resource shrinking enabled only after renderer/content reflection rules are tested. The first internal release may disable minify for diagnosis.",
            "Archive the signed APK, mapping file if minified, checksums, source commit, and content-pack checksums.",
        ]
    )
    doc.add_heading("Prepare the Fire tablet", level=2)
    add_steps(
        doc,
        [
            "On the tablet, open Settings > Device Options > About Fire Tablet and tap Serial Number seven times to reveal Developer Options. [S3]",
            "Open Developer Options and enable USB debugging. Connect the tablet by USB-C and approve the computer's debugging key. [S3]",
            "On the development computer, install Android Studio or Android SDK Platform Tools and run adb devices. Confirm a device is listed. [S3][S4]",
        ]
    )
    doc.add_heading("Build and install", level=2)
    add_code(
        doc,
        """# Run verification and build the signed release APK.
./gradlew clean lint test assembleRelease

# Confirm the target tablet is visible.
adb devices

# First private install.
adb install app/build/outputs/apk/release/app-release.apk

# Later update; same package and signing key preserve progress.
adb install -r app/build/outputs/apk/release/app-release.apk""",
        caption="Amazon documents adb install for Fire tablet sideloading. [S4]",
    )
    add_callout(
        doc,
        "Data warning",
        "Do not uninstall to resolve a signing mismatch unless a parent backup exists. Uninstalling removes Room and "
        "app-specific progress files. [S6]",
        color=RED,
    )
    doc.add_heading("Optional distribution later", level=2)
    add_para(
        doc,
        "If the app is later submitted to the Amazon Appstore, re-run device filtering, target API, privacy, content, "
        "and child-directed-app reviews. Do not add Amazon services unless a new product requirement needs them. The "
        "private sideloaded release requires none."
    )


def add_delivery(doc: Document):
    doc.add_heading("Delivery plan, risks, and definition of done", level=1)
    doc.add_heading("Implementation sequence", level=2)
    add_table(
        doc,
        ["Milestone", "Outcome", "Exit gate"],
        [
            ("M0 - Device spike", "Custom View renders/ clips 5 complex definitions.", "Strict-mode pixels, memory, and frame trace pass on KFTUWI."),
            ("M1 - Catalog shell", "Compose catalog, categories, lazy thumbnails, navigation.", "250 synthetic entries scroll within budget."),
            ("M2 - Core engine", "Brush, fill, eraser, colors, widths, undo/redo.", "AT-02, AT-03, AT-05 and renderer goldens pass."),
            ("M3 - Persistence", "Journal, checkpoints, previews, completion, recovery.", "AT-04, AT-06, AT-07, AT-08 pass."),
            ("M4 - Effects/parent", "Gradients, sparkles, settings, parent gate, export.", "Deterministic replay and parent tests pass."),
            ("M5 - Content pipeline", "Converter/validator plus 24 usability drawings.", "All packs validate; toddler usability round completed."),
            ("M6 - Family content", "Grow to 100 authorized drawings and 10 categories.", "Catalog/content QA and size budget pass."),
            ("M7 - Release hardening", "Signing, backup, migrations, full device evidence.", "All P0/P1 acceptance tests and DoD pass."),
        ],
        [1900, 3960, 3500],
        font_size=8.2,
    )
    doc.add_heading("Risk register", level=2)
    add_table(
        doc,
        ["Risk", "Likelihood / impact", "Mitigation / trigger"],
        [
            ("Complex clip paths miss frame budget", "Medium / High", "M0 spike; simplify paths; precompute; dirty invalidation; cap commands."),
            ("Bitmap memory causes OOM", "Medium / High", "One viewport bitmap; 8 MB thumbnail cache; no per-region masks; export eviction."),
            ("Line art has gaps/non-fillable areas", "High / Medium", "Strict authoring rules, debug region render, automated validator."),
            ("Content creation dominates schedule", "High / Medium", "Stage counts 8/24/100; reusable pipeline; prioritize broad toddler-friendly art."),
            ("Progress breaks after content update", "Medium / High", "Stable IDs, contentVersion, explicit migration map, backup tests."),
            ("Fire OS behavior differs from emulator", "Medium / High", "KFTUWI is mandatory gate from M0 onward."),
            ("Sparkle/gradient output differs after replay", "Low / Medium", "Persist all parameters and seed; golden image tests."),
            ("Release key lost or changed", "Low / High", "Two encrypted backups; documented custodian; restore drill."),
            ("Toddler exits or opens parent controls", "Medium / Medium", "Immersive UI, one-step Home save, three-second gate; acknowledge no kiosk guarantee."),
            ("Imported content attacks parser/storage", "Low / High", "Parent-only SAF, staging, checksums, bounded schema/ZIP validation."),
        ],
        [2600, 1900, 4860],
        font_size=8.1,
    )
    doc.add_heading("Definition of done", level=2)
    add_bullets(
        doc,
        [
            "All P0 requirements and agreed P1 family-release requirements have passing automated or documented manual evidence.",
            "A signed release APK installs and updates on model KFTUWI using adb install -r without losing progress.",
            "At least 24 validated drawings are present for usability release; 100 validated drawings are present for family release.",
            "All critical acceptance scenarios pass on the physical tablet; no crash, ANR, or OOM occurs in repeated 30-minute stress runs.",
            "Merged manifest contains no INTERNET permission and no unapproved exported component or sensitive permission.",
            "Cold start, load, drawing latency, memory, catalog scrolling, and save durability meet the budgets in this SDD.",
            "Journal/database migrations and backup/restore are tested from every released schema/version.",
            "Release keystore backup, build instructions, artifact checksum, source commit, and content licenses are archived.",
            "A parent can install, back up, restore, update, and recover a corrupt drawing using the documented flows.",
            "Known deviations from this SDD are recorded, risk-assessed, and approved before release.",
        ]
    )


def add_appendices(doc: Document):
    doc.add_heading("Appendices", level=1)
    doc.add_heading("Recommended project structure", level=2)
    add_code(
        doc,
        """app/
  src/main/
    java/com/avery/coloringbook/
      app/
      ui/catalog/
      ui/drawing/
      ui/settings/
      engine/
      domain/
      data/catalog/
      data/progress/
      data/settings/
      export/
    assets/catalog/
      catalog.json
      drawings/
      thumbnails/
    res/
  src/test/
  src/androidTest/
tools/
  content-validator/
  fixtures/
docs/
  SDD.docx
  architecture-decisions/""",
    )
    doc.add_heading("Key invariants checklist", level=2)
    add_bullets(
        doc,
        [
            "Canonical coordinates are the only persisted geometry coordinates.",
            "drawingId and regionId are stable identities, never array positions.",
            "Line art is never mutated by brush, fill, effect, or eraser commands.",
            "Strict strokes use the pointer-down region for the full command.",
            "Every procedural effect stores its seed and complete parameters.",
            "A completed action is journaled; an in-progress gesture may be discarded after a crash.",
            "Room references only stable files; previews are derived and repairable.",
            "No full-screen bitmap is copied per undo action.",
            "No critical state depends on removable storage or cache.",
            "The release works in airplane mode and has no INTERNET permission.",
        ]
    )
    doc.add_heading("Source and implementation references", level=2)
    sources = [
        (
            "S1",
            "Amazon Fire Tablet Specifications - Fire HD 10 (2023, 13th Gen)",
            "https://developer.amazon.com/docs/device-specs/ft-device-specifications-firehd-models.html?v=firehd10_2023",
        ),
        (
            "S2",
            "Amazon Fire OS 8 for Fire Tablets",
            "https://developer.amazon.com/docs/fire-tablets/fire-os-8.html",
        ),
        (
            "S3",
            "Amazon Connect to Fire Tablet through ADB",
            "https://developer.amazon.com/docs/fire-tablets/connecting-adb-to-device.html",
        ),
        (
            "S4",
            "Amazon Run Your App on a Fire Tablet",
            "https://developer.amazon.com/docs/fire-tablets/ft-test-app-on-emulator-or-tablet.html",
        ),
        (
            "S5",
            "Android Developers - Save data in a local database using Room",
            "https://developer.android.com/training/data-storage/room",
        ),
        (
            "S6",
            "Android Developers - Access app-specific files",
            "https://developer.android.com/training/data-storage/app-specific",
        ),
        (
            "S7",
            "Android Developers - Graphics in Compose",
            "https://developer.android.com/develop/ui/compose/graphics/draw/overview",
        ),
        (
            "S8",
            "AndroidX DataStore releases",
            "https://developer.android.com/jetpack/androidx/releases/datastore",
        ),
        (
            "S9",
            "Android Gradle Plugin 9.2 release notes",
            "https://developer.android.com/build/releases/agp-9-2-0-release-notes",
        ),
        (
            "S10",
            "AndroidX Compose releases",
            "https://developer.android.com/jetpack/androidx/releases/compose",
        ),
        (
            "S11",
            "AndroidX Room releases",
            "https://developer.android.com/jetpack/androidx/releases/room",
        ),
        (
            "S12",
            "Android Developers - Storage Access Framework documents and files",
            "https://developer.android.com/training/data-storage/shared/documents-files",
        ),
    ]
    for sid, title, url in sources:
        p = doc.add_paragraph(style="Normal")
        p.paragraph_format.space_after = Pt(4)
        lead = p.add_run(f"[{sid}] ")
        set_run_font(lead, color=NAVY, bold=True)
        add_hyperlink(p, title, url)

    doc.add_heading("Glossary", level=2)
    add_table(
        doc,
        ["Term", "Meaning"],
        [
            ("Canonical coordinates", "Drawing-space units independent of screen pixels; default viewBox 2048 x 1536."),
            ("Checkpoint", "Flattened stroke raster plus current state that bounds journal replay and memory."),
            ("Command", "Immutable, versioned user action that can be serialized and replayed."),
            ("Definition", "Validated runtime JSON describing one drawing's regions, outline, metadata, and version."),
            ("Dirty rectangle", "Smallest screen area that needs redraw after a command."),
            ("Hit order", "Explicit ordering used when more than one region contains a touch point."),
            ("Region", "Closed fillable path with a stable regionId."),
            ("SAF", "Android Storage Access Framework; parent-mediated file picker for import/export."),
            ("Strict mode", "Stay-within-lines behavior that clips a stroke to its pointer-down region."),
            ("Stroke checkpoint", "Lossless raster of compacted older stroke/erase commands."),
        ],
        [2500, 6860],
        font_size=8.5,
    )
    add_callout(
        doc,
        "Next artifact",
        "The implementation should begin with M0: a minimal Android Studio project, five validator-approved drawings, "
        "and an on-device clip/performance spike. This SDD is detailed enough to derive the project backlog and code skeleton.",
        color=BLUE,
    )


def audit_docx_structure(doc: Document):
    # Lightweight build-time audit aligned to the selected preset.
    section = doc.sections[0]
    assert round(section.page_width.inches, 2) == 8.50
    assert round(section.page_height.inches, 2) == 11.00
    assert all(
        round(value.inches, 2) == 1.00
        for value in (
            section.top_margin,
            section.bottom_margin,
            section.left_margin,
            section.right_margin,
        )
    )
    assert doc.styles["Normal"].font.name == FONT_BODY
    assert doc.styles["Normal"].font.size.pt == 11
    assert doc.styles["Heading 1"].font.size.pt == 16
    assert doc.styles["Heading 2"].font.size.pt == 13
    assert doc.styles["Heading 3"].font.size.pt == 12
    for table in doc.tables:
        grid = table._tbl.tblGrid
        widths = [int(col.get(qn("w:w"))) for col in grid.findall(qn("w:gridCol"))]
        assert sum(widths) == CONTENT_WIDTH_DXA
        tbl_w = table._tbl.tblPr.find(qn("w:tblW"))
        assert tbl_w is not None and int(tbl_w.get(qn("w:w"))) == CONTENT_WIDTH_DXA
        tbl_ind = table._tbl.tblPr.find(qn("w:tblInd"))
        assert tbl_ind is not None and int(tbl_ind.get(qn("w:w"))) == TABLE_INDENT_DXA


def build():
    architecture = ASSET_DIR / "architecture.png"
    render_stack = ASSET_DIR / "render_stack.png"
    save_flow = ASSET_DIR / "save_flow.png"
    wireframe = ASSET_DIR / "wireframe.png"
    draw_architecture(architecture)
    draw_render_stack(render_stack)
    draw_save_flow(save_flow)
    draw_wireframe(wireframe)

    doc = Document()
    set_document_properties(doc)
    setup_styles(doc)
    setup_sections(doc)
    doc._bullet_num_id = add_numbering_definition(doc, kind="bullet")
    doc._decimal_num_id = add_numbering_definition(doc, kind="decimal")

    add_cover(doc)
    doc.add_page_break()
    add_front_matter(doc)
    doc.add_page_break()
    add_executive_summary(doc)
    add_product_definition(doc)
    add_platform(doc)
    add_users_and_journeys(doc)
    add_requirements(doc)
    add_ux(doc, wireframe)
    add_architecture(doc, architecture)
    add_engine(doc, render_stack)
    add_content(doc)
    add_persistence(doc, save_flow)
    add_security(doc)
    add_performance(doc)
    add_testing(doc)
    add_build_install(doc)
    add_delivery(doc)
    add_appendices(doc)

    audit_docx_structure(doc)
    doc.save(OUTPUT)
    print(OUTPUT)


if __name__ == "__main__":
    build()
