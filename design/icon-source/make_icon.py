"""Renders the Flipworks launcher layers in Display P3: a frosted bottle mid-flip over R10's amber field."""

import math
import sys

from PIL import Image, ImageChops, ImageDraw, ImageFilter

S = 4096
C = S / 2
OUT = sys.argv[1]
# Apple's Display P3 profile ships with macOS and is not ours to redistribute, so it is read from there.
ICC = open("/System/Library/ColorSync/Profiles/Display P3.icc", "rb").read()


def erode(mask, r):
    """Fast approximate erosion: blur, then keep only the fully covered core."""
    return mask.filter(ImageFilter.BoxBlur(r // 2)).point(lambda a: 255 if a >= 250 else 0)


def lerp(a, b, t):
    return tuple(int(round(x + (y - x) * t)) for x, y in zip(a, b))


def circle_mask():
    m = Image.new("L", (S, S), 0)
    ImageDraw.Draw(m).ellipse((0, 0, S - 1, S - 1), fill=255)
    return m


def gradient(size, start, end, theta_deg, stops=None):
    """Linear gradient, theta clockwise from up, dark start toward light end."""
    w, h = size
    th = math.radians(theta_deg)
    dx, dy = math.sin(th), -math.cos(th)
    small = 256
    g = Image.new("RGB", (small, small))
    px = g.load()
    for y in range(small):
        for x in range(small):
            u = (x + 0.5) / small - 0.5
            v = (y + 0.5) / small - 0.5
            t = (u * dx + v * dy) / (abs(dx) * 0.5 + abs(dy) * 0.5) * 0.5 + 0.5
            t = min(1.0, max(0.0, t))
            px[x, y] = lerp(start, end, t)
    return g.resize((w, h), Image.BICUBIC)


def background():
    # R10's sampled P3 field: deeper amber at the upper left, lighter toward the lower right.
    g = gradient((S, S), (255, 203, 0), (255, 216, 30), 155).convert("RGBA")
    g.putalpha(circle_mask())
    return g


def rounded_poly(points, radius, steps=10):
    """Replaces every vertex of a closed polygon with a tangent arc of the given radius."""
    out = []
    n = len(points)
    for i in range(n):
        p0, p1, p2 = points[i - 1], points[i], points[(i + 1) % n]
        a = (p0[0] - p1[0], p0[1] - p1[1])
        b = (p2[0] - p1[0], p2[1] - p1[1])
        la, lb = math.hypot(*a), math.hypot(*b)
        r = min(radius, la / 2.2, lb / 2.2)
        a1 = (p1[0] + a[0] / la * r, p1[1] + a[1] / la * r)
        b1 = (p1[0] + b[0] / lb * r, p1[1] + b[1] / lb * r)
        for k in range(steps + 1):
            t = k / steps
            # quadratic Bezier with the vertex as control point
            x = (1 - t) ** 2 * a1[0] + 2 * (1 - t) * t * p1[0] + t * t * b1[0]
            y = (1 - t) ** 2 * a1[1] + 2 * (1 - t) * t * p1[1] + t * t * b1[1]
            out.append((x, y))
    return out


def bottle_outline(cx, cy):
    """Upright bottle silhouette: body, curved shoulders, neck. y grows downward."""
    body_w, neck_w = 860, 390
    bottom, shoulder, neck_top = cy + 930, cy - 220, cy - 640
    pts = [(cx - body_w / 2, bottom), (cx + body_w / 2, bottom), (cx + body_w / 2, shoulder)]
    for k in range(1, 12):
        t = k / 12
        e = 0.5 - 0.5 * math.cos(math.pi * t)
        pts.append((cx + body_w / 2 + (neck_w / 2 - body_w / 2) * e, shoulder + (neck_top + 120 - shoulder) * t))
    pts += [(cx + neck_w / 2, neck_top), (cx - neck_w / 2, neck_top)]
    for k in range(11, 0, -1):
        t = k / 12
        e = 0.5 - 0.5 * math.cos(math.pi * t)
        pts.append((cx - body_w / 2 - (neck_w / 2 - body_w / 2) * e, shoulder + (neck_top + 120 - shoulder) * t))
    pts.append((cx - body_w / 2, shoulder))
    return pts


def bottle_layer():
    cx, cy = C, C + 40
    layer = Image.new("RGBA", (S, S), (0, 0, 0, 0))

    shape = Image.new("L", (S, S), 0)
    ImageDraw.Draw(shape).polygon(rounded_poly(bottle_outline(cx, cy), 150), fill=255)

    # Frosted acrylic body: warm cream, darker at the top and lighter at the bottom.
    body = gradient((S, S), (255, 226, 150), (255, 250, 232), 180).convert("RGBA")
    body.putalpha(shape.point(lambda a: a * 236 // 255))
    layer.alpha_composite(body)

    # Liquid: a deeper amber of the background hue, lighter toward its surface.
    liquid = Image.new("L", (S, S), 0)
    ImageDraw.Draw(liquid).rectangle((0, cy + 260, S, S), fill=255)
    liquid = ImageChops.multiply(liquid, erode(shape, 91))
    amber = gradient((S, S), (255, 176, 0), (255, 140, 20), 180).convert("RGBA")
    amber.putalpha(liquid.point(lambda a: a * 235 // 255))
    layer.alpha_composite(amber)
    surface = Image.new("L", (S, S), 0)
    ImageDraw.Draw(surface).rounded_rectangle((cx - 380, cy + 236, cx + 380, cy + 290), radius=27, fill=255)
    surface = ImageChops.multiply(surface, erode(shape, 91))
    glow = Image.new("RGBA", (S, S), (255, 238, 170, 0))
    glow.putalpha(surface.point(lambda a: a * 220 // 255))
    layer.alpha_composite(glow)

    # Inset rim: a darker amber band just inside the contour gives the sheet its thickness.
    inner = erode(shape, 61)
    rim = ImageChops.subtract(shape, inner).filter(ImageFilter.GaussianBlur(10))
    rim_col = Image.new("RGBA", (S, S), (226, 132, 0, 0))
    rim_col.putalpha(ImageChops.multiply(rim, shape).point(lambda a: a * 150 // 255))
    layer.alpha_composite(rim_col)

    # Inner light: a tall rounded highlight down the left of the body.
    hi = Image.new("L", (S, S), 0)
    ImageDraw.Draw(hi).rounded_rectangle((cx - 330, cy - 160, cx - 210, cy + 780), radius=60, fill=255)
    hi = hi.filter(ImageFilter.GaussianBlur(12))
    hi_col = Image.new("RGBA", (S, S), (255, 255, 255, 0))
    hi_col.putalpha(ImageChops.multiply(hi, shape).point(lambda a: a * 210 // 255))
    layer.alpha_composite(hi_col)

    # Cap: charcoal like R10's arrow, with a lighter lower lip.
    cap = Image.new("L", (S, S), 0)
    ImageDraw.Draw(cap).rounded_rectangle((cx - 240, cy - 900, cx + 240, cy - 600), radius=70, fill=255)
    cap_col = gradient((S, S), (40, 40, 46), (86, 84, 92), 180).convert("RGBA")
    cap_col.putalpha(cap)
    layer.alpha_composite(cap_col)
    for k in range(4):
        y = cy - 850 + k * 62
        ImageDraw.Draw(layer).rounded_rectangle((cx - 190, y, cx + 190, y + 18), radius=9, fill=(120, 118, 128, 255))

    # Tilt mid-flip.
    return layer.rotate(-32, resample=Image.BICUBIC, center=(C, C + 40))


def trail():
    """A tapering arc around the bottle: the flip's path, thick at its head, rounded throughout."""
    layer = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    r = 1380
    start, end = math.radians(200), math.radians(312)
    n = 260
    for i in range(n + 1):
        t = i / n
        a = start + (end - start) * t
        x = C + r * math.cos(a)
        y = C + 40 + r * math.sin(a) * 0.92
        w = 30 + 95 * t ** 1.4
        # Opaque throughout so the generated SDF keeps the whole arc; the tail fades by color.
        d.ellipse((x - w, y - w, x + w, y + w), fill=lerp((255, 232, 120), (255, 255, 255), t ** 0.7) + (255,))
    # A small landing spark ahead of the arc's head.
    for (dx, dy, w) in [(150, 180, 52), (250, 330, 34)]:
        a = end
        x = C + r * math.cos(a) + dx
        y = C + 40 + r * math.sin(a) * 0.92 + dy
        d.ellipse((x - w, y - w, x + w, y + w), fill=(255, 255, 255, 235))
    return layer


def shrink(img):
    return img.convert("RGBa").resize((1024, 1024), Image.BOX).convert("RGBA")


def clip(img):
    a = ImageChops.multiply(img.getchannel("A"), circle_mask())
    img.putalpha(a)
    return img


bg = shrink(background())
fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
# Soft contact shadow so the frosted bottle separates from the amber field.
shadow_src = bottle_layer()
sh = Image.new("RGBA", (S, S), (200, 110, 0, 0))
sh.putalpha(shadow_src.getchannel("A").filter(ImageFilter.GaussianBlur(40)).point(lambda a: a * 90 // 255))
fg.alpha_composite(sh, (40, 70))
fg.alpha_composite(trail())
fg.alpha_composite(shadow_src)
# Enlarge the group to the references' optical weight and center it in the circle.
k = 1.12
big = fg.resize((int(S * k), int(S * k)), Image.BICUBIC)
off = int((S * k - S) / 2)
fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
fg.alpha_composite(big.crop((off, off - 120, off + S, off - 120 + S)))
fg = shrink(clip(fg))

bg.save(f"{OUT}/icon_bg.png", icc_profile=ICC)
fg.save(f"{OUT}/icon_fg2.png", icc_profile=ICC)
preview = bg.copy()
preview.alpha_composite(fg)
preview.save(f"{OUT}/icon_preview.png", icc_profile=ICC)
print("ok")
