"""Makes the sample book for the tests: python scripts/sample_epub.py <folder>. Needs Pillow."""
import io, sys, zipfile
from pathlib import Path
from PIL import Image, ImageDraw

INK, VIOLET, PINK, GOLD = "#1D1830", "#8B6CFF", "#FF5FA2", "#FFC94D"


def jpeg(image):
    out = io.BytesIO()
    image.save(out, "JPEG", quality=88)
    return out.getvalue()


def cover():
    image = Image.new("RGB", (900, 1350), INK)
    draw = ImageDraw.Draw(image)
    side, tall = 150, 130
    for row in range(11):
        for column in range(-1, 13):
            colour = [VIOLET, None, PINK, INK, GOLD, None, VIOLET][(row * 5 + column * 3) % 7]
            if colour:
                x, y, up = column * side // 2, row * tall, (row + column) % 2
                points = [(x + 6, y + tall - 6), (x + side - 6, y + tall - 6), (x + side // 2, y + 8)]
                draw.polygon(points if up else [(a, 2 * y + tall - b) for a, b in points], colour)
    draw.rectangle((90, 520, 810, 800), "#F4F1FB")
    draw.text((450, 620), "The Lamplighter", INK, font_size=84, anchor="mm")
    draw.text((450, 720), "A sample book", "#544F63", font_size=44, anchor="mm")
    return jpeg(image)


def harbour():
    image = Image.new("RGB", (1200, 750))
    draw = ImageDraw.Draw(image)
    for y in range(750):
        t = min(1, y / 480)
        draw.line((0, y, 1200, y), tuple(int(a + (b - a) * t) for a, b in zip((38, 32, 80), (255, 170, 120))))
    draw.ellipse((820, 330, 960, 470), "#FFE3A8")
    draw.rectangle((0, 480, 1200, 750), "#2B3A67")
    for i in range(60):
        x, y = (i * 197) % 1200, 490 + (i * 89) % 250
        draw.line((x, y, x + 60, y), "#5C6FA8", 3)
    draw.polygon([(200, 480), (260, 160), (320, 160), (380, 480)], "#F4F1FB")
    draw.rectangle((250, 110, 330, 160), "#FFC94D")
    draw.polygon([(240, 110), (290, 60), (340, 110)], "#B4276B")
    return jpeg(image)


def drawing():
    """Black lines on a clear background, as many books have them."""
    image = Image.new("RGBA", (600, 300), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    draw.line((40, 250, 560, 250), "black", 4)
    draw.polygon([(250, 250), (270, 80), (330, 80), (350, 250)], outline="black", width=4)
    draw.rectangle((265, 50, 335, 80), outline="black", width=4)
    draw.text((370, 150), "12 m", "black", font_size=36)
    out = io.BytesIO()
    image.save(out, "PNG")
    return out.getvalue()


CSS = """
@import url("https://example.org/must-not-load.css");
@font-face { font-family: Far; src: url(https://example.org/must-not-load.ttf); }
.slanted { font-style: italic }
p.middle { text-align: center }
.unseen { display: none }
"""

EVENINGS = [
    "The lamplighter came down the hill at the same hour every evening, with the ladder on one shoulder and the long "
    "brass pole on the other. Children counted the lamps behind the windows. There were forty-one of them, and he had "
    "never once missed any.",
    "On the harbour wall the wind was stronger. He leaned the ladder against the post, waited for the gust to pass and "
    "climbed. The glass was wet with salt. He wiped it with his sleeve, opened the little door and turned the key.",
    "\u201cYou could leave this one out,\u201d the fishmonger said from below. \u201cNobody walks here at night.\u201d",
    "\u201cSomebody might,\u201d he said, and lit it.",
    "From up there he could see the whole row, one light after the other, back to the square and up the hill to his own "
    "door. It looked like a sentence that somebody had written very slowly, and that would be read by whoever came home last.",
    "When the electric lamps arrived in spring, the town gave him a clock. He hung it in the kitchen. Every evening at "
    "the same hour it struck, and he looked out of the window and counted to forty-one.",
]


def page(title, body):
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n<!DOCTYPE html>\n'
        '<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="en">'
        f'<head><title>{title}</title><link rel="stylesheet" type="text/css" href="style.css"/></head>'
        f"<body>{body}</body></html>"
    )


def paragraphs(shift, count):
    return "".join(f"<p>{EVENINGS[(shift + i) % len(EVENINGS)]}</p>" for i in range(count))


PAGES = {
    "cover": ("Cover", '<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 900 1350">'
              '<image width="900" height="1350" xlink:href="images/cover.jpg"/></svg>'),
    "one": ("The Hill", "<h1>1. The Hill</h1>"
            '<p class="middle slanted">In which the lamps are counted</p>' + paragraphs(0, 6) +
            '<p>The harbour has <a href="two.xhtml#wall">a chapter of its own</a>, and a word may need a note.'
            '<a epub:type="noteref" href="notes.xhtml#n1"><sup>1</sup></a> A <a href="https://example.org">link to a website</a> asks first.</p>'
            + paragraphs(2, 6)),
    "two": ("The Harbour", "<h1>2. The Harbour</h1>" + paragraphs(1, 3) +
            '<h2 id="wall">The wall</h2><figure><img src="images/harbour.jpg" alt="A lighthouse at sunset"/>'
            '<figcaption class="middle">The harbour at the hour of the lamps</figcaption></figure>' + paragraphs(3, 5) +
            '<p>The last lamp, drawn from memory:</p><p><img src="images/drawing.png" alt="Drawing of a lamp, 12 m tall"/></p>'
            '<img src="https://example.org/must-not-load.gif" alt="A picture from the internet shows only this line"/>'
            '<script>document.write("This must never appear")</script><p class="unseen">This must never appear</p>'
            "<table><tr><th>Street</th><th>Lamps</th></tr><tr><td>Hill</td><td>19</td></tr><tr><td>Square</td><td>8</td></tr>"
            "<tr><td>Harbour</td><td>14</td></tr></table>" + paragraphs(0, 4)),
    "three": ("The Clock", "<h1>3. The Clock</h1>" + paragraphs(5, 14) +
              "<blockquote><p>Somebody might.</p></blockquote><hr/><p class=\"middle\"><b>The end</b></p>"),
    "notes": ("Notes", '<h1>Notes</h1><p id="n1">1. Forty-one, not counting the lamp in his own kitchen. '
              '<a href="one.xhtml">Back to the first chapter</a></p>'),
}


def main(folder):
    items = "".join(f'<item id="{k}" href="{k}.xhtml" media-type="application/xhtml+xml"/>' for k in PAGES)
    spine = "".join(f'<itemref idref="{k}"/>' for k in PAGES)
    toc = "".join(f'<li><a href="{k}.xhtml">{PAGES[k][0]}</a>' +
                  ('<ol><li><a href="two.xhtml#wall">The wall</a></li></ol>' if k == "two" else "") + "</li>"
                  for k in PAGES if k != "cover")
    files = {
        "META-INF/container.xml": '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">'
        '<rootfiles><rootfile full-path="book/package.opf" media-type="application/oebps-package+xml"/></rootfiles></container>',
        "book/package.opf": '<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">'
        '<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">reader-sample</dc:identifier>'
        "<dc:title>The Lamplighter</dc:title><dc:language>en</dc:language>"
        '<meta property="dcterms:modified">2026-12-28T00:00:00Z</meta></metadata><manifest>'
        '<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>'
        '<item id="css" href="style.css" media-type="text/css"/>'
        '<item id="img0" href="images/cover.jpg" media-type="image/jpeg" properties="cover-image"/>'
        '<item id="img1" href="images/harbour.jpg" media-type="image/jpeg"/><item id="img2" href="images/drawing.png" media-type="image/png"/>'
        f"{items}</manifest><spine>{spine}</spine></package>",
        "book/nav.xhtml": page("Contents", f'<nav epub:type="toc"><h1>Contents</h1><ol>{toc}</ol></nav>'),
        "book/style.css": CSS,
        "book/images/cover.jpg": cover(), "book/images/harbour.jpg": harbour(), "book/images/drawing.png": drawing(),
        **{f"book/{k}.xhtml": page(*v) for k, v in PAGES.items()},
    }
    with zipfile.ZipFile(Path(folder) / "sample.epub", "w") as z:
        def add(name, data, how):
            info = zipfile.ZipInfo(name, (2026, 12, 28, 0, 0, 0))
            info.compress_type = how
            z.writestr(info, data)
        add("mimetype", "application/epub+zip", zipfile.ZIP_STORED)
        for name, data in files.items():
            add(name, data, zipfile.ZIP_DEFLATED)


main(sys.argv[1])
