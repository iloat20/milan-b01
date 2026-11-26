"""Draw the four quick-action icons as uniform outline glyphs.

The reference is the Xiaomi vehicle-control selector: a compact car side, a
four-blade fan, a horn with sound arcs and a padlock, all in the same rounded
line weight.  Draw at 2048 and downsample to 512 so the 46/58 dp renders stay
crisp.
"""
from pathlib import Path

from PIL import Image, ImageDraw

S = 2048
OUT = Path("docs/shots/icons/3d-crops")
OUT.mkdir(parents=True, exist_ok=True)
COLOR = (208, 208, 213, 255)
W = 120


def canvas():
    return Image.new("RGBA", (S, S), (0, 0, 0, 0))


def p(x, y):
    return (round(x * S), round(y * S))


def line(draw, points, width=W, color=COLOR):
    draw.line([p(x, y) for x, y in points], fill=color, width=width, joint="curve")


def closed(draw, points, width=W, color=COLOR):
    line(draw, list(points) + [points[0]], width, color)


def arc(draw, box, start, end, width=W, color=COLOR):
    draw.arc(tuple(round(v * S) for v in box), start, end, fill=color, width=width)


def save(img, name):
    img.resize((512, 512), Image.LANCZOS).save(OUT / name)


def lock(open_lock=False):
    img = canvas()
    d = ImageDraw.Draw(img)
    # Body
    d.rounded_rectangle(
        (round(.22 * S), round(.44 * S), round(.78 * S), round(.82 * S)),
        radius=round(.10 * S),
        outline=COLOR,
        width=W,
    )
    # Shackle
    arc(d, (.31, .15, .69, .44), 180, 360 if not open_lock else 300)
    line(d, [(.31, .30), (.31, .44)])
    if not open_lock:
        line(d, [(.69, .30), (.69, .44)])
    else:
        line(d, [(.69, .39), (.69, .44)])
    # Keyhole
    d.ellipse(
        (round(.475 * S), round(.555 * S), round(.525 * S), round(.605 * S)),
        outline=COLOR,
        width=W,
    )
    line(d, [(.50, .60), (.50, .70)])
    return img


def fan():
    img = canvas()
    # Four hollow, rounded blades around a small hub, closer to the Xiaomi
    # selector's fan than a four-point star.
    blade = [
        (.50, .44), (.43, .34), (.41, .20), (.50, .15), (.59, .20),
        (.57, .34), (.50, .44),
    ]
    for angle in (0, 120, 240):
        layer = canvas()
        ld = ImageDraw.Draw(layer)
        line(ld, blade)
        layer = layer.rotate(angle, resample=Image.BICUBIC, center=(S / 2, S / 2))
        img.alpha_composite(layer)
    d = ImageDraw.Draw(img)
    d.ellipse(
        (round(.445 * S), round(.445 * S), round(.555 * S), round(.555 * S)),
        outline=COLOR,
        width=W,
    )
    return img


def horn():
    img = canvas()
    d = ImageDraw.Draw(img)
    closed(d, [(.13, .42), (.52, .27), (.52, .73), (.13, .58)])
    line(d, [(.13, .42), (.13, .58)])
    arc(d, (.55, .32, .70, .68), -55, 55)
    arc(d, (.63, .23, .86, .77), -55, 55)
    return img


def car(open_trunk=False):
    img = canvas()
    d = ImageDraw.Draw(img)
    closed(d, [
        (.08, .70), (.09, .61), (.18, .58), (.30, .56), (.38, .40),
        (.48, .37), (.68, .37), (.76, .48), (.84, .52), (.86, .62),
        (.86, .70),
    ])
    # Rear spoiler / hatch lip
    line(d, [(.70, .44), (.89, .42), (.91, .49)])
    # Wheels
    for cx in (.28, .70):
        d.ellipse(
            (round((cx - .060) * S), round(.640 * S), round((cx + .060) * S), round(.760 * S)),
            outline=COLOR,
            width=W,
        )
        d.ellipse(
            (round((cx - .018) * S), round(.682 * S), round((cx + .018) * S), round(.718 * S)),
            outline=COLOR,
            width=W,
        )
    if open_trunk:
        # Hinge at the rear roof, lid raised to the upper-right.  The triangle
        # between hinge, lid tip and rear bumper is the open luggage cavity;
        # the lid is a separate thin panel above it.
        cavity = [(.70, .40), (.84, .31), (.84, .70)]
        d.polygon([p(x, y) for x, y in cavity], fill=(208, 208, 213, 16))
        closed(d, cavity)
        closed(d, [(.66, .40), (.82, .30), (.86, .35), (.72, .45)])
        line(d, [(.69, .41), (.83, .33)])
        line(d, [(.66, .40), (.70, .40)])
        line(d, [(.84, .70), (.88, .70)])
    else:
        # Closed state stays a clean car silhouette, like the Xiaomi
        # selector's tailgate glyph; only the open state adds a hatch.
        pass
    return img


for name, img in (
    ("ic_line_lock.png", lock(False)),
    ("ic_line_unlock.png", lock(True)),
    ("ic_line_climate.png", fan()),
    ("ic_line_horn.png", horn()),
    ("ic_line_trunk_open.png", car(True)),
    ("ic_line_trunk_closed.png", car(False)),
):
    save(img, name)
    print(name)
