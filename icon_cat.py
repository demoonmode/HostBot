"""
Vector icon for HostBot by FunDown: a sharp black cat face with angry red eyes on a red background.
One set of coordinates -> SVG (preview, sticker) and Android vectors (launcher icon, notifications).

Requires: pip install cairosvg pillow
"""
import os
import tempfile

ROOT = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(ROOT, "app", "src", "main", "res")
OUT = os.path.join(ROOT, "build", "icon")
TMP = tempfile.gettempdir()

RED = "#D6241C"
BG_TOP = BG_BOTTOM = RED
HEAD = "#0E0C0D"
EAR_IN = "#4A1012"
EYE = RED
EYE_HI = "#FF8A5B"
PUPIL = "#120708"
NOSE = "#5A1A1C"

# Face coordinates: center (0,0), roughly -50..50
HEAD_PATH = [
    # top of the head with a slight bump between the ears
    ("M", 0, -27),
    ("Q", 7, -27, 13, -24),
    ("L", 33, -57),                 # right ear tip
    ("L", 37, -8),                  # side of the head: straight, almost vertical
    ("L", 43, 9),                   # small sharp cheekbone
    ("L", 24, 31),                  # wedge down from the cheekbone
    ("L", 0, 45),                   # pointed chin
    ("L", -24, 31),
    ("L", -43, 9),
    ("L", -37, -8),
    ("L", -33, -57),
    ("L", -13, -24),
    ("Q", -7, -27, 0, -27),
    ("Z",),
]
EARS_IN = [
    [("M", 16, -25), ("L", 29, -46), ("L", 31, -21), ("Z",)],
    [("M", -16, -25), ("L", -29, -46), ("L", -31, -21), ("Z",)],
]


def eye(side):
    """Angry eye: straight top slanted toward the nose, curved bottom. side=+1 right, -1 left."""
    s = side
    return [
        ("M", 6 * s, -3),                         # inner corner, lower
        ("L", 27 * s, -13),                       # outer corner, higher (straight top)
        ("Q", 24 * s, 1, 14 * s, 3),              # bottom
        ("Q", 8 * s, 3, 6 * s, -3),
        ("Z",),
    ]


def pupil(side):
    s = side
    cx, cy = 17.5 * s, -3.6
    return [("M", cx, cy - 6.5), ("Q", cx + 2.1, cy, cx, cy + 6.5), ("Q", cx - 2.1, cy, cx, cy - 6.5), ("Z",)]


def eye_highlight(side):
    s = side
    cx, cy = 21.5 * s, -8.2
    return [("M", cx - 1.6, cy), ("Q", cx, cy - 1.6, cx + 1.6, cy), ("Q", cx, cy + 1.6, cx - 1.6, cy), ("Z",)]


TEETH = RED
TEETH_LINE = HEAD


W = 31


def _top(x):
    return 9.5 + 1.0 * (1 - (x / W) ** 2) - 2.0 * (x / W) ** 2


def _bottom(x):
    return 9.5 - 2.0 * (x / W) ** 2 + 18.0 * max(0.0, 1 - (x / W) ** 2) ** 0.6


def grin():
    """Crescent grin: almost straight top, deep curved bottom."""
    xs = [-W + 2 * W * i / 40 for i in range(41)]
    cmds = [("M", xs[0], _top(xs[0]))]
    for x in xs[1:]:
        cmds.append(("L", x, _top(x)))
    for x in reversed(xs[:-1]):
        cmds.append(("L", x, _bottom(x)))
    cmds.append(("Z",))
    return cmds


def teeth():
    """Zigzag teeth: points alternate between the top and bottom edges of the grin."""
    n = 13
    cmds = []
    for i in range(n + 1):
        x = -(W - 2.5) + 2 * (W - 2.5) * i / n
        y = _top(x) if i % 2 == 0 else _bottom(x)
        cmds.append(("M" if i == 0 else "L", x, y))
    return cmds


NOSE_PATH = [("M", -4.2, 17), ("L", 4.2, 17), ("Q", 1.4, 21.5, 0, 22), ("Q", -1.4, 21.5, -4.2, 17), ("Z",)]


def fmt(cmds, k, ox, oy):
    out = []
    for c in cmds:
        op, *nums = c
        pairs = []
        for i in range(0, len(nums), 2):
            pairs.append("%.2f,%.2f" % (ox + nums[i] * k, oy + nums[i + 1] * k))
        out.append(op + " ".join(pairs))
    return " ".join(out)


def layers(k, ox, oy):
    """List of (path, color), bottom layer first."""
    L = [(fmt(HEAD_PATH, k, ox, oy), HEAD)]
    for s in (-1, 1):
        L.append((fmt(eye(s), k, ox, oy), EYE))
    L.append((fmt(grin(), k, ox, oy), TEETH))
    return L


def teeth_stroke(k, ox, oy):
    return fmt(teeth(), k, ox, oy), 1.0 * k


def svg(size_vb, k, ox, oy, bg=True, mask=None):
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" width="1024" height="1024" viewBox="0 0 {size_vb} {size_vb}">',
             f'<defs><linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="{BG_TOP}"/>'
             f'<stop offset="1" stop-color="{BG_BOTTOM}"/></linearGradient></defs>']
    if bg:
        parts.append(f'<rect width="{size_vb}" height="{size_vb}" fill="url(#g)"/>')
    for d, col in layers(k, ox, oy):
        parts.append(f'<path d="{d}" fill="{col}"/>')
    td, tw = teeth_stroke(k, ox, oy)
    parts.append(f'<path d="{td}" fill="none" stroke="{TEETH_LINE}" stroke-width="{tw:.2f}" stroke-linejoin="miter"/>')
    parts.append("</svg>")
    return "\n".join(parts)


def android_fg(k, ox, oy):
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             '<!-- HostBot by FunDown icon: cat face -->',
             '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" '
             'android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">']
    for d, col in layers(k, ox, oy):
        lines.append(f'    <path android:fillColor="{col}" android:pathData="{d}" />')
    td, tw = teeth_stroke(k, ox, oy)
    lines.append(f'    <path android:strokeColor="{TEETH_LINE}" android:strokeWidth="{tw:.2f}" android:strokeLineJoin="miter" android:pathData="{td}" />')
    lines.append("</vector>")
    return "\n".join(lines) + "\n"


ANDROID_BG = f'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="54" android:startY="0" android:endX="54" android:endY="108"
                android:startColor="{BG_TOP}" android:endColor="{BG_BOTTOM}" />
        </aapt:attr>
    </path>
</vector>
'''


def silhouette(k, ox, oy, size):
    """White silhouette with cut-out eyes (for notifications)."""
    d = (fmt(HEAD_PATH, k, ox, oy) + " " + fmt(eye(-1), k, ox, oy) + " " + fmt(eye(1), k, ox, oy)
         + " " + fmt(grin(), k, ox, oy))
    return (f'<?xml version="1.0" encoding="utf-8"?>\n'
            f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" '
            f'android:viewportWidth="{size}" android:viewportHeight="{size}">\n'
            f'    <path android:fillColor="#FFFFFFFF" android:fillType="evenOdd" android:pathData="{d}" />\n</vector>\n'), d


if __name__ == "__main__":
    import cairosvg
    from PIL import Image, ImageDraw

    os.makedirs(OUT, exist_ok=True)

    # preview / sticker: large face on 100x100
    open(os.path.join(TMP, "vcat_full.svg"), "w").write(svg(100, 0.86, 50, 54.5))
    cairosvg.svg2png(url=os.path.join(TMP, "vcat_full.svg"), write_to=os.path.join(TMP, "vcat_full.png"))
    st = Image.open(os.path.join(TMP, "vcat_full.png")).convert("RGB").resize((512, 512), Image.LANCZOS)
    st.save(f"{OUT}/HostBot-plugin-icon.png", optimize=True)

    # 108dp adaptive icon: face inside the safe zone (~62dp)
    K, OX, OY = 0.56, 54, 57
    os.makedirs(f"{RES}/drawable", exist_ok=True)
    open(f"{RES}/drawable/ic_fg.xml", "w").write(android_fg(K, OX, OY))
    open(f"{RES}/drawable/ic_bg.xml", "w").write(ANDROID_BG)
    open(os.path.join(TMP, "vcat_icon.svg"), "w").write(svg(108, K, OX, OY))
    cairosvg.svg2png(url=os.path.join(TMP, "vcat_icon.svg"), write_to=os.path.join(TMP, "vcat_icon.png"))

    # mask preview
    full = Image.open(os.path.join(TMP, "vcat_icon.png")).convert("RGBA")
    crop = full.crop((171, 171, 853, 853)).resize((512, 512), Image.LANCZOS)  # the visible 72dp

    def masked(im, kind):
        m = Image.new("L", im.size, 0); dr = ImageDraw.Draw(m)
        if kind == "circle":
            dr.ellipse((0, 0, im.size[0] - 1, im.size[1] - 1), fill=255)
        else:
            dr.rounded_rectangle((0, 0, im.size[0] - 1, im.size[1] - 1), radius=120, fill=255)
        o = Image.new("RGBA", im.size, (0, 0, 0, 0)); o.paste(im, (0, 0), m); return o

    sheet = Image.new("RGBA", (1104 + 300, 560), (24, 26, 30, 255))
    sheet.alpha_composite(masked(crop, "circle"), (24, 24))
    sheet.alpha_composite(masked(crop, "rr"), (568, 24))

    # notification silhouette: viewport 100, centered face
    xml, d = silhouette(0.92, 50, 51, 100)
    open(f"{RES}/drawable/ic_stat.xml", "w").write(xml)
    open(f"{RES}/drawable/ic_cat.xml", "w").write(xml)
    open(os.path.join(TMP, "vstat.svg"), "w").write(f'<svg xmlns="http://www.w3.org/2000/svg" width="240" height="240" viewBox="0 0 100 100">'
                                      f'<rect width="100" height="100" fill="#333"/><path fill="#fff" fill-rule="evenodd" d="{d}"/></svg>')
    cairosvg.svg2png(url=os.path.join(TMP, "vstat.svg"), write_to=os.path.join(TMP, "vstat.png"))
    sheet.alpha_composite(Image.open(os.path.join(TMP, "vstat.png")).convert("RGBA"), (1140, 160))
    sheet.convert("RGB").save(f"{OUT}/HostBot-icon-preview.png")

    # in-app logo: cat in a red circle
    logo = ['<?xml version="1.0" encoding="utf-8"?>',
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="32dp" android:height="32dp" '
            'android:viewportWidth="100" android:viewportHeight="100">',
            f'    <path android:fillColor="{BG_BOTTOM}" android:pathData="M50,0a50,50 0,1 1,0 100a50,50 0,1 1,0 -100z" />']
    for d, col in layers(0.78, 50, 54):
        logo.append(f'    <path android:fillColor="{col}" android:pathData="{d}" />')
    td, tw = teeth_stroke(0.78, 50, 54)
    logo.append(f'    <path android:strokeColor="{TEETH_LINE}" android:strokeWidth="{tw:.2f}" android:pathData="{td}" />')
    logo.append("</vector>")
    open(f"{RES}/drawable/ic_logo.xml", "w").write("\n".join(logo) + "\n")
    print("ok")
