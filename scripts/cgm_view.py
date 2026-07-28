#!/usr/bin/env python3
"""
Minimal binary CGM (ISO/IEC 8632) renderer for the small subset of elements
actually used by NITF-style map-symbology graphic segments: POLYLINE,
DISJOINT POLYLINE, POLYMARKER, TEXT, POLYGON, RECTANGLE, CIRCLE, ELLIPSE,
CIRCULAR ARC CENTRE (+ CLOSE), plus the line/fill/edge/text attributes that
affect their appearance and VDC EXTENT for coordinate scaling.

This is NOT a general-purpose CGM viewer. Segments, patterns, cell arrays,
splines, tiles, and most descriptor/control elements beyond what's needed to
correctly parse the element stream are skipped (with a warning) rather than
rendered. Element class/ID numbering verified against the ISO/IEC 8632-3
binary encoding reference implementation in github.com/BhaaLseN/CgmInfo.

Usage:
    python cgm_view.py file.cgm [output.png]
"""
import argparse
import math
import sys

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import Wedge, Polygon as MplPolygon, Ellipse as MplEllipse

LINE_TYPES = {1: "-", 2: "--", 3: ":", 4: "-.", 5: (0, (3, 1, 1, 1))}


class CgmReader:
    def __init__(self, data: bytes):
        self.data = data
        self.pos = 0
        # ISO 8632 default precisions/modes, overridden by descriptor elements
        self.vdc_type = "integer"
        self.vdc_integer_precision = 16
        self.index_precision = 16
        self.colour_precision = 8
        self.colour_index_precision = 8
        self.colour_selection_mode = "indexed"
        self.colour_table = {}

    def eof(self) -> bool:
        return self.pos >= len(self.data)

    def read_command_header(self):
        word = (self.data[self.pos] << 8) | self.data[self.pos + 1]
        self.pos += 2
        elem_class = (word >> 12) & 0xF
        elem_id = (word >> 5) & 0x7F
        param_len = word & 0x1F
        if param_len == 31:
            lw = (self.data[self.pos] << 8) | self.data[self.pos + 1]
            self.pos += 2
            param_len = lw & 0x7FFF
            if lw & 0x8000:
                raise NotImplementedError("partitioned (multi-chunk) long-form parameters not supported")
        end = self.pos + param_len
        params = self.data[self.pos:end]
        self.pos = end
        if param_len % 2 == 1:
            self.pos += 1  # word-align padding
        return elem_class, elem_id, params


class ParamReader:
    """Reads CGM parameter fields out of one element's already-sliced params buffer."""

    def __init__(self, params: bytes, cgm: CgmReader):
        self.data = params
        self.pos = 0
        self.cgm = cgm

    def remaining(self) -> int:
        return len(self.data) - self.pos

    def _read_int(self, nbits: int, signed: bool) -> int:
        n = nbits // 8
        raw = self.data[self.pos:self.pos + n]
        self.pos += n
        return int.from_bytes(raw, "big", signed=signed)

    def sint16(self) -> int:
        return self._read_int(16, True)

    def uint16(self) -> int:
        return self._read_int(16, False)

    def enum(self) -> int:
        return self._read_int(16, True)

    def index(self) -> int:
        return self._read_int(self.cgm.index_precision, True)

    def vdc(self) -> float:
        if self.cgm.vdc_type == "integer":
            return float(self._read_int(self.cgm.vdc_integer_precision, True))
        raise NotImplementedError("real-valued VDC type not supported")

    def point(self):
        return self.vdc(), self.vdc()

    def points(self):
        pts = []
        while self.remaining() >= 2 * (self.cgm.vdc_integer_precision // 8):
            pts.append(self.point())
        return pts

    def colour(self):
        if self.cgm.colour_selection_mode == "direct":
            comp_bits = self.cgm.colour_precision
            r = self._read_int(comp_bits, False)
            g = self._read_int(comp_bits, False)
            b = self._read_int(comp_bits, False)
            maxv = (1 << comp_bits) - 1
            return (r / maxv, g / maxv, b / maxv)
        idx = self._read_int(self.cgm.colour_index_precision, False)
        return self.cgm.colour_table.get(idx, (0.0, 0.0, 0.0))

    def string(self) -> str:
        n = self.data[self.pos]
        self.pos += 1
        if n == 255:
            # partitioned string: continuation bytes, high bit = more chunks follow
            chunks = []
            while True:
                count = self.data[self.pos]
                self.pos += 1
                more = bool(count & 0x80)
                count &= 0x7F
                chunks.append(self.data[self.pos:self.pos + count])
                self.pos += count
                if not more:
                    break
            return b"".join(chunks).decode("latin-1")
        s = self.data[self.pos:self.pos + n]
        self.pos += n
        return s.decode("latin-1")


class Attributes:
    def __init__(self):
        self.line_colour = (0.0, 0.0, 0.0)
        self.line_width = 1.0
        self.line_type = 1
        self.fill_colour = (0.5, 0.5, 0.5)
        self.interior_style = 1  # 0=hollow 1=solid ...
        self.edge_colour = (0.0, 0.0, 0.0)
        self.edge_width = 1.0
        self.edge_visibility = 0
        self.text_colour = (0.0, 0.0, 0.0)
        self.char_height = 12.0
        self.char_orientation = (0.0, 1.0, 1.0, 0.0)  # up.x up.y base.x base.y

    def facecolor(self):
        return self.fill_colour if self.interior_style not in (0, 4) else "none"

    def edgecolor(self):
        return self.edge_colour if self.edge_visibility else "none"

    def linestyle(self):
        return LINE_TYPES.get(self.line_type, "-")

    def text_angle_deg(self, x_flip: bool, y_flip: bool):
        # CHARACTER ORIENTATION's up-vector is in VDC (data) space. matplotlib's
        # text `rotation` is measured CCW from horizontal in screen space, where
        # "up" always means +Y. If this file's VDC extent flips an axis (VDC
        # increasing right-to-left or top-to-bottom), the data-space up-vector
        # has to be mirrored on that axis before computing the screen angle.
        upx, upy, _basex, _basey = self.char_orientation
        if x_flip:
            upx = -upx
        if y_flip:
            upy = -upy
        return math.degrees(math.atan2(-upx, upy))


def render(cgm_path: str, out_path: str):
    data = open(cgm_path, "rb").read()
    cgm = CgmReader(data)
    attrs = Attributes()
    vdc_extent = None
    x_flip = False
    y_flip = False

    fig, ax = plt.subplots()
    patches_drawn = 0
    skipped = set()
    content_bbox = [None, None, None, None]  # xmin, ymin, xmax, ymax

    def touch(x, y, margin=0.0):
        if content_bbox[0] is None:
            content_bbox[0] = content_bbox[2] = x
            content_bbox[1] = content_bbox[3] = y
        content_bbox[0] = min(content_bbox[0], x - margin)
        content_bbox[1] = min(content_bbox[1], y - margin)
        content_bbox[2] = max(content_bbox[2], x + margin)
        content_bbox[3] = max(content_bbox[3], y + margin)

    while not cgm.eof():
        elem_class, elem_id, params = cgm.read_command_header()
        r = ParamReader(params, cgm)

        if elem_class == 0:  # delimiter
            continue

        elif elem_class == 1:  # metafile descriptor
            if elem_id == 3:  # VDC TYPE
                cgm.vdc_type = "integer" if r.enum() == 0 else "real"
            elif elem_id == 6:  # INDEX PRECISION
                cgm.index_precision = r.sint16()
            elif elem_id == 7:  # COLOUR PRECISION
                cgm.colour_precision = r.sint16()
            elif elem_id == 8:  # COLOUR INDEX PRECISION
                cgm.colour_index_precision = r.sint16()
            # METAFILE VERSION/DESCRIPTION/FONT LIST/etc: no rendering effect

        elif elem_class == 2:  # picture descriptor
            if elem_id == 2:  # COLOUR SELECTION MODE
                cgm.colour_selection_mode = "indexed" if r.enum() == 0 else "direct"
            elif elem_id == 6:  # VDC EXTENT
                vdc_extent = (r.point(), r.point())
                (x0, y0), (x1, y1) = vdc_extent
                x_flip = x0 > x1
                y_flip = y0 > y1

        elif elem_class == 3:  # control
            if elem_id == 1:  # VDC INTEGER PRECISION
                cgm.vdc_integer_precision = r.sint16()

        elif elem_class == 4:  # graphical primitive
            if elem_id == 1 or elem_id == 2:  # POLYLINE / DISJOINT POLYLINE
                pts = r.points()
                if len(pts) >= 2:
                    xs, ys = zip(*pts)
                    ax.plot(xs, ys, color=attrs.line_colour,
                            linewidth=attrs.line_width, linestyle=attrs.linestyle())
                    for x, y in pts:
                        touch(x, y)
                    patches_drawn += 1
            elif elem_id == 3:  # POLYMARKER
                pts = r.points()
                if pts:
                    xs, ys = zip(*pts)
                    ax.scatter(xs, ys, color=attrs.line_colour, marker="+")
                    for x, y in pts:
                        touch(x, y)
                    patches_drawn += 1
            elif elem_id in (4, 5):  # TEXT / RESTRICTED TEXT
                x, y = r.point()
                r.enum()  # final flag, not needed for a single-string render
                text = r.string()
                ax.text(x, y, text, color=attrs.text_colour,
                        fontsize=max(attrs.char_height * 0.6, 1),
                        rotation=attrs.text_angle_deg(x_flip, y_flip),
                        va="bottom", ha="left")
                touch(x, y, margin=attrs.char_height * max(len(text), 1) * 0.5)
                patches_drawn += 1
            elif elem_id == 7:  # POLYGON
                pts = r.points()
                if len(pts) >= 2:
                    ax.add_patch(MplPolygon(pts, closed=True,
                                             facecolor=attrs.facecolor(),
                                             edgecolor=attrs.edgecolor(),
                                             linewidth=attrs.edge_width))
                    for x, y in pts:
                        touch(x, y)
                    patches_drawn += 1
            elif elem_id == 11:  # RECTANGLE
                (x1, y1), (x2, y2) = r.point(), r.point()
                ax.add_patch(MplPolygon(
                    [(x1, y1), (x2, y1), (x2, y2), (x1, y2)], closed=True,
                    facecolor=attrs.facecolor(), edgecolor=attrs.edgecolor(),
                    linewidth=attrs.edge_width))
                touch(x1, y1)
                touch(x2, y2)
                patches_drawn += 1
            elif elem_id == 12:  # CIRCLE
                (cx, cy), radius = r.point(), r.vdc()
                ax.add_patch(plt.Circle((cx, cy), radius,
                                         facecolor=attrs.facecolor(),
                                         edgecolor=attrs.edgecolor(),
                                         linewidth=attrs.edge_width))
                touch(cx, cy, margin=radius)
                patches_drawn += 1
            elif elem_id == 17:  # ELLIPSE: center + two conjugate diameter endpoints
                (cx, cy), (d1x, d1y), (d2x, d2y) = r.point(), r.point(), r.point()
                width = 2 * math.hypot(d1x - cx, d1y - cy)
                height = 2 * math.hypot(d2x - cx, d2y - cy)
                angle = math.degrees(math.atan2(d1y - cy, d1x - cx))
                ax.add_patch(MplEllipse((cx, cy), width, height, angle=angle,
                                         facecolor=attrs.facecolor(),
                                         edgecolor=attrs.edgecolor(),
                                         linewidth=attrs.edge_width))
                touch(cx, cy, margin=max(width, height) / 2)
                patches_drawn += 1
            elif elem_id in (15, 16):  # CIRCULAR ARC CENTRE (+ CLOSE)
                (cx, cy) = r.point()
                sx, sy = r.point()
                ex, ey = r.point()
                radius = r.vdc()
                start_angle = math.degrees(math.atan2(sy, sx))
                end_angle = math.degrees(math.atan2(ey, ex))
                touch(cx, cy, margin=radius)
                if elem_id == 16:
                    close_type = r.enum()  # 0 = PIE, 1 = CHORD
                    if close_type == 0:
                        ax.add_patch(Wedge((cx, cy), radius, start_angle, end_angle,
                                            facecolor=attrs.facecolor(),
                                            edgecolor=attrs.edgecolor(),
                                            linewidth=attrs.edge_width))
                        patches_drawn += 1
                        continue
                n = 48
                a0, a1 = math.radians(start_angle), math.radians(end_angle)
                if a1 < a0:
                    a1 += 2 * math.pi
                arc_pts = [(cx + radius * math.cos(a), cy + radius * math.sin(a))
                           for a in [a0 + (a1 - a0) * k / n for k in range(n + 1)]]
                xs, ys = zip(*arc_pts)
                ax.plot(xs, ys, color=attrs.line_colour, linewidth=attrs.line_width)
                patches_drawn += 1
            else:
                skipped.add(("GraphicalPrimitive", elem_id))

        elif elem_class == 5:  # attribute
            if elem_id == 2:
                attrs.line_type = r.index()
            elif elem_id == 3:
                attrs.line_width = r.vdc()
            elif elem_id == 4:
                attrs.line_colour = r.colour()
            elif elem_id == 14:
                attrs.text_colour = r.colour()
            elif elem_id == 15:
                attrs.char_height = r.vdc()
            elif elem_id == 16:
                attrs.char_orientation = (r.vdc(), r.vdc(), r.vdc(), r.vdc())
            elif elem_id == 22:
                attrs.interior_style = r.enum()
            elif elem_id == 23:
                attrs.fill_colour = r.colour()
            elif elem_id == 27:
                pass  # EDGE TYPE - not applied to matplotlib edges below
            elif elem_id == 28:
                attrs.edge_width = r.vdc()
            elif elem_id == 29:
                attrs.edge_colour = r.colour()
            elif elem_id == 30:
                attrs.edge_visibility = r.enum()
            elif elem_id == 34:  # COLOUR TABLE
                idx = r._read_int(cgm.colour_index_precision, False)
                while r.remaining() >= 3:
                    cgm.colour_table[idx] = r.colour()
                    idx += 1
            # TEXT FONT INDEX(10)/other bundle indices: no rendering effect here

        else:
            skipped.add((f"class{elem_class}", elem_id))

    # Prefer zooming to the actual rendered content over the file's declared
    # VDC extent when the extent is much larger than what's actually drawn -
    # common in these NITF-generated CGMs, where a generic large extent is
    # declared but the real content occupies only a small corner of it.
    cx0, cy0, cx1, cy1 = content_bbox
    use_content_bbox = False
    if cx0 is not None:
        if vdc_extent is None:
            use_content_bbox = True
        else:
            (vx0, vy0), (vx1, vy1) = vdc_extent
            vdc_w, vdc_h = abs(vx1 - vx0), abs(vy1 - vy0)
            content_w, content_h = cx1 - cx0, cy1 - cy0
            if vdc_w > 0 and vdc_h > 0 and (content_w < vdc_w * 0.5 or content_h < vdc_h * 0.5):
                use_content_bbox = True

    if use_content_bbox:
        pad_x = (cx1 - cx0) * 0.1 or 10
        pad_y = (cy1 - cy0) * 0.1 or 10
        x0, x1 = cx0 - pad_x, cx1 + pad_x
        y0, y1 = cy0 - pad_y, cy1 + pad_y
        if x_flip:
            x0, x1 = x1, x0
        if y_flip:
            y0, y1 = y1, y0
        ax.set_xlim(x0, x1)
        ax.set_ylim(y0, y1)
    elif vdc_extent:
        (x0, y0), (x1, y1) = vdc_extent
        ax.set_xlim(x0, x1)
        ax.set_ylim(y0, y1)
    ax.set_aspect("equal")
    ax.axis("off")
    fig.savefig(out_path, dpi=150, bbox_inches="tight")
    plt.close(fig)

    if skipped:
        print(f"skipped unsupported elements: {sorted(skipped)}")
    print(f"saved {out_path} ({patches_drawn} primitive(s) rendered)")


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("cgm_path")
    ap.add_argument("output", nargs="?", default="output.png")
    args = ap.parse_args()
    render(args.cgm_path, args.output)


if __name__ == "__main__":
    sys.exit(main())
