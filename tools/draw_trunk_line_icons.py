from PIL import Image, ImageDraw
import math
import os

# Render at 4x then downsample, so the 512 px asset stays crisp at 58/38 dp.
S = 2048
FINAL = 512
STROKE = 50      # -> ~12.5 px at 512, ~1.4 dp at 58 dp
THIN = 30        # -> ~7.5 px at 512
FILL_ALPHA = 70  # light ceramic fill on a transparent background
WHITE = (255, 255, 255, 255)
FILL = (255, 255, 255, FILL_ALPHA)
DARK = (6, 7, 9, 255)
DIM = (255, 255, 255, 176)

def pts(norm):
    return [(x * S, y * S) for x, y in norm]

def poly(draw, norm, fill=None, outline=None, width=0):
    p = pts(norm)
    if fill is not None:
        draw.polygon(p, fill=fill)
    if outline is not None:
        draw.line(p + [p[0]], fill=outline, width=width, joint="curve")

def line(draw, a, b, color=WHITE, width=STROKE):
    draw.line([(a[0] * S, a[1] * S), (b[0] * S, b[1] * S)], fill=color, width=width)

def circle(draw, c, r, fill=None, outline=None, width=STROKE):
    box = [(c[0] - r) * S, (c[1] - r) * S, (c[0] + r) * S, (c[1] + r) * S]
    if fill is not None:
        draw.ellipse(box, fill=fill)
    if outline is not None:
        draw.ellipse(box, outline=outline, width=width)

def car(open_trunk: bool, path: str):
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)

    # Body outline: front-left, rear-right, low fastback sedan. Wheels at .26/.74.
    body = [
        (0.055, 0.745), (0.055, 0.665), (0.105, 0.645), (0.185, 0.615),
        (0.235, 0.555), (0.315, 0.405), (0.365, 0.385), (0.500, 0.378),
        (0.575, 0.405), (0.640, 0.475), (0.675, 0.535), (0.900, 0.555),
        (0.945, 0.595), (0.945, 0.705), (0.945, 0.745),
    ]
    poly(d, body, fill=FILL)

    # Window band, slightly darker than the body fill.
    window = [
        (0.240, 0.548), (0.330, 0.425), (0.492, 0.404), (0.560, 0.423),
        (0.618, 0.485), (0.642, 0.520), (0.258, 0.538),
    ]
    poly(d, window, fill=(255, 255, 255, 24))
    # Window outline: only the top edge, so it reads as glass without a heavy grid.
    for a, b in zip(window[:-1], window[1:]):
        line(d, a, b, color=(255, 255, 255, 110), width=THIN)
    line(d, (0.258, 0.538), (0.642, 0.520), color=(255, 255, 255, 110), width=THIN)

    # Wheels are drawn after the body fill so the body does not wash them out.
    for cx in (0.260, 0.740):
        circle(d, (cx, 0.745), 0.077, fill=DARK, outline=WHITE, width=STROKE)
        circle(d, (cx, 0.745), 0.034, outline=(255, 255, 255, 210), width=THIN)

    # Body outline on top.
    poly(d, body, outline=WHITE, width=STROKE)
    # Ground line under the body, broken at the wheels.
    line(d, (0.055, 0.745), (0.183, 0.745))
    line(d, (0.337, 0.745), (0.663, 0.745))
    line(d, (0.817, 0.745), (0.945, 0.745))

    # Door seam and beltline details: two quiet strokes, enough to read "car".
    line(d, (0.315, 0.405), (0.320, 0.545), color=(255, 255, 255, 118), width=THIN)
    line(d, (0.545, 0.520), (0.660, 0.525), color=(255, 255, 255, 118), width=THIN)

    if open_trunk:
        # Hinge at the rear of the deck; lid rotates up 35 degrees.
        hinge = (0.900, 0.555)
        length = 0.245
        ang = math.radians(40.0)
        tip = (hinge[0] - length * math.cos(ang), hinge[1] - length * math.sin(ang))

        # Open cavity: dark wedge between the raised lid and the rear deck.
        cavity = [
            hinge, tip, (tip[0], 0.545), (0.715, 0.552), (0.775, 0.555),
        ]
        poly(d, cavity, fill=(27, 28, 34, 255), outline=None)

        # Thin ceramic lid slab, with a light inner edge so it reads as a panel.
        lip = 0.075
        n = (-math.sin(ang), math.cos(ang))
        lid = [
            hinge,
            tip,
            (tip[0] + n[0] * lip, tip[1] + n[1] * lip),
            (hinge[0] + n[0] * lip, hinge[1] + n[1] * lip),
        ]
        poly(d, lid, fill=(255, 255, 255, 130), outline=WHITE, width=THIN)
        # A short line on the lid, like the reference icon's panel crease.
        line(d, (0.785, 0.490), (0.865, 0.505), color=(255, 255, 255, 150), width=THIN)
        # Outline the opening after the lid: a white-edged dark wedge reads as an open trunk.
        poly(d, cavity, outline=(255, 255, 255, 225), width=THIN)
    else:
        # Closed hatch: a seam along the rear deck, no opening and no arrow.
        line(d, (0.665, 0.545), (0.900, 0.555), color=(255, 255, 255, 210), width=THIN)
        line(d, (0.900, 0.555), (0.920, 0.585), color=(255, 255, 255, 130), width=THIN)

    im = im.resize((FINAL, FINAL), Image.LANCZOS)
    im.save(path)

if __name__ == "__main__":
    out = os.path.join(os.path.dirname(__file__), "..", "docs", "shots", "icons", "3d-crops")
    os.makedirs(out, exist_ok=True)
    car(False, os.path.join(out, "trunk_line_closed.png"))
    car(True, os.path.join(out, "trunk_line_open.png"))
    print("wrote", out)
