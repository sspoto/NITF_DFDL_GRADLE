package com.tresys.nitf.tools;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** Small DOM-walking helpers shared by the NITF infoset XML tools. */
final class Xml {
    private Xml() {}

    static Element firstChildElement(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.ELEMENT_NODE && n.getNodeName().equals(name)) {
                return (Element) n;
            }
        }
        return null;
    }

    static Element firstChildElementAnyOf(Element parent, String... names) {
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

    static String text(Element parent, String childName) {
        Element e = firstChildElement(parent, childName);
        return e == null ? null : e.getTextContent().trim();
    }

    static int intText(Element parent, String childName, int defaultValue) {
        String s = text(parent, childName);
        return (s == null || s.isEmpty()) ? defaultValue : Integer.parseInt(s);
    }

    static void write(Document doc, File out) throws Exception {
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.INDENT, "yes");
        t.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
        try (OutputStream os = new FileOutputStream(out)) {
            t.transform(new DOMSource(doc), new StreamResult(os));
        }
    }
}
