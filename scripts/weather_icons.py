#!/usr/bin/env python3
"""
Draws HomeBoard's weather icons once and writes them for both apps:
  - Android vector drawables: app/src/main/res/drawable/wx_*.xml and nav_weather.xml
  - Web: web/src/weatherIcons.ts (SVG strings), plus the nav icon in web/src/icons.ts

Run from the repository root:  python3 scripts/weather_icons.py
"""
import json
import math
import os
import re

SUN = "#FFB020"
CLOUD = "#C9D3E3"
CLOUD_DARK = "#9AA8BF"
STORM_CLOUD = "#7C8AA5"
RAIN = "#3B82F6"
SNOW = "#93C5FD"
BOLT = "#FACC15"
MOON = "#F5D77A"
FOG = "#A8B4C8"

# Shapes on a 64x64 canvas. Each shape: ("path", d, fill) or ("stroke", d, color, width).
CLOUD_D = "M18,46 h30 a10,10 0 0 0 0,-20 a14,14 0 0 0 -27,-3 a11,11 0 0 0 -3,23 z"


def circle_d(cx, cy, r):
    return f"M{cx - r:.2f},{cy:.2f} a{r},{r} 0 1 0 {2 * r},0 a{r},{r} 0 1 0 {-2 * r},0 z"


def moved(d, dx, dy, s):
    """Scales a path by s and moves it by (dx, dy). Only handles the commands used here."""
    out = []
    for tok in re.findall(r"[MmHhVvLlAaZz]|-?\d+(?:\.\d+)?", d):
        out.append(tok)
    res, i, cmd = [], 0, None
    while i < len(out):
        t = out[i]
        if t.isalpha():
            cmd = t
            res.append(t)
            i += 1
            continue
        if cmd == "M" or cmd == "L":
            x, y = float(out[i]), float(out[i + 1])
            res.append(f"{x * s + dx:.2f},{y * s + dy:.2f}")
            i += 2
        elif cmd in "ml":
            res.append(f"{float(out[i]) * s:.2f},{float(out[i + 1]) * s:.2f}")
            i += 2
        elif cmd in "hv":
            res.append(f"{float(out[i]) * s:.2f}")
            i += 1
        elif cmd == "a":
            rx, ry, rot, la, sw, x, y = out[i:i + 7]
            res.append(f"{float(rx) * s:.2f},{float(ry) * s:.2f} {rot} {la} {sw} {float(x) * s:.2f},{float(y) * s:.2f}")
            i += 7
        else:
            raise ValueError(cmd)
    return " ".join(res)


def cloud(dx=0.0, dy=0.0, s=1.0, color=CLOUD):
    return ("path", moved(CLOUD_D, dx, dy, s), color)


def sun(cx=32, cy=32, r=11, color=SUN):
    shapes = []
    for k in range(8):
        a = k * math.pi / 4
        c, s = math.cos(a), math.sin(a)
        shapes.append(("stroke", f"M{cx + (r + 5) * c:.2f},{cy + (r + 5) * s:.2f} L{cx + (r + 10) * c:.2f},{cy + (r + 10) * s:.2f}", color, 4))
    shapes.append(("path", circle_d(cx, cy, r), color))
    return shapes


def moon(cx=30, cy=30, r=14, color=MOON):
    """A crescent: a circle with a bite taken out of its upper right."""
    ox, oy, orr = cx + r * 0.55, cy - r * 0.45, r * 0.82   # the circle that takes the bite
    d = math.hypot(ox - cx, oy - cy)
    a = (r * r - orr * orr + d * d) / (2 * d)
    h = math.sqrt(max(r * r - a * a, 0))
    mx, my = cx + a * (ox - cx) / d, cy + a * (oy - cy) / d
    p1 = (mx + h * (oy - cy) / d, my - h * (ox - cx) / d)
    p2 = (mx - h * (oy - cy) / d, my + h * (ox - cx) / d)
    return [("path", f"M{p1[0]:.2f},{p1[1]:.2f} A{r},{r} 0 1 0 {p2[0]:.2f},{p2[1]:.2f} A{orr:.2f},{orr:.2f} 0 0 1 {p1[0]:.2f},{p1[1]:.2f} Z", color)]


def drops(color=RAIN, xs=(22, 33, 44), y=48, n=1):
    return [("stroke", f"M{x},{y} L{x - 4},{y + 10}", color, 4) for x in xs]


def flakes(color=SNOW):
    return [("path", circle_d(x, y, 3.2), color) for x, y in ((22, 52), (33, 57), (44, 52))]


ICONS = {
    "clear": sun(),
    "clear_night": moon(31, 33, 18),
    "partly": sun(24, 24, 9) + [cloud(6, 10, 0.95)],
    "partly_night": moon(24, 22, 13) + [cloud(6, 10, 0.95)],
    "cloudy": [cloud(-2, 2, 1.0, CLOUD_DARK), cloud(4, 8, 0.95)],
    "fog": [cloud(2, -6, 1.0, CLOUD_DARK)] + [("stroke", f"M{a},{y} L{b},{y}", FOG, 4) for a, b, y in ((14, 50, 48), (20, 56, 56))],
    "drizzle": [cloud(2, -4, 1.0, CLOUD_DARK)] + [("stroke", f"M{x},50 L{x - 2},55", RAIN, 4) for x in (24, 34, 44)],
    "rain": [cloud(2, -4, 1.0, CLOUD_DARK)] + drops(),
    "snow": [cloud(2, -4, 1.0, CLOUD_DARK)] + flakes(),
    "storm": [cloud(2, -4, 1.0, STORM_CLOUD), ("path", "M34,44 L26,56 H33 L29,64 L41,50 H34 L38,44 Z", BOLT)],
}

NAV = sun(26, 26, 10) + [cloud(8, 12, 0.95, "#E3EAF5")]


def to_svg(shapes):
    parts = []
    for sh in shapes:
        if sh[0] == "path":
            parts.append(f'<path d="{sh[1]}" fill="{sh[2]}"/>')
        else:
            parts.append(f'<path d="{sh[1]}" fill="none" stroke="{sh[2]}" stroke-width="{sh[3]}" stroke-linecap="round"/>')
    return '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">' + "".join(parts) + "</svg>"


def to_vector(shapes, comment):
    def argb(c):
        return "#FF" + c.lstrip("#").upper()
    parts = []
    for sh in shapes:
        if sh[0] == "path":
            parts.append(f'    <path android:fillColor="{argb(sh[2])}" android:pathData="{sh[1]}" />')
        else:
            parts.append(f'    <path android:strokeColor="{argb(sh[2])}" android:strokeWidth="{sh[3]}" android:strokeLineCap="round"\n'
                         f'        android:pathData="{sh[1]}" />')
    return ('<?xml version="1.0" encoding="utf-8"?>\n'
            f'<!-- {comment} Generated by scripts/weather_icons.py. -->\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    android:width="64dp" android:height="64dp" android:viewportWidth="64" android:viewportHeight="64">\n'
            + "\n".join(parts) + "\n</vector>\n")


def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    drawable = os.path.join(root, "app/src/main/res/drawable")
    for name, shapes in ICONS.items():
        with open(os.path.join(drawable, f"wx_{name}.xml"), "w") as f:
            f.write(to_vector(shapes, f"Weather icon: {name.replace('_', ' ')}."))
    with open(os.path.join(drawable, "nav_weather.xml"), "w") as f:
        f.write(to_vector(NAV, "Navigation icon: Weather."))

    ts = ("/* Weather icons (generated by scripts/weather_icons.py; same drawings as the Android app). */\n"
          "export const WEATHER_ICONS: Record<string, string> = "
          + json.dumps({k: to_svg(v) for k, v in ICONS.items()}, indent=1) + "\n")
    with open(os.path.join(root, "web/src/weatherIcons.ts"), "w") as f:
        f.write(ts)

    icons_ts = os.path.join(root, "web/src/icons.ts")
    src = open(icons_ts).read()
    m = re.search(r"= (\{.*\});", src, re.S)
    icons = json.loads(m.group(1))
    icons["weather"] = to_svg(NAV)
    with open(icons_ts, "w") as f:
        f.write(src[:m.start(1)] + json.dumps(icons, indent=1) + src[m.end(1):])
    print(f"wrote {len(ICONS)} weather icons + nav icon")


if __name__ == "__main__":
    main()
