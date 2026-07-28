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
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.apache.daffodil.api.Compiler;
import org.apache.daffodil.api.Daffodil;
import org.apache.daffodil.api.DataProcessor;
import org.apache.daffodil.api.ProcessorFactory;
import org.apache.daffodil.api.UnparseResult;
import org.apache.daffodil.api.infoset.InfosetInputter;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Walks a NITF DFDL infoset XML file, extracts every ImageSegment's Data
 * payload out to its own image file (PNG for NoCompression, JPG for JFIF),
 * and replaces the extracted content in the in-memory XML with a small
 * &lt;ExtractedImage&gt; marker pointing at the file that was written. Once
 * every ImageSegment has been processed, the lightened XML is written out.
 *
 * Usage: ExtractImages <input.xml> <output-dir> [<output.xml>]
 */
public final class ExtractImages {

    private static final String JPEG_SCHEMA_RESOURCE = "/com/mitre/jpeg/xsd/jpeg.dfdl.xsd";

    private DataProcessor jfifProcessor;

    public static void main(String[] args) throws Exception {
        if (args.length < 2 || args.length > 3) {
            System.err.println("Usage: ExtractImages <input.xml> <output-dir> [<output.xml>]");
            System.exit(1);
            return;
        }
        new ExtractImages().run(args);
    }

    private void run(String[] args) throws Exception {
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

        writeXml(doc, outputXml);
        System.out.println("wrote " + outputXml.getPath());
    }

    // ---- XML helpers ----

    private static Element firstChildElement(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.ELEMENT_NODE && n.getNodeName().equals(name)) {
                return (Element) n;
            }
        }
        return null;
    }

    private static Element firstChildElementAnyOf(Element parent, String... names) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.ELEMENT_NODE) {
                for (String name : names) {
                    if (n.getNodeName().equals(name)) {
                        return (Element) n;
                    }
                }
            }
        }
        return null;
    }

    private static String text(Element parent, String childName) {
        Element e = firstChildElement(parent, childName);
        return e == null ? null : e.getTextContent().trim();
    }

    private static int intText(Element parent, String childName, int defaultValue) {
        String s = text(parent, childName);
        return (s == null || s.isEmpty()) ? defaultValue : Integer.parseInt(s);
    }

    private static void writeXml(Document doc, File out) throws Exception {
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.INDENT, "yes");
        t.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
        try (OutputStream os = new FileOutputStream(out)) {
            t.transform(new DOMSource(doc), new StreamResult(os));
        }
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

        byte[] raw = HexFormat.of().parseHex(noCompression.getTextContent().replaceAll("\\s+", ""));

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

    // ---- JFIF: unparse via the standalone jpeg.dfdl.xsd schema alone ----

    private DataProcessor jfifProcessor() throws java.io.IOException {
        if (jfifProcessor == null) {
            Compiler compiler = Daffodil.compiler();
            ProcessorFactory pf = compiler.compileResource(JPEG_SCHEMA_RESOURCE);
            if (pf.isError()) {
                pf.getDiagnostics().forEach(System.err::println);
                throw new RuntimeException("failed to compile " + JPEG_SCHEMA_RESOURCE);
            }
            DataProcessor dp = pf.onPath("/");
            if (dp.isError()) {
                dp.getDiagnostics().forEach(System.err::println);
                throw new RuntimeException("failed to prepare JFIF data processor");
            }
            jfifProcessor = dp;
        }
        return jfifProcessor;
    }

    private void extractJfif(Element jfifElement, File outFile) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        Document standalone = dbf.newDocumentBuilder().newDocument();
        Node imported = standalone.importNode(jfifElement, true);
        standalone.appendChild(imported);

        try (OutputStream out = new FileOutputStream(outFile)) {
            InfosetInputter inputter = Daffodil.newW3CDOMInfosetInputter(standalone);
            WritableByteChannel channel = Channels.newChannel(out);
            UnparseResult result = jfifProcessor().unparse(inputter, channel);
            if (result.isError()) {
                result.getDiagnostics().forEach(System.err::println);
                throw new RuntimeException("failed to unparse JFIF segment");
            }
        }
    }
}
