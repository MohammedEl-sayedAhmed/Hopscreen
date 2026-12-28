"""The site's pictures that are not markup, drawn in code from Hopscreen's mark: the favicons, the app icons and the
two share pictures. Standard library only: a small anti-aliased rasteriser (signed distances, one pixel at a time)
and a PNG writer (zlib). The colours are the tokens of site/DESIGN.md, and the mark is the geometry of
docs/logo.svg, which tests/test_site.py compares.

The share pictures show the site's hero without words (a drawing cannot set type from a font file without more than
the standard library): the phone, the links and the car screen with the clock and the line of "Starting Android
Auto…". Each page's title and description say the words.
"""
import math
import struct
import zlib

# Tokens (site/DESIGN.md): the dark set, which the car screen always uses
INK = "#111214"        # bg, dark
TILE = "#18191c"       # tile, dark
LINE = "#2a2b30"       # line, dark
TRACK = "#26272b"      # track, dark
TEXT = "#f4f4f5"       # text, dark
MUTED = "#86878d"      # muted, dark

# The mark, in the 96 x 96 box of docs/logo.svg: the needle (north half solid, south half at 45%) over the dash
NEEDLE_NORTH = ((48, 12), (58, 50), (48, 44), (38, 50))
NEEDLE_SOUTH = ((48, 44), (58, 50), (48, 74), (38, 50))
DASH = ((16, 82), (80, 82))
DASH_WIDTH = 6
MARK_CENTRE = (48, 47)
SOUTH_ALPHA = 0.45


def rgb(colour):
    return tuple(int(colour[i:i + 2], 16) for i in (1, 3, 5))


class Canvas:
    """RGB pixels, painted over with shapes given as signed-distance functions (negative inside)."""

    def __init__(self, width, height, background):
        self.w, self.h = width, height
        self.rows = [bytearray(bytes(rgb(background)) * width) for _ in range(height)]

    def paint(self, box, distance, colour, alpha=1.0):
        x0, y0, x1, y1 = box
        r, g, b = rgb(colour)
        for y in range(max(0, int(y0)), min(self.h, int(y1) + 1)):
            row = self.rows[y]
            for x in range(max(0, int(x0)), min(self.w, int(x1) + 1)):
                cover = 0.5 - distance(x + 0.5, y + 0.5)
                if cover <= 0:
                    continue
                a = min(1.0, cover) * alpha
                i = x * 3
                row[i] = round(row[i] + (r - row[i]) * a)
                row[i + 1] = round(row[i + 1] + (g - row[i + 1]) * a)
                row[i + 2] = round(row[i + 2] + (b - row[i + 2]) * a)

    def png(self):
        raw = b"".join(b"\x00" + bytes(row) for row in self.rows)

        def chunk(kind, data):
            body = kind + data
            return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body))

        return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", self.w, self.h, 8, 2, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def rounded_box(x, y, w, h, radius):
    """A rounded rectangle: (bounding box, distance)."""
    cx, cy, hx, hy = x + w / 2, y + h / 2, w / 2 - radius, h / 2 - radius

    def distance(px, py):
        qx, qy = abs(px - cx) - hx, abs(py - cy) - hy
        return math.hypot(max(qx, 0), max(qy, 0)) + min(max(qx, qy), 0) - radius

    return (x - 1, y - 1, x + w + 1, y + h + 1), distance


def capsule(x0, y0, x1, y1, width):
    """A line with round ends."""
    dx, dy = x1 - x0, y1 - y0
    length2 = dx * dx + dy * dy

    def distance(px, py):
        t = max(0.0, min(1.0, ((px - x0) * dx + (py - y0) * dy) / length2)) if length2 else 0.0
        return math.hypot(px - (x0 + t * dx), py - (y0 + t * dy)) - width / 2

    pad = width / 2 + 1
    return (min(x0, x1) - pad, min(y0, y1) - pad, max(x0, x1) + pad, max(y0, y1) + pad), distance


def polygon(points):
    """A convex polygon, its points clockwise or not."""
    n = len(points)
    area = sum(points[i][0] * points[(i + 1) % n][1] - points[(i + 1) % n][0] * points[i][1] for i in range(n))
    sign = 1 if area > 0 else -1
    edges = []
    for i in range(n):
        (ax, ay), (bx, by) = points[i], points[(i + 1) % n]
        length = math.hypot(bx - ax, by - ay)
        edges.append((ax, ay, (by - ay) / length * sign, -(bx - ax) / length * sign))

    def distance(px, py):
        return max((px - ax) * nx + (py - ay) * ny for ax, ay, nx, ny in edges)

    xs, ys = [p[0] for p in points], [p[1] for p in points]
    return (min(xs) - 1, min(ys) - 1, max(xs) + 1, max(ys) + 1), distance


def ring(cx, cy, radius, width):
    def distance(px, py):
        return abs(math.hypot(px - cx, py - cy) - radius) - width / 2

    pad = radius + width / 2 + 1
    return (cx - pad, cy - pad, cx + pad, cy + pad), distance


def draw_mark(canvas, cx, cy, scale, colour=TEXT):
    """The mark centred on (cx, cy); scale is pixels per unit of the 96 box."""
    def at(point):
        return (cx + (point[0] - MARK_CENTRE[0]) * scale, cy + (point[1] - MARK_CENTRE[1]) * scale)

    canvas.paint(*polygon([at(p) for p in NEEDLE_NORTH]), colour)
    canvas.paint(*polygon([at(p) for p in NEEDLE_SOUTH]), colour, SOUTH_ALPHA)
    (x0, y0), (x1, y1) = at(DASH[0]), at(DASH[1])
    canvas.paint(*capsule(x0, y0, x1, y1, DASH_WIDTH * scale), colour)


def bar(canvas, x, y, length, width, colour):
    """A level line with round ends that starts at x, its middle at height y."""
    canvas.paint(*capsule(x + width / 2, y, x + length - width / 2, y, width), colour)


def draw_time(canvas, x, top, height):
    """The time 10:10 in thin lines, from x on: its two digits need no font."""
    line = height * 0.075
    first, last = top + line / 2, top + height - line / 2
    for ten in (x, x + height * 1.32):
        stem = ten + height * 0.2
        canvas.paint(*capsule(stem, first, stem, last, line), TEXT)
        canvas.paint(*capsule(stem, first, ten + line / 2, top + height * 0.16, line), TEXT)
        zero, width = ten + height * 0.4, height * 0.56
        canvas.paint(*rounded_box(zero, top, width, height, width / 2), TEXT)
        canvas.paint(*rounded_box(zero + line, top + line, width - 2 * line, height - 2 * line, width / 2 - line), INK)
    for dot in (top + height * 0.34, top + height * 0.9):
        canvas.paint(*capsule(x + height * 1.16, dot, x + height * 1.16, dot, line * 1.4), TEXT)


def icon(size):
    """The app icon: the mark on the ink, full-bleed, as a platform rounds the corners itself."""
    canvas = Canvas(size, size, INK)
    draw_mark(canvas, size / 2, size / 2, size / 96 * 0.8)
    return canvas.png()


def ico(size=32):
    """A favicon.ico holding one PNG."""
    png = icon(size)
    return struct.pack("<HHH", 0, 1, 1) + struct.pack("<BBBBHHII", size, size, 0, 0, 1, 32, len(png), 22) + png


def link_picture(width, height):
    """The hero without words: a phone, three links and the car screen with the clock and the moving line."""
    canvas = Canvas(width, height, INK)
    unit = height / 630
    cy = height / 2
    # the phone, on the left
    pw, ph = 190 * unit, 380 * unit
    px = width * 0.17 - pw / 2
    canvas.paint(*rounded_box(px, cy - ph / 2, pw, ph, 34 * unit), LINE)
    canvas.paint(*rounded_box(px + 4 * unit, cy - ph / 2 + 4 * unit, pw - 8 * unit, ph - 8 * unit, 30 * unit), TILE)
    canvas.paint(*ring(px + pw / 2, cy - 8 * unit, 40 * unit, 4 * unit), TRACK)
    draw_mark(canvas, px + pw / 2, cy - 8 * unit, 0.52 * unit)
    # the links: a cable, a dashed Wi-Fi link and the way back
    lx0 = width * 0.17 + pw / 2 + 36 * unit
    cw = width * 0.42
    cx0 = width - 56 * unit - cw
    lx1 = cx0 - 36 * unit
    canvas.paint(*capsule(lx0, cy - 44 * unit, lx1, cy - 44 * unit, 4 * unit), TEXT)
    step = 26 * unit
    x = lx0
    while x + 12 * unit <= lx1:
        canvas.paint(*capsule(x, cy, x + 12 * unit, cy, 4 * unit), MUTED)
        x += step
    canvas.paint(*capsule(lx0, cy + 44 * unit, lx1, cy + 44 * unit, 4 * unit), TRACK)
    # the car screen, on the right: the "Starting Android Auto…" page, its words as bars
    ch = cw * 0.62
    canvas.paint(*rounded_box(cx0, cy - ch / 2, cw, ch, 30 * unit), LINE)
    canvas.paint(*rounded_box(cx0 + 4 * unit, cy - ch / 2 + 4 * unit, cw - 8 * unit, ch - 8 * unit, 26 * unit), INK)
    x, y = cx0 + 40 * unit, cy - 100 * unit
    draw_mark(canvas, x + 15 * unit, y, 0.42 * unit)
    bar(canvas, x + 44 * unit, y, 84 * unit, 8 * unit, MUTED)
    draw_time(canvas, x, cy - 44 * unit, 78 * unit)
    bar(canvas, x, cy + 66 * unit, 124 * unit, 9 * unit, MUTED)
    x = cx0 + cw * 0.56
    bar(canvas, x, cy - 37 * unit, 176 * unit, 14 * unit, TEXT)
    bar(canvas, x, cy - 8 * unit, 136 * unit, 5 * unit, LINE)
    bar(canvas, x + 30 * unit, cy - 8 * unit, 41 * unit, 5 * unit, TEXT)
    return canvas.png()
