package com.tresys.nitf.tools;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HexFormat;

import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.daffodil.api.Daffodil;
import org.apache.daffodil.api.DataProcessor;
import org.apache.daffodil.api.InputSourceDataInputStream;
import org.apache.daffodil.api.ParseResult;
import org.apache.daffodil.api.infoset.W3CDOMInfosetOutputter;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import static com.tresys.nitf.tools.Xml.firstChildElement;
import static com.tresys.nitf.tools.Xml.intText;
import static com.tresys.nitf.tools.Xml.text;

import javax.imageio.ImageIO;

/**
 * Reverses ExtractImages: reads a lightened infoset XML, resolves each
 * &lt;ExtractedImage&gt; marker against a directory of image/CGM files, and
 * replaces it with a proper &lt;NoCompression&gt; (re-encoded from the PNG's
 * pixels), &lt;JFIF&gt; (re-parsed from the JPG through the standalone
 * jpeg.dfdl.xsd schema), or GraphicSegment &lt;Data&gt; (re-encoded from the
 * raw .cgm bytes) subtree - restoring a valid infoset that UnparseToNitf can
 * turn back into a real NITF file.
 *
 * Usage: ReinlineImages <lightened.xml> <images-dir> <output.xml>
 */
public final class ReinlineImages {

    public static void main(String[] args) throws Exception {
        if (args.length != 3) {
            System.err.println("Usage: ReinlineImages <lightened.xml> <images-dir> <output.xml>");
            System.exit(1);
            return;
        }
        run(args);
    }

    private static void run(String[] args) throws Exception {
        File lightenedXml = new File(args[0]);
        File imagesDir = new File(args[1]);
        File outputXml = new File(args[2]);

        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document doc = dbf.newDocumentBuilder().parse(lightenedXml);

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

            Element marker = firstChildElement(data, "ExtractedImage");
            if (marker == null) {
                continue;
            }

            File imageFile = new File(imagesDir, marker.getTextContent().trim());
            byte[] magic = peekMagic(imageFile);

            if (isPng(magic)) {
                BufferedImage image = ImageIO.read(imageFile);
                byte[] raw = disassembleImage(image, header);
                Element noCompression = doc.createElement("NoCompression");
                Element hexBinaryPayload = doc.createElement("HexBinaryPayload");
                hexBinaryPayload.setTextContent(HexFormat.of().withUpperCase().formatHex(raw));
                noCompression.appendChild(hexBinaryPayload);
                data.removeChild(marker);
                data.appendChild(noCompression);
                System.out.println("segment " + i + ": re-inlined " + imageFile.getName() + " as <NoCompression>");
            } else if (isJpeg(magic)) {
                Element jfif = parseJfif(doc, imageFile);
                data.removeChild(marker);
                data.appendChild(jfif);
                updatePayloadLength(data, imageFile.length());
                System.out.println("segment " + i + ": re-inlined " + imageFile.getName() + " as <JFIF>");
            } else if (isJp2(magic)) {
                byte[] raw;
                try (InputStream in = new FileInputStream(imageFile)) {
                    raw = in.readAllBytes();
                }
                Element jpeg2000 = doc.createElement("JPEG2000");
                Element hexBinaryPayload = doc.createElement("HexBinaryPayload");
                hexBinaryPayload.setTextContent(HexFormat.of().withUpperCase().formatHex(raw));
                jpeg2000.appendChild(hexBinaryPayload);
                data.removeChild(marker);
                data.appendChild(jpeg2000);
                updatePayloadLength(data, raw.length);
                System.out.println("segment " + i + ": re-inlined " + imageFile.getName() + " as <JPEG2000>");
            } else {
                throw new IllegalArgumentException("unrecognized image file type: " + imageFile);
            }
        }

        NodeList graphicSegments = doc.getElementsByTagName("GraphicSegment");
        int gcount = graphicSegments.getLength();
        System.out.println("found " + gcount + " GraphicSegment(s)");

        for (int i = 0; i < gcount; i++) {
            Element graphicSegment = (Element) graphicSegments.item(i);
            Element marker = firstChildElement(graphicSegment, "ExtractedImage");
            if (marker == null) {
                continue;
            }

            File cgmFile = new File(imagesDir, marker.getTextContent().trim());
            byte[] raw;
            try (InputStream in = new FileInputStream(cgmFile)) {
                raw = in.readAllBytes();
            }

            Element data = doc.createElement("Data");
            data.setTextContent(HexFormat.of().withUpperCase().formatHex(raw));
            graphicSegment.removeChild(marker);
            graphicSegment.appendChild(data);
            System.out.println("graphic segment " + i + ": re-inlined " + cgmFile.getName() + " as <Data>");
        }

        Xml.write(doc, outputXml);
        System.out.println("wrote " + outputXml.getPath());
    }

    /**
     * PayloadLength is a sibling of JFIF that ExtractImages never touches, so
     * it already holds the original, correct value - which can be larger than
     * the extracted JFIF's own natural byte count if the original file had
     * trailing pad bytes after EOI (dfdl:fillByte). Only grow it if the
     * replacement image is actually bigger than what's already there.
     */
    private static void updatePayloadLength(Element data, long length) {
        Element payloadLength = firstChildElement(data, "PayloadLength");
        if (payloadLength == null) {
            return;
        }
        long existing = Long.parseLong(payloadLength.getTextContent().trim());
        if (length > existing) {
            payloadLength.setTextContent(Long.toString(length));
        }
    }

    private static byte[] peekMagic(File f) throws Exception {
        byte[] buf = new byte[8];
        try (InputStream in = new FileInputStream(f)) {
            in.read(buf);
        }
        return buf;
    }

    private static boolean isPng(byte[] m) {
        return (m[0] & 0xFF) == 0x89 && m[1] == 'P' && m[2] == 'N' && m[3] == 'G';
    }

    private static boolean isJpeg(byte[] m) {
        return (m[0] & 0xFF) == 0xFF && (m[1] & 0xFF) == 0xD8;
    }

    private static boolean isJp2(byte[] m) {
        // JP2 signature box: length(4) + "jP  " + 0x0D0A870A
        return m[4] == 'j' && m[5] == 'P' && m[6] == ' ' && m[7] == ' ';
    }

    // ---- NoCompression: re-encode pixels back into the block/band layout ----

    private static byte[] disassembleImage(BufferedImage image, Element header) {
        int nrows = intText(header, "NumberOfSignificantRowsInImage", image.getHeight());
        int ncols = intText(header, "NumberOfSignificantColumnsInImage", image.getWidth());
        int nbands = intText(header, "NumberOfBands", 1);
        String imode = text(header, "ImageMode");
        int nbpr = intText(header, "NumberOfBlocksPerRow", 1);
        int nbpc = intText(header, "NumberOfBlocksPerColumn", 1);
        int nppbh = intText(header, "NumberOfPixelsPerBlockHorizontal", 0);
        int nppbv = intText(header, "NumberOfPixelsPerBlockVertical", 0);
        int nbpp = intText(header, "NumberOfBitsPerPixelPerBand", 8);

        if (nppbh == 0) nppbh = ncols;
        if (nppbv == 0) nppbv = nrows;
        if (nbpp > 8) {
            throw new UnsupportedOperationException("NBPP=" + nbpp + " not supported (only 8-bit samples)");
        }

        int canvasW = nbpr * nppbh;
        int canvasH = nbpc * nppbv;
        byte[] pixels = new byte[canvasH * canvasW * nbands];

        if (nbands == 1) {
            int[] samples = image.getRaster().getPixels(0, 0, ncols, nrows, (int[]) null);
            for (int y = 0; y < nrows; y++) {
                for (int x = 0; x < ncols; x++) {
                    pixels[y * canvasW + x] = (byte) samples[y * ncols + x];
                }
            }
        } else if (nbands == 3) {
            int[] rgb = image.getRGB(0, 0, ncols, nrows, null, 0, ncols);
            for (int y = 0; y < nrows; y++) {
                for (int x = 0; x < ncols; x++) {
                    int p = rgb[y * ncols + x];
                    int base = (y * canvasW + x) * nbands;
                    pixels[base] = (byte) ((p >> 16) & 0xFF);
                    pixels[base + 1] = (byte) ((p >> 8) & 0xFF);
                    pixels[base + 2] = (byte) (p & 0xFF);
                }
            }
        } else {
            throw new UnsupportedOperationException("unsupported band count: " + nbands);
        }

        byte[] raw = new byte[canvasH * canvasW * nbands];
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
                                raw[pos + p] = pixels[(y * canvasW + x) * nbands + band];
                            }
                            pos += blockPixels;
                        }
                        break;
                    case "P":
                        for (int p = 0; p < blockPixels; p++) {
                            int y = br * nppbv + p / nppbh;
                            int x = bc * nppbh + p % nppbh;
                            for (int band = 0; band < nbands; band++) {
                                raw[pos + p * nbands + band] = pixels[(y * canvasW + x) * nbands + band];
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
                                    raw[pos + col] = pixels[(y * canvasW + x) * nbands + band];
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
                                raw[pos + p] = pixels[(y * canvasW + x) * nbands + band];
                            }
                            pos += blockPixels;
                        }
                        break;
                    default:
                        throw new UnsupportedOperationException("IMODE=" + imode + " not supported");
                }
            }
        }

        return raw;
    }

    // ---- JFIF: parse via the standalone jpeg.dfdl.xsd schema alone ----

    private static Element parseJfif(Document targetDoc, File jpgFile) throws Exception {
        DataProcessor dp = Jfif.processor();
        W3CDOMInfosetOutputter outputter = Daffodil.newW3CDOMInfosetOutputter();
        try (InputStream in = new FileInputStream(jpgFile)) {
            InputSourceDataInputStream isdis = Daffodil.newInputSourceDataInputStream(in);
            ParseResult result = dp.parse(isdis, outputter);
            if (result.isError()) {
                result.getDiagnostics().forEach(System.err::println);
                throw new RuntimeException("failed to parse " + jpgFile);
            }
        }
        Node imported = targetDoc.importNode(outputter.getResult().getDocumentElement(), true);
        return (Element) imported;
    }
}
