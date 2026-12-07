import math, os, sys

# ---------- примитивы ----------
def circ(cx, cy, r):
    return f"M{cx-r:.2f},{cy:.2f}a{r:.2f},{r:.2f} 0 1,0 {2*r:.2f},0a{r:.2f},{r:.2f} 0 1,0 {-2*r:.2f},0z"

def rrect(x, y, w, h, r):
    r = min(r, w/2, h/2)
    return (f"M{x+r:.2f},{y:.2f}h{w-2*r:.2f}a{r:.2f},{r:.2f} 0 0,1 {r:.2f},{r:.2f}v{h-2*r:.2f}"
            f"a{r:.2f},{r:.2f} 0 0,1 {-r:.2f},{r:.2f}h{-(w-2*r):.2f}a{r:.2f},{r:.2f} 0 0,1 {-r:.2f},{-r:.2f}"
            f"v{-(h-2*r):.2f}a{r:.2f},{r:.2f} 0 0,1 {r:.2f},{-r:.2f}z")

def ring_seg(cx, cy, r1, r2, a0, a1):
    a0r, a1r = math.radians(a0), math.radians(a1)
    p = lambda r, a: (cx + r*math.cos(a), cy + r*math.sin(a))
    x1, y1 = p(r2, a0r); x2, y2 = p(r2, a1r); x3, y3 = p(r1, a1r); x4, y4 = p(r1, a0r)
    large = 1 if (a1 - a0) > 180 else 0
    return (f"M{x1:.2f},{y1:.2f}A{r2:.2f},{r2:.2f} 0 {large},1 {x2:.2f},{y2:.2f}"
            f"L{x3:.2f},{y3:.2f}A{r1:.2f},{r1:.2f} 0 {large},0 {x4:.2f},{y4:.2f}z")

def bars(xs, heights, cy, w):
    return "".join(rrect(x - w/2, cy - h/2, w, h, w/2) for x, h in zip(xs, heights))

def play(cx, cy, s):
    # мягкий треугольник
    return (f"M{cx-s*0.42:.2f},{cy-s*0.62:.2f}v{s*1.24:.2f}c0,{s*0.12:.2f} {s*0.13:.2f},{s*0.19:.2f} {s*0.23:.2f},{s*0.13:.2f}"
            f"l{s*0.86:.2f},{-s*0.56:.2f}c{s*0.09:.2f},{-s*0.06:.2f} {s*0.09:.2f},{-s*0.2:.2f} 0,{-s*0.26:.2f}"
            f"l{-s*0.86:.2f},{-s*0.56:.2f}c{-s*0.1:.2f},{-s*0.06:.2f} {-s*0.23:.2f},0 {-s*0.23:.2f},{s*0.13:.2f}z")

def note(cx, cy, s):
    # восьмая нота
    hx, hy = cx - s*0.35, cy + s*0.55
    stem = f"M{cx+s*0.08:.2f},{cy+s*0.55:.2f}V{cy-s*0.95:.2f}c{s*0.35:.2f},{s*0.25:.2f} {s*0.75:.2f},{s*0.45:.2f} {s*0.62:.2f},{s*1.0:.2f}c{-s*0.05:.2f},{-s*0.35:.2f} {-s*0.3:.2f},{-s*0.55:.2f} {-s*0.47:.2f},{-s*0.6:.2f}V{cy+s*0.55:.2f}z"
    head = f"M{hx-s*0.45:.2f},{hy:.2f}a{s*0.45:.2f},{s*0.34:.2f} 0 1,0 {s*0.9:.2f},0a{s*0.45:.2f},{s*0.34:.2f} 0 1,0 {-s*0.9:.2f},0z"
    return stem + head

def wave(x0, x1, cy, amp, n, phase=0):
    pts = []
    steps = 60
    for i in range(steps + 1):
        x = x0 + (x1 - x0) * i / steps
        t = i / steps
        env = math.sin(math.pi * t) ** 1.5
        y = cy + amp * env * math.sin(2 * math.pi * n * t + phase)
        pts.append((x, y))
    return "M" + "L".join(f"{x:.2f},{y:.2f}" for x, y in pts)

def blob(cx, cy, r, k1, k2, ph=0):
    pts = []
    for i in range(73):
        a = i / 72 * 2 * math.pi
        k = 1 + k1 * math.sin(3 * a + ph) + k2 * math.sin(5 * a + 1.3 * ph)
        pts.append((cx + math.cos(a) * r * k, cy + math.sin(a) * r * k))
    return "M" + "L".join(f"{x:.2f},{y:.2f}" for x, y in pts) + "z"

def star4(cx, cy, r):
    k = r * 0.22
    return (f"M{cx:.2f},{cy-r:.2f}C{cx+k*0.3:.2f},{cy-k:.2f} {cx+k:.2f},{cy-k*0.3:.2f} {cx+r:.2f},{cy:.2f}"
            f"C{cx+k:.2f},{cy+k*0.3:.2f} {cx+k*0.3:.2f},{cy+k:.2f} {cx:.2f},{cy+r:.2f}"
            f"C{cx-k*0.3:.2f},{cy+k:.2f} {cx-k:.2f},{cy+k*0.3:.2f} {cx-r:.2f},{cy:.2f}"
            f"C{cx-k:.2f},{cy-k*0.3:.2f} {cx-k*0.3:.2f},{cy-k:.2f} {cx:.2f},{cy-r:.2f}z")

# ---------- заливки ----------
def solid(c): return ("solid", c)
def lin(x1, y1, x2, y2, *stops): return ("linear", (x1, y1, x2, y2), stops)
def rad(cx, cy, r, *stops): return ("radial", (cx, cy, r), stops)

FULL = "M0,0h108v108h-108z"

def L(d, fill=None, stroke=None, sw=0, cap="round"):
    return dict(d=d, fill=fill, stroke=stroke, sw=sw, cap=cap)

# ---------- набор иконок ----------
ICONS = {}

def hue_ring(cx, cy, r1, r2, colors, n=72):
    out = []
    for i in range(n):
        t = i / n
        c = lerp_palette(colors, t)
        out.append(L(ring_seg(cx, cy, r1, r2, i * 360 / n - 90, (i + 1.08) * 360 / n - 90), solid(c)))
    return out

def hx(c):
    c = c.lstrip('#')
    if len(c) == 6: c = 'FF' + c
    return int(c, 16)

def lerp_palette(cols, t):
    n = len(cols)
    x = t * n
    i = int(x) % n
    j = (i + 1) % n
    f = x - int(x)
    a, b = hx(cols[i]), hx(cols[j])
    ch = lambda v, s: (v >> s) & 255
    r = round(ch(a, 16) + (ch(b, 16) - ch(a, 16)) * f)
    g = round(ch(a, 8) + (ch(b, 8) - ch(a, 8)) * f)
    bl = round(ch(a, 0) + (ch(b, 0) - ch(a, 0)) * f)
    return f"#FF{r:02X}{g:02X}{bl:02X}"

# 1. Sunset (Dynamic Art): тёплая сфера с бороздками винила и волной
ICONS["sunset"] = dict(
    title="Sunset", sub="Dynamic Art",
    bg=[L(FULL, rad(54, 40, 80, (0, "#FF5A1E0E"), (0.6, "#FF2A0D07"), (1, "#FF120605"))),
        L(FULL, rad(20, 92, 50, (0, "#55FFB347"), (1, "#00FFB347")))],
    fg=[L(circ(54, 54, 36), rad(54, 54, 36, (0.45, "#B3FF8A4C"), (1, "#00FF8A4C"))),
        L(circ(54, 54, 23), lin(34, 32, 76, 78, (0, "#FFFFD7A8"), (0.5, "#FFFF7A45"), (1, "#FFD6265E"))),
        *[L(circ(54, 54, r), None, "#26FFFFFF", 0.5) for r in (20.5, 18, 15.5, 13)],
        L(circ(54, 54, 6.2), solid("#FF2A0D07")),
        L(circ(54, 54, 2.2), solid("#FFFFD7A8")),
        L(circ(54, 54, 23), rad(45, 42, 14, (0, "#80FFFFFF"), (1, "#00FFFFFF"))),
    ])

# 2. Gold (Dark Premium)
ICONS["gold"] = dict(
    title="Gold", sub="Dark Premium",
    bg=[L(FULL, rad(54, 50, 76, (0, "#FF1C1A15"), (1, "#FF050505"))),
        L(FULL, lin(0, 0, 108, 108, (0, "#00E2B857"), (0.5, "#10E2B857"), (1, "#00E2B857")))],
    fg=[L(circ(54, 54, 34), rad(54, 54, 34, (0.6, "#40E2B857"), (1, "#00E2B857"))),
        L(circ(54, 54, 24), None, "#FFE2B857", 2.2),
        L(circ(54, 54, 21.2), None, "#66E2B857", 0.6),
        L(circ(54, 54, 20), lin(36, 36, 72, 72, (0, "#FF2A2620"), (1, "#FF0E0D0B"))),
        L(bars([44.4, 50.6, 56.8, 63, 69.2], [4.4, 11.4, 17.4, 9.4, 3.4], 54, 3.4),
          lin(40, 44, 70, 66, (0, "#FFFFF0C2"), (0.5, "#FFE2B857"), (1, "#FFA87A2A"))),
        L(star4(70, 36, 4.2), solid("#FFFFF0C2")),
    ])

# 3. Clean Light
ICONS["light"] = dict(
    title="Clean", sub="Clean Light",
    bg=[L(FULL, lin(0, 0, 0, 108, (0, "#FFFFFFFF"), (1, "#FFEDEEF3")))],
    fg=[L(circ(54, 58, 26), rad(54, 62, 28, (0.5, "#333F6BFF"), (1, "#003F6BFF"))),
        L(circ(54, 54, 23), lin(34, 32, 76, 78, (0, "#FF8FB0FF"), (0.55, "#FF3F6BFF"), (1, "#FF2340C8"))),
        L(circ(54, 54, 23), rad(46, 42, 16, (0, "#66FFFFFF"), (1, "#00FFFFFF"))),
        L(play(56, 54, 11), solid("#FFFFFFFF")),
        L(wave(28, 80, 82, 2.6, 3), None, "#663F6BFF", 1.6),
    ])

# 4. Swiss
ICONS["swiss"] = dict(
    title="Swiss", sub="Типографика",
    bg=[L(FULL, solid("#FF0E0E0E")),
        L("M18,32h72v0.8h-72zM18,54h72v0.8h-72zM18,76h72v0.8h-72zM32,18v72h0.8v-72zM54,18v72h0.8v-72zM76,18v72h0.8v-72z", solid("#1FF2F0EB"))],
    fg=[L("M32,32h44v44h-44z", solid("#FFF2F0EB")),
        L("M54,54h22v22h-22z", solid("#FFFF4A1C")),
        L("M54,54m-22,0a22,22 0 0,1 22,-22v22z", solid("#FF0E0E0E")),
        L(bars([38, 42.5, 47], [10, 16, 7], 64, 2.6), solid("#FF0E0E0E")),
    ])

# 5. Frost (Glass)
ICONS["frost"] = dict(
    title="Frost", sub="Glass",
    bg=[L(FULL, solid("#FF07070B")),
        L(FULL, rad(22, 24, 60, (0, "#FF5B7CFF"), (1, "#005B7CFF"))),
        L(FULL, rad(92, 66, 56, (0, "#E6FF5B7C"), (1, "#00FF5B7C"))),
        L(FULL, rad(40, 104, 50, (0, "#995BFFD6"), (1, "#005BFFD6")))],
    fg=[L(circ(54, 54, 25), solid("#2EFFFFFF")),
        L(circ(54, 54, 25), lin(30, 30, 78, 78, (0, "#40FFFFFF"), (0.5, "#08FFFFFF"), (1, "#1FFFFFFF"))),
        L(circ(54, 54, 24.6), None, "#80FFFFFF", 0.9),
        L("M36,44c4,-8 12,-13 21,-13", None, "#B3FFFFFF", 1.6),
        L(note(55, 53, 11), solid("#FFFFFFFF")),
    ])

# 6. Prism (Holographic)
holo = ["#FFFF9AD5", "#FFA8C0FF", "#FF8FFFF0", "#FFFFF6A8"]
ICONS["prism"] = dict(
    title="Prism", sub="Holographic",
    bg=[L(FULL, rad(54, 48, 76, (0, "#FF1A1636"), (1, "#FF08070F"))),
        L(FULL, rad(54, 54, 40, (0, "#40A8C0FF"), (1, "#00A8C0FF")))],
    fg=[*hue_ring(54, 54, 20, 26, holo),
        L(circ(54, 54, 20.2), lin(36, 36, 72, 72, (0, "#FF221E44"), (1, "#FF110F22"))),
        L(bars([45.4, 51.2, 57, 62.8], [8, 15, 11, 5], 54, 3.2), lin(42, 46, 66, 62, (0, "#FFFF9AD5"), (0.5, "#FFA8C0FF"), (1, "#FF8FFFF0"))),
        L(star4(71, 35, 3.8), solid("#FFFFFFFF")),
        L(star4(36, 72, 2.4), solid("#CCFFFFFF")),
    ])

# 7. Moss (Organic)
ICONS["moss"] = dict(
    title="Moss", sub="Organic",
    bg=[L(FULL, rad(40, 34, 80, (0, "#FF2B3122"), (1, "#FF0F120B"))),
        L(FULL, rad(86, 84, 46, (0, "#66C98B6B"), (1, "#00C98B6B")))],
    fg=[L(blob(54, 54, 30, 0.05, 0.03, 0.4), rad(54, 54, 32, (0.5, "#407F9A6A"), (1, "#007F9A6A"))),
        L(blob(54, 54, 23, 0.08, 0.05, 1.0), lin(34, 32, 76, 78, (0, "#FFD9E4C4"), (0.5, "#FF8FAA78"), (1, "#FF3E5233"))),
        L("M44,64C48,52 58,44 68,42C66,54 56,62 44,64z", solid("#E6EFE7D6")),
        L("M46,62C52,56 58,51 64,46", None, "#993E5233", 1.1),
        L(blob(54, 54, 23, 0.08, 0.05, 1.0), rad(46, 42, 14, (0, "#4DFFFFFF"), (1, "#00FFFFFF"))),
    ])

# 8. Pulse (Immersive)
ICONS["pulse"] = dict(
    title="Pulse", sub="Immersive",
    bg=[L(FULL, lin(54, 0, 54, 108, (0, "#FFF0A070"), (0.45, "#FFE0703A"), (0.8, "#FF2A120A"), (1, "#FF120806")))],
    fg=[L(wave(20, 88, 58, 14, 2.5), None, "#33FFFFFF", 7),
        L(wave(20, 88, 58, 14, 2.5), None, "#FFFFFFFF", 2.4),
        L(wave(24, 84, 58, 8, 4, 1.2), None, "#99FFE2CC", 1.2),
        L(circ(54, 58, 3.2), solid("#FFFFFFFF")),
    ])

# 9. Capsule (Material Glass)
ICONS["capsule"] = dict(
    title="Capsule", sub="Material Glass",
    bg=[L(FULL, rad(54, 40, 80, (0, "#FF2A2140"), (1, "#FF111015"))),
        L(FULL, rad(54, 40, 44, (0, "#669A6BFF"), (1, "#009A6BFF")))],
    fg=[L(rrect(28, 38, 52, 32, 16), lin(28, 38, 80, 70, (0, "#809A6BFF"), (1, "#33C9A8FF"))),
        L(rrect(28, 38, 52, 32, 16), lin(28, 38, 28, 60, (0, "#40FFFFFF"), (1, "#00FFFFFF"))),
        L(rrect(28.4, 38.4, 51.2, 31.2, 15.6), None, "#8CFFFFFF", 0.8),
        L(circ(42, 54, 10), rad(39, 50, 12, (0, "#FFF2ECFF"), (0.6, "#FFB79BFF"), (1, "#FF7A55E0"))),
        L(play(43, 54, 5.2), solid("#FF2A2140")),
        L(rrect(57, 50, 16, 3, 1.5), solid("#E6FFFFFF")),
        L(rrect(57, 56, 10, 2.4, 1.2), solid("#80FFFFFF")),
    ])

# 10. Neon
ICONS["neon"] = dict(
    title="Neon", sub="Ночной клуб",
    bg=[L(FULL, rad(54, 54, 76, (0, "#FF140A1F"), (1, "#FF050307")))],
    fg=[L(circ(54, 54, 22), None, "#26FF3DCB", 8),
        L(circ(54, 54, 22), None, "#FFFF3DCB", 1.8),
        L(circ(54, 54, 22), None, "#FFFFD0F5", 0.6),
        L(wave(36, 72, 54, 9, 2), None, "#2E3DF5FF", 6),
        L(wave(36, 72, 54, 9, 2), None, "#FF3DF5FF", 1.8),
        L(wave(36, 72, 54, 9, 2), None, "#FFE0FDFF", 0.6),
    ])

# 11. Vinyl
ICONS["vinyl"] = dict(
    title="Vinyl", sub="Классика",
    bg=[L(FULL, rad(54, 50, 76, (0, "#FF3A2A55"), (1, "#FF0D0A14")))],
    fg=[L(circ(54, 54, 33), rad(54, 54, 33, (0.6, "#66000000"), (1, "#00000000"))),
        L(circ(54, 54, 27), solid("#FF0C0C0E")),
        *[L(circ(54, 54, r), None, "#14FFFFFF", 0.45) for r in [25.5 - i * 1.6 for i in range(8)]],
        L("M54,54L33,40A26,26 0 0,1 46,29.3z", lin(33, 30, 54, 54, (0, "#33FFFFFF"), (1, "#00FFFFFF"))),
        L("M54,54L75,68A26,26 0 0,1 62,78.7z", lin(75, 78, 54, 54, (0, "#26FFFFFF"), (1, "#00FFFFFF"))),
        L(circ(54, 54, 9), lin(46, 46, 62, 62, (0, "#FFFFB86B"), (1, "#FFFF4FA3"))),
        L(circ(54, 54, 1.6), solid("#FF0C0C0E")),
    ])

# ---------- вывод ----------
def argb_to_svg(c):
    v = hx(c)
    a = ((v >> 24) & 255) / 255
    return f"#{v & 0xFFFFFF:06X}", a

def svg_layers(layers, uid):
    defs, body = [], []
    for i, l in enumerate(layers):
        attrs = []
        f = l["fill"]
        if f is None:
            attrs.append('fill="none"')
        elif f[0] == "solid":
            col, a = argb_to_svg(f[1])
            attrs.append(f'fill="{col}" fill-opacity="{a:.3f}"')
        else:
            gid = f"g{uid}_{i}"
            stops = "".join(f'<stop offset="{o}" stop-color="{argb_to_svg(c)[0]}" stop-opacity="{argb_to_svg(c)[1]:.3f}"/>' for o, c in f[2])
            if f[0] == "linear":
                x1, y1, x2, y2 = f[1]
                defs.append(f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}">{stops}</linearGradient>')
            else:
                cx, cy, r = f[1]
                defs.append(f'<radialGradient id="{gid}" gradientUnits="userSpaceOnUse" cx="{cx}" cy="{cy}" r="{r}">{stops}</radialGradient>')
            attrs.append(f'fill="url(#{gid})"')
        if l["stroke"]:
            col, a = argb_to_svg(l["stroke"])
            attrs.append(f'stroke="{col}" stroke-opacity="{a:.3f}" stroke-width="{l["sw"]}" stroke-linecap="{l["cap"]}" stroke-linejoin="round"')
        body.append(f'<path d="{l["d"]}" {" ".join(attrs)}/>')
    return "".join(defs), "".join(body)

def vd(layers):
    out = ['<?xml version="1.0" encoding="utf-8"?>',
           '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
           '    xmlns:aapt="http://schemas.android.com/aapt"',
           '    android:width="108dp"', '    android:height="108dp"',
           '    android:viewportWidth="108"', '    android:viewportHeight="108">']
    for l in layers:
        f = l["fill"]
        a = [f'android:pathData="{l["d"]}"']
        if f is not None and f[0] == "solid":
            a.append(f'android:fillColor="{f[1]}"')
        if l["stroke"]:
            a.append(f'android:strokeColor="{l["stroke"]}" android:strokeWidth="{l["sw"]}" android:strokeLineCap="{l["cap"]}" android:strokeLineJoin="round"')
        if f is not None and f[0] != "solid":
            out.append(f'    <path {" ".join(a)}>')
            out.append('        <aapt:attr name="android:fillColor">')
            if f[0] == "linear":
                x1, y1, x2, y2 = f[1]
                g = f'android:type="linear" android:startX="{x1}" android:startY="{y1}" android:endX="{x2}" android:endY="{y2}"'
            else:
                cx, cy, r = f[1]
                g = f'android:type="radial" android:centerX="{cx}" android:centerY="{cy}" android:gradientRadius="{r}"'
            out.append(f'            <gradient {g}>')
            for o, c in f[2]:
                out.append(f'                <item android:offset="{o}" android:color="{c}" />')
            out.append('            </gradient>')
            out.append('        </aapt:attr>')
            out.append('    </path>')
        else:
            out.append(f'    <path {" ".join(a)} />')
    out.append('</vector>')
    return "\n".join(out) + "\n"

res = sys.argv[1]
for key, ic in ICONS.items():
    open(f"{res}/drawable/ic_launcher_{key}_background.xml", "w").write(vd(ic["bg"]))
    open(f"{res}/drawable/ic_launcher_{key}_foreground.xml", "w").write(vd(ic["fg"]))
    for name in ("ic_launcher", "ic_launcher_round"):
        pass
    open(f"{res}/mipmap-anydpi-v26/ic_launcher_{key}.xml", "w").write(f'''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_{key}_background" />
    <foreground android:drawable="@drawable/ic_launcher_{key}_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
''')

# Лист-превью: исходная Aura + новые, в маске «скруглённый квадрат», 4 в ряд.
ORDER = ["aura"] + list(ICONS.keys())
ICONS_ALL = dict(ICONS)
ICONS_ALL["aura"] = None
cell, pad, cols = 220, 36, 4
rows = math.ceil(len(ORDER) / cols)
W = cols * cell + pad * 2
H = rows * (cell + 46) + pad * 2 + 40
parts = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">',
         f'<rect width="{W}" height="{H}" fill="#121216"/>',
         f'<text x="{pad}" y="{pad+10}" fill="#F4F4F6" font-family="sans-serif" font-size="24" font-weight="700">Иконки Glow</text>']
aura_bg = open(f"{res}/drawable/ic_launcher_background.xml").read()
for idx, key in enumerate(ORDER):
    r, c = divmod(idx, cols)
    x = pad + c * cell + 10
    y = pad + 40 + r * (cell + 46)
    size = cell - 20
    k = size / 72
    clip = f"clip{idx}"
    parts.append(f'<clipPath id="{clip}"><rect x="{x}" y="{y}" width="{size}" height="{size}" rx="{size*0.3}"/></clipPath>')
    parts.append(f'<g clip-path="url(#{clip})"><g transform="translate({x - 18*k},{y - 18*k}) scale({k})">')
    if key == "aura":
        layers_bg = [L(FULL, rad(54, 44, 78, (0, "#FF2B1166"), (0.55, "#FF140A2E"), (1, "#FF07070C"))),
                     L(FULL, rad(80, 86, 46, (0, "#59FF4FA3"), (1, "#00FF4FA3")))]
        layers_fg = [L(circ(54, 54, 36), rad(54, 54, 36, (0.45, "#BFA879FF"), (1, "#00A879FF"))),
                     L(circ(54, 54, 23), lin(34, 32, 76, 78, (0, "#FFD9C2FF"), (0.45, "#FF8E5CFF"), (1, "#FFFF4FA3"))),
                     L(circ(54, 54, 23), rad(45, 42, 14, (0, "#8CFFFFFF"), (1, "#00FFFFFF"))),
                     L(bars([44.4, 50.6, 56.8, 63, 69.2], [4.4, 11.4, 17.4, 9.4, 3.4], 54, 3.6), solid("#FFFFFFFF"))]
        title, sub = "Aura", "Сейчас"
    else:
        layers_bg, layers_fg = ICONS[key]["bg"], ICONS[key]["fg"]
        title, sub = ICONS[key]["title"], ICONS[key]["sub"]
    d1, b1 = svg_layers(layers_bg, f"{idx}b")
    d2, b2 = svg_layers(layers_fg, f"{idx}f")
    parts.append(f"<defs>{d1}{d2}</defs>{b1}{b2}</g></g>")
    parts.append(f'<text x="{x + size/2}" y="{y + size + 24}" fill="#F4F4F6" text-anchor="middle" font-family="sans-serif" font-size="17" font-weight="700">{title}</text>')
    parts.append(f'<text x="{x + size/2}" y="{y + size + 42}" fill="#8A8A96" text-anchor="middle" font-family="sans-serif" font-size="13">{sub}</text>')
parts.append("</svg>")
open("/home/claude/icongen/preview.svg", "w").write("".join(parts))
print("ok", len(ICONS))
