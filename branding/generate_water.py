"""Refit the water in logo.svg and regenerate the mark and Android drawables.

Run `python branding\\generate_water.py` from the checkout. The full SVG is
the source for the approved rower, oar, wordmark and background.
"""

import re
from pathlib import Path


# Source coordinates in logo.png: (x, upper edge, lower edge).
# The blue and violet ribbons end/start underneath the foreground cyan ribbon.
BLUE = [
    (144, 477.5, 477.5), (170, 471, 474), (210, 465, 472.3),
    (254, 462.6, 472.7), (285, 463.5, 475.1), (328, 468.1, 479.7),
    (363, 471.7, 482.5), (400, 474, 484), (430, 475.5, 483.6),
    (469, 475.9, 482.3), (510, 474, 474),
]
VIOLET = [
    (548, 473, 473), (580, 469.7, 478), (620, 467, 477.8),
    (662, 465.4, 477.3), (694, 466, 479.5), (758, 471.1, 483.8),
    (784, 472.8, 482.8), (812, 471.5, 478.8), (840, 468.2, 472.5),
    (871, 462.8, 462.8),
]
CYAN = [
    (196, 485.5, 485.5), (227, 483, 487.4), (250, 483.2, 490.2),
    (280, 485.7, 496), (322, 491.8, 503.8), (343, 492.5, 505.3),
    (370, 490.6, 504.3), (413, 484.8, 500), (459, 478.2, 494.2),
    (503, 474, 489.1), (547, 470.5, 486.4), (571, 470.6, 486.8),
    (605, 477.2, 492.4), (633, 484.8, 499.7), (661, 490.9, 503),
    (691, 493.2, 502.5), (724, 493.1, 499.9), (758, 492, 492),
]

# Gradient stops use bitmap x and optional opacity so pale tips keep their
# shape and fade into both the SVG and Android backgrounds.
WAVES = [
    ("water-blue", BLUE, [
        (144, "318bcb", .16), (174, "178fe9"), (220, "1a8af8"),
        (259, "3889fa"), (302, "7295df"), (336, "7caee4"),
        (366, "5ba9d2"), (403, "2e94bf"), (441, "2193bc", .62),
        (510, "2498b6", 0),
    ]),
    ("water-violet", VIOLET, [
        (548, "2b6eaa", 0), (588, "387ab9", .65), (622, "5b83ca"),
        (657, "7983df"), (704, "9087e8"), (750, "9680e9"),
        (790, "856fec"), (827, "7865e9"), (850, "7157cf", .8),
        (871, "8363de", .27),
    ]),
    ("water-cyan", CYAN, [
        (196, "1a77a3", 0), (220, "168cb7", .42), (279, "1299cf", .86),
        (334, "17afea"), (397, "17baf1"), (467, "1ccdf7"),
        (514, "29f0f7"), (550, "42f6ed"), (576, "34f0f5"),
        (610, "25e3fa"), (640, "2ad7f5"), (664, "26a9db"),
        (694, "278ec0", .94), (724, "237eb0", .72),
        (747, "1c6c9d", .46), (758, "20628e", 0),
    ]),
]
HIGHLIGHTS = [
    ("water-glint-blue", [(370, 468, 468), (395, 468.8, 470),
                          (421, 468.6, 468.6)],
     [(370, "418ed0", .14), (400, "409bd5", .54), (421, "3686c1", .08)]),
    ("water-glint-inner", [(622, 482.8, 482.8), (646, 482.8, 484.3),
                           (669, 483.1, 483.1)],
     [(622, "4ca8ea", 0), (646, "4ca8ea", .7), (669, "509ce4", 0)]),
    ("water-glint-cyan", [(521, 494, 494), (547, 491.5, 493.1),
                          (573, 491.7, 493.6), (598, 497.1, 497.1)],
     [(521, "40bdf0", .22), (561, "40c8ef", .8), (598, "328fce", .62)]),
]


def number(value):
    return f"{value:.3f}".rstrip("0").rstrip(".")


def ribbon(points, halo=False):
    """Build a C1 cubic outline; limiting width tangents keeps the tips closed."""
    xs, top, bottom = zip(*points)
    centers = [(a + b) / 2 for a, b in zip(top, bottom)]
    widths = [(b - a) / 2 for a, b in zip(top, bottom)]
    if halo:
        widths = [w + min(w * .35, 1.65) for w in widths]
    spans = [b - a for a, b in zip(xs, xs[1:])]

    def tangents(values):
        sec = [(b - a) / h for a, b, h in zip(values, values[1:], spans)]
        return [sec[0], *(0 if a * b <= 0 else 2 * a * b / (a + b)
                          for a, b in zip(sec, sec[1:])), sec[-1]]

    dc, dw = tangents(centers), tangents(widths)
    # Use a shared tangent on both sides of each knot while keeping all
    # Bézier width control points nonnegative.
    for i, w in enumerate(widths):
        if i:
            dw[i] = min(dw[i], 3 * w / spans[i - 1])
        if i < len(spans):
            dw[i] = max(dw[i], -3 * w / spans[i])

    def segments(sign):
        for i, h in enumerate(spans):
            j = i + 1
            c1, c2 = centers[i] + h * dc[i] / 3, centers[j] - h * dc[j] / 3
            w1 = widths[i] + h * dw[i] / 3
            w2 = widths[j] - h * dw[j] / 3
            yield ((xs[i], centers[i] + sign * widths[i]),
                   (xs[i] + h / 3, c1 + sign * w1),
                   (xs[j] - h / 3, c2 + sign * w2),
                   (xs[j], centers[j] + sign * widths[j]))

    def coords(*pairs):
        return " ".join(",".join(map(number, p)) for p in pairs)

    upper, lower = list(segments(-1)), list(segments(1))
    return ("M" + coords(upper[0][0])
            + "".join("C" + coords(*s[1:]) for s in upper)
            + "".join("C" + coords(s[2], s[1], s[0]) for s in reversed(lower))
            + "Z")


def gradient(stops):
    x0, x1 = stops[0][0], stops[-1][0]
    return x0, x1, [
        ((x - x0) / (x1 - x0), color, alpha[0] if alpha else 1)
        for x, color, *alpha in stops
    ]


def water_layers():
    for name, points, stops in WAVES:
        yield name, points, stops, True
    for name, points, stops in HIGHLIGHTS:
        yield name, points, stops, False


def svg_water():
    defs = ['<filter id="water-glow" filterUnits="userSpaceOnUse" '
            'x="130" y="450" width="752" height="65">'
            '<feGaussianBlur stdDeviation="1.05"/></filter>\n']
    paths = []
    for name, points, stops, glow in water_layers():
        x0, x1, colors = gradient(stops)
        items = "".join(
            f'<stop offset="{number(offset)}" stop-color="#{color}" stop-opacity="{number(alpha)}"/>'
            for offset, color, alpha in colors
        )
        defs.append(f'<linearGradient id="{name}" gradientUnits="userSpaceOnUse" '
                    f'x1="{x0}" x2="{x1}" y1="0" y2="0">{items}</linearGradient>\n')
        d = ribbon(points)
        if glow:
            paths.append(f'<path d="{d}" fill="url(#{name})" opacity="0.54" '
                         'filter="url(#water-glow)"/>\n')
        paths.append(f'<path d="{d}" fill="url(#{name})"/>\n')
    return "".join(defs), "".join(paths)


def android_water(mono):
    paths = []
    if mono:
        for name, points, _ in WAVES:
            paths.append(f'        <path android:name="{name}" android:fillColor="#FFFFFF" '
                         f'android:pathData="{ribbon(points)}"/>\n')
        return "".join(paths)

    for name, points, stops, glow in water_layers():
        x0, x1, colors = gradient(stops)
        layers = [("", False, 1)]
        if glow:
            layers.insert(0, ("-glow", True, .18))
        for suffix, halo, opacity in layers:
            paths.append(f'        <path android:name="{name}{suffix}" '
                         f'android:pathData="{ribbon(points, halo)}">\n'
                         '            <aapt:attr name="android:fillColor">\n'
                         f'                <gradient android:type="linear" android:startX="{x0}" '
                         f'android:startY="0" android:endX="{x1}" android:endY="0">\n')
            for offset, color, alpha in colors:
                argb = f"{round(alpha * opacity * 255):02x}{color}"
                paths.append(f'                    <item android:offset="{number(offset)}" '
                             f'android:color="#{argb}"/>\n')
            paths.append('                </gradient>\n            </aapt:attr>\n        </path>\n')
    return "".join(paths)


def generate(root):
    logo = root / "branding" / "logo.svg"
    src = logo.read_text(encoding="utf-8")
    # Keep the existing artwork verbatim; only replace the water prefix.
    ing = src.index('<linearGradient id="ing"')
    rect = re.search(r'<rect [^\n]+\n', src)
    rower = re.search(r'<path d="([^"]+)" fill="#fff" fill-rule="evenodd"/>\n', src)
    defs, paths = svg_water()
    svg_header = src[:src.index("<defs>")]
    wordmark_defs = src[ing:rect.start()]
    mark = paths + rower[0]
    logo.write_text(svg_header + "<defs>\n" + defs + wordmark_defs + rect[0]
                    + mark + src[rower.end():], encoding="utf-8", newline="\n")
    (logo.parent / "logo-mark.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="130 270 752 245" '
        'width="1504" height="490">\n<defs>\n' + defs + "</defs>\n" + mark + "</svg>\n",
        encoding="utf-8", newline="\n",
    )
    drawable = root / "app" / "src" / "main" / "res" / "drawable"
    for asset, mono in [("foreground", False), ("monochrome", True)]:
        (drawable / f"ic_launcher_{asset}.xml").write_text(
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
            '    xmlns:aapt="http://schemas.android.com/aapt"\n'
            '    android:width="108dp"\n    android:height="108dp"\n'
            '    android:viewportWidth="108"\n    android:viewportHeight="108">\n'
            '    <group android:translateX="10.9" android:translateY="20.6" '
            'android:scaleX="0.085" android:scaleY="0.085">\n'
            + android_water(mono)
            + f'        <path android:fillColor="#FFFFFF" android:fillType="evenOdd" '
              f'android:pathData="{rower[1]}"/>\n    </group>\n</vector>\n',
            encoding="utf-8", newline="\n",
        )


if __name__ == "__main__":
    generate(Path(__file__).resolve().parents[1])
