#!/usr/bin/env python3
"""
Extract the first image segment out of a NITF 2.1 file and save it as a PNG.

Handles IC in {NC, NM} (no compression) by reshaping the raw pixel bytes
per the subheader's block/band layout. Handles JPEG (IC in {C3, M3, C5,
M5, I1}) and JPEG2000 (IC in {C8, M8}) by handing the segment's Data
bytes straight to Pillow - both are already complete standalone streams
(JFIF SOI...EOI, or a full JP2 box structure), so no NITF-specific
decoding is needed. Other compressed formats (bilevel: C1/M1, vector
quantization: C4/M4) are not handled.

Usage:
    python nitf_extract_image.py path/to/file.nitf [output.png] [--segment N]
"""
import argparse
import io
import sys

import numpy as np
from PIL import Image


class Cursor:
    def __init__(self, data: bytes):
        self.data = data
        self.pos = 0

    def read(self, n: int) -> bytes:
        chunk = self.data[self.pos:self.pos + n]
        self.pos += n
        return chunk

    def read_str(self, n: int) -> str:
        return self.read(n).decode("ascii", errors="replace")

    def read_int(self, n: int) -> int:
        s = self.read_str(n).strip()
        return int(s) if s else 0

    def skip(self, n: int) -> None:
        self.pos += n


def parse_file_header(c: Cursor):
    c.read_str(9)          # FHDR+FVER, e.g. "NITF02.10"
    c.read_str(2)          # CLEVEL
    c.read_str(4)          # STYPE
    c.read_str(10)         # OSTAID
    c.read_str(14)         # FDT
    c.read_str(80)         # FTITLE
    c.read_str(1)          # FSCLAS
    c.read_str(2)          # FSCLSY
    c.read_str(11)         # FSCODE
    c.read_str(2)          # FSCTLH
    c.read_str(20)         # FSREL
    c.read_str(2)          # FSDCTP
    c.read_str(8)          # FSDCDT
    c.read_str(4)          # FSDCXM
    c.read_str(1)          # FSDG
    c.read_str(8)          # FSDGDT
    c.read_str(43)         # FSCLTX
    c.read_str(1)          # FSCATP
    c.read_str(40)         # FSCAUT
    c.read_str(1)          # FSCRSN
    c.read_str(8)          # FSSRDT
    c.read_str(15)         # FSCTLN
    c.read_str(5)          # FSCOP
    c.read_str(5)          # FSCPYS
    c.read_str(1)          # ENCRYP
    c.read(3)               # FBKGC
    c.read_str(24)         # ONAME
    c.read_str(18)         # OPHONE
    file_length = c.read_int(12)   # FL
    header_length = c.read_int(6)  # HL

    numi = c.read_int(3)
    images = []
    for _ in range(numi):
        subheader_len = c.read_int(6)  # LISHn
        data_len = c.read_int(10)      # LIn
        images.append((subheader_len, data_len))

    nums = c.read_int(3)
    graphics = []
    for _ in range(nums):
        subheader_len = c.read_int(4)  # LSSHn
        data_len = c.read_int(6)       # LSn
        graphics.append((subheader_len, data_len))

    c.read_int(3)  # NUMX (reserved, no repeating fields)

    numt = c.read_int(3)
    for _ in range(numt):
        c.read_int(4)  # LTSHn
        c.read_int(5)  # LTn

    numdes = c.read_int(3)
    for _ in range(numdes):
        c.read_int(4)  # LDSHn
        c.read_int(9)  # LDn

    numres = c.read_int(3)
    for _ in range(numres):
        c.read_int(4)  # LRESHn
        c.read_int(7)  # LREn

    udhdl = c.read_int(5)
    if udhdl > 0:
        c.read_int(3)
        c.skip(udhdl - 3)

    xhdl = c.read_int(5)
    if xhdl > 0:
        c.read_int(3)
        c.skip(xhdl - 3)

    assert c.pos == header_length, f"header length mismatch: read {c.pos}, HL={header_length}"
    return file_length, header_length, images, graphics


def parse_image_subheader(sub: bytes):
    c = Cursor(sub)
    c.read_str(2)   # IM
    c.read_str(10)  # IID1
    c.read_str(14)  # IDATIM
    c.read_str(17)  # TGTID
    c.read_str(80)  # IID2
    c.read_str(1)   # ISCLAS
    c.read_str(2)   # ISCLSY
    c.read_str(11)  # ISCODE
    c.read_str(2)   # ISCTLH
    c.read_str(20)  # ISREL
    c.read_str(2)   # ISDCTP
    c.read_str(8)   # ISDCDT
    c.read_str(4)   # ISDCXM
    c.read_str(1)   # ISDG
    c.read_str(8)   # ISDGDT
    c.read_str(43)  # ISCLTX
    c.read_str(1)   # ISCATP
    c.read_str(40)  # ISCAUT
    c.read_str(1)   # ISCRSN
    c.read_str(8)   # ISSRDT
    c.read_str(15)  # ISCTLN
    c.read_str(1)   # ENCRYP
    c.read_str(42)  # ISORCE
    nrows = c.read_int(8)
    ncols = c.read_int(8)
    pvtype = c.read_str(3).strip()
    irep = c.read_str(8).strip()
    icat = c.read_str(8).strip()
    abpp = c.read_int(2)
    c.read_str(1)   # PJUST
    icords = c.read_str(1).strip()
    if icords:
        c.read_str(60)  # IGEOLO

    nicom = c.read_int(1)
    for _ in range(nicom):
        c.read_str(80)

    ic = c.read_str(2).strip()
    if ic not in ("NC", "NM"):
        c.read_str(4)  # COMRAT, present whenever the image is compressed

    nbands = c.read_int(1)
    if nbands == 0:
        nbands = c.read_int(5)  # XBANDS

    for _ in range(nbands):
        c.read_str(2)   # IREPBANDn
        c.read_str(6)   # ISUBCATn
        c.read_str(1)   # IFCn
        c.read_str(3)   # IMFLTn
        nluts = c.read_int(1)
        if nluts > 0:
            nelut = c.read_int(5)
            c.skip(nluts * nelut)

    c.read_str(1)   # ISYNC
    imode = c.read_str(1).strip()
    nbpr = c.read_int(4)
    nbpc = c.read_int(4)
    nppbh = c.read_int(4)
    nppbv = c.read_int(4)
    nbpp = c.read_int(2)

    if nppbh == 0:
        nppbh = ncols
    if nppbv == 0:
        nppbv = nrows

    return dict(
        nrows=nrows, ncols=ncols, pvtype=pvtype, irep=irep, icat=icat,
        abpp=abpp, ic=ic, nbands=nbands, imode=imode,
        nbpr=nbpr, nbpc=nbpc, nppbh=nppbh, nppbv=nppbv, nbpp=nbpp,
    )


def dtype_for(nbpp: int) -> np.dtype:
    if nbpp <= 8:
        return np.dtype(np.uint8)
    if nbpp <= 16:
        return np.dtype(">u2")  # NITF is big-endian
    raise ValueError(f"unsupported NBPP={nbpp}")


def assemble_image(raw: bytes, meta: dict) -> np.ndarray:
    nrows, ncols, nbands = meta["nrows"], meta["ncols"], meta["nbands"]
    nbpr, nbpc = meta["nbpr"], meta["nbpc"]
    nppbh, nppbv = meta["nppbh"], meta["nppbv"]
    imode = meta["imode"]
    dt = dtype_for(meta["nbpp"])
    bytes_per_px = dt.itemsize

    canvas = np.zeros((nbpc * nppbv, nbpr * nppbh, nbands), dtype=dt)
    block_pixels = nppbh * nppbv
    block_band_bytes = block_pixels * bytes_per_px

    pos = 0
    for br in range(nbpc):
        for bc in range(nbpr):
            if imode == "B":
                block = np.empty((nbands, nppbv, nppbh), dtype=dt)
                for band in range(nbands):
                    block[band] = np.frombuffer(
                        raw, dtype=dt, count=block_pixels, offset=pos
                    ).reshape(nppbv, nppbh)
                    pos += block_band_bytes
                tile = np.moveaxis(block, 0, -1)
            elif imode == "P":
                count = block_pixels * nbands
                tile = np.frombuffer(
                    raw, dtype=dt, count=count, offset=pos
                ).reshape(nppbv, nppbh, nbands)
                pos += count * bytes_per_px
            elif imode == "R":
                tile = np.empty((nppbv, nppbh, nbands), dtype=dt)
                for row in range(nppbv):
                    for band in range(nbands):
                        tile[row, :, band] = np.frombuffer(
                            raw, dtype=dt, count=nppbh, offset=pos
                        )
                        pos += nppbh * bytes_per_px
            elif imode == "S":
                # Band sequential across the whole image (only sensible
                # when there's a single block, i.e. NBPR == NBPC == 1).
                tile = np.empty((nppbv, nppbh, nbands), dtype=dt)
                for band in range(nbands):
                    tile[:, :, band] = np.frombuffer(
                        raw, dtype=dt, count=block_pixels, offset=pos
                    ).reshape(nppbv, nppbh)
                    pos += block_band_bytes
            else:
                raise ValueError(f"unsupported IMODE={imode!r}")

            row0, col0 = br * nppbv, bc * nppbh
            canvas[row0:row0 + nppbv, col0:col0 + nppbh, :] = tile

    return canvas[:nrows, :ncols, :]


def to_pil(arr: np.ndarray, irep: str) -> Image.Image:
    if arr.dtype != np.uint8:
        # Simple linear stretch down to 8 bit for preview purposes.
        maxval = arr.max() or 1
        arr = (arr.astype(np.float32) / maxval * 255).astype(np.uint8)

    nbands = arr.shape[-1]
    if nbands == 1 or irep == "MONO":
        return Image.fromarray(arr[:, :, 0], mode="L")
    if nbands == 3:
        return Image.fromarray(arr, mode="RGB")
    if nbands == 4:
        return Image.fromarray(arr, mode="RGBA")
    raise ValueError(f"don't know how to display {nbands}-band image (IREP={irep})")


def extract(nitf_path: str, segment_index: int = 0) -> Image.Image:
    with open(nitf_path, "rb") as f:
        data = f.read()

    c = Cursor(data)
    _file_length, header_length, images, _graphics = parse_file_header(c)
    if not images:
        raise ValueError("file has no image segments")
    if segment_index >= len(images):
        raise ValueError(f"file only has {len(images)} image segment(s)")

    offset = header_length
    for i, (sub_len, data_len) in enumerate(images):
        if i == segment_index:
            sub_bytes = data[offset:offset + sub_len]
            image_data_offset = offset + sub_len
            meta = parse_image_subheader(sub_bytes)
            raw = data[image_data_offset:image_data_offset + data_len]

            if meta["ic"] in ("C3", "M3", "C5", "M5", "I1", "C8", "M8"):
                # Embedded NITF JPEG/JPEG2000 data is already a complete
                # standalone stream (JFIF SOI...EOI, or a full JP2 box
                # structure) - hand it straight to Pillow, no NITF-specific
                # decoding needed.
                return Image.open(io.BytesIO(raw)).convert(
                    "L" if meta["irep"] == "MONO" else "RGB"
                )
            if meta["ic"] not in ("NC", "NM"):
                raise ValueError(
                    f"IC={meta['ic']!r} is not a supported compression "
                    f"(supported: NC, NM, C3, M3, C5, M5, I1, C8, M8)"
                )

            arr = assemble_image(raw, meta)
            return to_pil(arr, meta["irep"])
        offset += sub_len + data_len

    raise AssertionError("unreachable")


def extract_graphic(nitf_path: str, segment_index: int = 0) -> bytes:
    """Return the raw CGM bytes of a graphic segment - no decoding, since a
    NITF graphic segment's Data is just the CGM stream verbatim."""
    with open(nitf_path, "rb") as f:
        data = f.read()

    c = Cursor(data)
    _file_length, header_length, images, graphics = parse_file_header(c)
    if not graphics:
        raise ValueError("file has no graphic segments")
    if segment_index >= len(graphics):
        raise ValueError(f"file only has {len(graphics)} graphic segment(s)")

    offset = header_length
    for sub_len, data_len in images:
        offset += sub_len + data_len

    for i, (sub_len, data_len) in enumerate(graphics):
        if i == segment_index:
            return data[offset + sub_len:offset + sub_len + data_len]
        offset += sub_len + data_len

    raise AssertionError("unreachable")


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("nitf_path")
    ap.add_argument("output", nargs="?", help="default: output.png for images, output.cgm for graphics")
    ap.add_argument("--segment", type=int, default=0, help="segment index (default 0)")
    ap.add_argument("--type", choices=["image", "graphic"], default="image",
                     help="extract an image segment (default) or a graphic segment")
    args = ap.parse_args()

    if args.type == "graphic":
        output = args.output or "output.cgm"
        raw = extract_graphic(args.nitf_path, args.segment)
        with open(output, "wb") as f:
            f.write(raw)
        print(f"saved {output} ({len(raw)} bytes)")
    else:
        output = args.output or "output.png"
        img = extract(args.nitf_path, args.segment)
        img.save(output)
        print(f"saved {output} ({img.size[0]}x{img.size[1]}, mode={img.mode})")


if __name__ == "__main__":
    sys.exit(main())
