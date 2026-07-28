# NITF
NITF - MIL-STD-2500C - National Imagery Transmission Format

A DFDL schema for parsing/unparsing NITF files with [Apache Daffodil](https://daffodil.apache.org/).

## Build and test

```
./gradlew test
```

## Tools

A few Gradle tasks and Python scripts built on top of the schema for working with NITF files and the infoset XML Daffodil produces from them.

### Unparse an infoset XML back into a binary NITF file

Takes a Daffodil infoset XML (e.g. one of the `*.ntf.xml` files under `src/test/resources/ntb-baseline/`) and reconstitutes the original binary file using the schema in `src/main/resources`.

```
./gradlew unparse --args="src/test/resources/ntb-baseline/i_3015a.ntf.xml build/i_3015a.ntf"
```

### Extract images out of an infoset XML

Walks every `ImageSegment`/`GraphicSegment` in an infoset XML, writes each `Data` payload out to its own file (PNG for uncompressed images, JPG for JFIF-compressed images, CGM for graphic segments), and replaces it in the XML with a small `<ExtractedImage>` marker - shrinking a multi-megabyte infoset down to something readable. The third argument (where to write the lightened XML) is optional; it defaults to alongside the *input* file, so pass it explicitly to keep output together under `build/` as below.

```
./gradlew extractImages --args="src/test/resources/ntb-baseline/ns3361c.nsf.xml build/extracted build/ns3361c.lightened.xml"
```

### Re-inline extracted images back into an infoset XML

Reverses `extractImages`: resolves each `<ExtractedImage>` marker against a directory of image/CGM files and rebuilds the real `<NoCompression>`/`<JFIF>`/`<Data>` content, restoring a valid infoset that `unparse` can turn back into a real NITF file.

```
./gradlew reinlineImages --args="build/ns3361c.lightened.xml build/extracted build/ns3361c.reinlined.xml"
./gradlew unparse --args="build/ns3361c.reinlined.xml build/ns3361c.nsf"
```

### Extract an image or graphic segment straight from a binary NITF file

If you already have the `.ntf`/`.nsf` file itself (not just its infoset XML), `scripts/nitf_extract_image.py` reads it directly - no Gradle/JVM needed. Requires `pip install -r scripts/requirements.txt`.

```
python scripts/nitf_extract_image.py path/to/file.ntf output.png                    # image segment (default)
python scripts/nitf_extract_image.py path/to/file.ntf output.png --segment 1        # a later image segment
python scripts/nitf_extract_image.py path/to/file.ntf output.cgm --type graphic     # graphic segment (CGM)
```

### View an extracted CGM graphic segment

`scripts/cgm_view.py` is a minimal binary CGM (ISO/IEC 8632) renderer - not a general-purpose viewer, just enough to render the polylines/polygons/text/shapes that NITF-style map-symbology graphic segments actually use.

```
python scripts/cgm_view.py output.cgm output.png
```
