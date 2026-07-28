package com.tresys.nitf.tools;

import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.util.HexFormat;

import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.daffodil.api.UnparseResult;
import org.apache.daffodil.api.Daffodil;
import org.apache.daffodil.api.infoset.InfosetInputter;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import static com.tresys.nitf.tools.Xml.firstChildElement;
import static com.tresys.nitf.tools.Xml.firstChildElementAnyOf;
import static com.tresys.nitf.tools.Xml.intText;
import static com.tresys.nitf.tools.Xml.text;

/**
 * Walks a NITF DFDL infoset XML file, extracts every ImageSegment's Data
 * payload out to its own image file (PNG for NoCompression, JPG for JFIF)
 * and every GraphicSegment's Data (raw CGM bytes) out to its own .cgm file,
 * and replaces the extracted content in the in-memory XML with a small
 * &lt;ExtractedImage&gt; marker pointing at the file that was written. Once
 * every segment has been processed, the lightened XML is written out.
 *
 * Usage: ExtractImages <input.xml> <output-dir> [<output.xml>]
 */
public final class ExtractImages {

    public static void main(String[] args) throws Exception {
        if (args.length < 2 || args.length > 3) {
            System.err.println("Usage: ExtractImages <input.xml> <output-dir> [<output.xml>]");
            System.exit(1);
            return;
        }
        run(args);
    }

    private static void run(String[] args) throws Exception {
        File inputXml = new File(args[0]);
        File outDir = new File(args[1]);
        outDir.mkdirs();

        String baseName = inputXml.getName().replaceFirst("\\.[^.]+$", "");
        File outputXml = args.length == 3
                ? new File(args[2])
                : new File(inputXml.getParentFile(), baseName + ".lightened.xml");

        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        DocumentBuilder db = dbf.newDocumentBuilder();
        Document doc = db.parse(inputXml);

        NodeList imageSegments = doc.getElementsByTagName("ImageSegment");
        int count = imageSegments.getLength();
        System.out.println("found " + count + " ImageSegment(s)");

        for (int i = 0; i < count; i++) {
            Element imageSegment = (Element) imageSegments.item(i);
            Element header = firstChildElement(imageSegment, "Header");
            Element data = firstChildElement(imageSegment, "Data");
            if (header == null || data == null) {
                continue;
            }

            Element payload = firstChildElementAnyOf(data, "NoCompression", "JFIF", "JPEG2000", "BiLevel", "VectorQuantization");
            if (payload == null) {
                continue;
            }

            String tag = payload.getTagName();
            File outFile;
            if (tag.equals("NoCompression")) {
                outFile = new File(outDir, baseName + "_seg" + i + ".png");
                extractUncompressed(header, payload, outFile);
            } else if (tag.equals("JFIF")) {
                outFile = new File(outDir, baseName + "_seg" + i + ".jpg");
                extractJfif(payload, outFile);
            } else if (tag.equals("JPEG2000")) {
                outFile = new File(outDir, baseName + "_seg" + i + ".jp2");
                extractRawPayload(payload, outFile);
            } else {
                System.out.println("segment " + i + ": unsupported Data payload <" + tag + ">, leaving as-is");
                continue;
            }

            data.removeChild(payload);
            Element marker = doc.createElement("ExtractedImage");
            marker.setTextContent(outFile.getName());
            data.appendChild(marker);
            System.out.println("segment " + i + ": wrote " + outFile.getPath());
        }

        NodeList graphicSegments = doc.getElementsByTagName("GraphicSegment");
        int gcount = graphicSegments.getLength();
        System.out.println("found " + gcount + " GraphicSegment(s)");

        for (int i = 0; i < gcount; i++) {
            Element graphicSegment = (Element) graphicSegments.item(i);
            Element data = firstChildElement(graphicSegment, "Data");
            if (data == null) {
                continue;
            }

            byte[] raw = HexFormat.of().parseHex(data.getTextContent().replaceAll("\\s+", ""));
            File outFile = new File(outDir, baseName + "_gseg" + i + ".cgm");
            try (OutputStream out = new FileOutputStream(outFile)) {
                out.write(raw);
            }

            graphicSegment.removeChild(data);
            Element marker = doc.createElement("ExtractedImage");
            marker.setTextContent(outFile.getName());
            graphicSegment.appendChild(marker);
            System.out.println("graphic segment " + i + ": wrote " + outFile.getPath());
        }

        Xml.write(doc, outputXml);
        System.out.println("wrote " + outputXml.getPath());
    }

    // ---- NoCompression: hex-decode + reshape per IMODE/block layout ----

    private static void extractUncompressed(Element header, Element noCompression, File outFile) throws Exception {
        int nrows = intText(header, "NumberOfSignificantRowsInImage", 0);
        int ncols = intText(header, "NumberOfSignificantColumnsInImage", 0);
        int nbands = intText(header, "NumberOfBands", 1);
        String imode = text(header, "ImageMode");
        int nbpr = intText(header, "NumberOfBlocksPerRow", 1);
        int nbpc = intText(header, "NumberOfBlocksPerColumn", 1);
        int nppbh = intText(header, "NumberOfPixelsPerBlockHorizontal", 0);
        int nppbv = intText(header, "NumberOfPixelsPerBlockVertical", 0);
        int nbpp = intText(header, "NumberOfBitsPerPixelPerBand", 8);
        String irep = text(header, "ImageRepresentation");

        if (nppbh == 0) nppbh = ncols;
        if (nppbv == 0) nppbv = nrows;
        if (nbpp > 8) {
            throw new UnsupportedOperationException("NBPP=" + nbpp + " not supported (only 8-bit samples)");
        }

        Element hexBinaryPayload = firstChildElement(noCompression, "HexBinaryPayload");
        if (hexBinaryPayload == null) {
            throw new UnsupportedOperationException(
                    "NoCompression has no HexBinaryPayload (likely a BlobPayload, for payloads over the "
                            + "maxBinarySizeInBytes threshold) - not supported");
        }
        byte[] raw = HexFormat.of().parseHex(hexBinaryPayload.getTextContent().replaceAll("\\s+", ""));

        int canvasW = nbpr * nppbh;
        int canvasH = nbpc * nppbv;
        byte[] pixels = new byte[canvasH * canvasW * nbands];
        int blockPixels = nppbh * nppbv;
        int pos = 0;

        for (int br = 0; br < nbpc; br++) {
            for (int bc = 0; bc < nbpr; bc++) {
                switch (imode) {
                    case "B":
                        for (int band = 0; band < nbands; band++) {
                            for (int p = 0; p < blockPixels; p++) {
                                int y = br * nppbv + p / nppbh;
                                int x = bc * nppbh + p % nppbh;
                                pixels[(y * canvasW + x) * nbands + band] = raw[pos + p];
                            }
                            pos += blockPixels;
                        }
                        break;
                    case "P":
                        for (int p = 0; p < blockPixels; p++) {
                            int y = br * nppbv + p / nppbh;
                            int x = bc * nppbh + p % nppbh;
                            for (int band = 0; band < nbands; band++) {
                                pixels[(y * canvasW + x) * nbands + band] = raw[pos + p * nbands + band];
                            }
                        }
                        pos += blockPixels * nbands;
                        break;
                    case "R":
                        for (int row = 0; row < nppbv; row++) {
                            for (int band = 0; band < nbands; band++) {
                                for (int col = 0; col < nppbh; col++) {
                                    int y = br * nppbv + row;
                                    int x = bc * nppbh + col;
                                    pixels[(y * canvasW + x) * nbands + band] = raw[pos + col];
                                }
                                pos += nppbh;
                            }
                        }
                        break;
                    case "S":
                        for (int band = 0; band < nbands; band++) {
                            for (int p = 0; p < blockPixels; p++) {
                                int y = br * nppbv + p / nppbh;
                                int x = bc * nppbh + p % nppbh;
                                pixels[(y * canvasW + x) * nbands + band] = raw[pos + p];
                            }
                            pos += blockPixels;
                        }
                        break;
                    default:
                        throw new UnsupportedOperationException("IMODE=" + imode + " not supported");
                }
            }
        }

        BufferedImage image;
        if (nbands == 1 || "MONO".equals(irep)) {
            image = new BufferedImage(ncols, nrows, BufferedImage.TYPE_BYTE_GRAY);
            WritableRaster raster = image.getRaster();
            int[] samples = new int[ncols * nrows];
            for (int y = 0; y < nrows; y++) {
                for (int x = 0; x < ncols; x++) {
                    samples[y * ncols + x] = pixels[(y * canvasW + x) * nbands] & 0xFF;
                }
            }
            raster.setPixels(0, 0, ncols, nrows, samples);
        } else if (nbands == 3) {
            image = new BufferedImage(ncols, nrows, BufferedImage.TYPE_INT_RGB);
            int[] rgb = new int[ncols * nrows];
            for (int y = 0; y < nrows; y++) {
                for (int x = 0; x < ncols; x++) {
                    int base = (y * canvasW + x) * nbands;
                    rgb[y * ncols + x] = ((pixels[base] & 0xFF) << 16)
                            | ((pixels[base + 1] & 0xFF) << 8)
                            | (pixels[base + 2] & 0xFF);
                }
            }
            image.setRGB(0, 0, ncols, nrows, rgb, 0, ncols);
        } else {
            throw new UnsupportedOperationException("unsupported band count: " + nbands);
        }

        ImageIO.write(image, "png", outFile);
    }

    // ---- JPEG2000: already a complete standalone .jp2 stream, just dump the bytes ----

    private static void extractRawPayload(Element hexBinaryOrBlob, File outFile) throws Exception {
        Element hexBinaryPayload = firstChildElement(hexBinaryOrBlob, "HexBinaryPayload");
        if (hexBinaryPayload == null) {
            throw new UnsupportedOperationException(
                    "<" + hexBinaryOrBlob.getTagName() + "> has no HexBinaryPayload (likely a BlobPayload, "
                            + "for payloads over the maxBinarySizeInBytes threshold) - not supported");
        }
        byte[] raw = HexFormat.of().parseHex(hexBinaryPayload.getTextContent().replaceAll("\\s+", ""));
        try (OutputStream out = new FileOutputStream(outFile)) {
            out.write(raw);
        }
    }

    // ---- JFIF: unparse via the standalone jpeg.dfdl.xsd schema alone ----

    private static void extractJfif(Element jfifElement, File outFile) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document standalone = dbf.newDocumentBuilder().newDocument();
        Node imported = standalone.importNode(jfifElement, true);
        standalone.appendChild(imported);

        try (OutputStream out = new FileOutputStream(outFile)) {
            InfosetInputter inputter = Daffodil.newW3CDOMInfosetInputter(standalone);
            WritableByteChannel channel = Channels.newChannel(out);
            UnparseResult result = Jfif.processor().unparse(inputter, channel);
            if (result.isError()) {
                result.getDiagnostics().forEach(System.err::println);
                throw new RuntimeException("failed to unparse JFIF segment");
            }
        }
    }
}
