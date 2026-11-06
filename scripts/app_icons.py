#!/usr/bin/env python3
"""
Draws the HomeBoard icon (a blank house-shaped whiteboard on its tray, with an orange marker) in its versions:

  - round:  blue circle, as on Android (the Android app's adaptive icon draws the same shapes in XML)
  - square: blue rounded square, for install icons, the README and anything else that wants a square
  - icon:   no background; the white board with a blue outline, for browser tabs and anywhere it sits on its own

Writes branding/homeboard-{round,square,icon}.svg + 512 and 1024 px PNGs, and the web app's icons in web/public.
Run from the repository root:  python3 scripts/app_icons.py   (needs Python Playwright for the PNGs)
"""
import pathlib

BLUE, ORANGE, WHITE = "#1E6FD9", "#FF7A3D", "#FFFFFF"
ROOT = pathlib.Path(__file__).resolve().parent.parent

BOARD = "M50 18 L80 42 V68 H20 V42 Z"


def glyph(board, outline, tray, outline_width):
    return (f'<path d="{BOARD}" fill="{board}" stroke="{outline}" stroke-width="{outline_width}" stroke-linejoin="round"/>'
            f'<rect x="16" y="72" width="68" height="7" rx="3.5" fill="{tray}"/>'
            f'<rect x="54" y="66" width="18" height="6" rx="3" fill="{ORANGE}"/>')


def svg(background, body, view="0 0 100 100"):
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{view}">{background}{body}</svg>\n'


ON_BLUE = glyph(WHITE, WHITE, WHITE, 4)
ROUND = svg(f'<circle cx="50" cy="50" r="50" fill="{BLUE}"/>', ON_BLUE)
SQUARE = svg(f'<rect width="100" height="100" rx="22" fill="{BLUE}"/>', ON_BLUE)
# iPhones round the corners of home-screen icons themselves, so they get the square without its own corners.
SQUARE_FULL = svg(f'<rect width="100" height="100" fill="{BLUE}"/>', ON_BLUE)
ICON = svg("", glyph(WHITE, BLUE, BLUE, 5), view="12 12 76 76")


def png(svg_text, path, px):
    from playwright.sync_api import sync_playwright
    sized = svg_text.strip().replace("<svg ", f'<svg width="{px}" height="{px}" style="display:block" ', 1)
    with sync_playwright() as p:
        b = p.chromium.launch()
        page = b.new_page(viewport={"width": px, "height": px})
        page.set_content(f'<html><head><style>html,body{{margin:0;background:transparent}}</style></head><body>{sized}</body></html>')
        page.screenshot(path=str(path), omit_background=True, clip={"x": 0, "y": 0, "width": px, "height": px})
        b.close()


def main():
    brand = ROOT / "branding"
    brand.mkdir(exist_ok=True)
    for name, text in [("round", ROUND), ("square", SQUARE), ("icon", ICON)]:
        (brand / f"homeboard-{name}.svg").write_text(text)
        for px in (512, 1024):
            png(text, brand / f"homeboard-{name}-{px}.png", px)

    web = ROOT / "web" / "public"
    (web / "icon.svg").write_text(SQUARE)          # install icon (any size) and the sign-in screen
    (web / "favicon.svg").write_text(ICON)         # browser tab
    png(ICON, web / "favicon-64.png", 64)          # tab icon for browsers without SVG favicons
    png(SQUARE, web / "icon-192.png", 192)
    png(SQUARE, web / "icon-512.png", 512)
    png(SQUARE_FULL, web / "icon-180.png", 180)    # iPhone home screen
    print("Wrote branding/ and web/public icons.")


if __name__ == "__main__":
    main()
