/*
 * Copyright (c) 2026 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 */
package org.uyuni.search.rpc;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

/**
 * The part of XML-RPC the search server needs: reading a method call with scalar parameters and writing
 * responses made of strings, numbers, booleans, arrays and structs. No external entities or DTDs are read.
 */
public final class XmlRpcCodec {

    /**
     * A method call.
     * @param method the method name, such as {@code index.search}
     * @param params the parameters: String, Integer, Long, Double, Boolean, List or Map
     */
    public record MethodCall(String method, List<Object> params) { }

    private XmlRpcCodec() {
    }

    /**
     * @param in the request body
     * @return the call
     * @throws IOException if the body is not a valid method call
     */
    public static MethodCall parseCall(InputStream in) throws IOException {
        try {
            Element root = newBuilder().parse(in).getDocumentElement();
            if (!"methodCall".equals(root.getNodeName())) {
                throw new IOException("Not a methodCall");
            }
            String method = text(child(root, "methodName"));
            List<Object> params = new ArrayList<>();
            Element paramsElement = child(root, "params");
            if (paramsElement != null) {
                for (Element param : children(paramsElement, "param")) {
                    params.add(parseValue(child(param, "value")));
                }
            }
            return new MethodCall(method, params);
        }
        catch (SAXException | ParserConfigurationException e) {
            throw new IOException("Invalid XML: " + e.getMessage(), e);
        }
    }

    /**
     * @param xml a request body, for tests
     * @return the call
     * @throws IOException if the body is not a valid method call
     */
    public static MethodCall parseCall(String xml) throws IOException {
        return parseCall(new ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static DocumentBuilder newBuilder() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory.newDocumentBuilder();
    }

    private static Object parseValue(Element value) throws IOException {
        if (value == null) {
            throw new IOException("Missing value");
        }
        Element typed = firstElement(value);
        if (typed == null) {
            return value.getTextContent();
        }
        return switch (typed.getNodeName()) {
            case "string" -> typed.getTextContent();
            case "int", "i4" -> Integer.valueOf(typed.getTextContent().trim());
            case "i8" -> Long.valueOf(typed.getTextContent().trim());
            case "double" -> Double.valueOf(typed.getTextContent().trim());
            case "boolean" -> "1".equals(typed.getTextContent().trim());
            case "array" -> {
                List<Object> items = new ArrayList<>();
                Element data = child(typed, "data");
                if (data != null) {
                    for (Element item : children(data, "value")) {
                        items.add(parseValue(item));
                    }
                }
                yield items;
            }
            case "struct" -> {
                Map<String, Object> members = new LinkedHashMap<>();
                for (Element member : children(typed, "member")) {
                    members.put(text(child(member, "name")), parseValue(child(member, "value")));
                }
                yield members;
            }
            default -> typed.getTextContent();
        };
    }

    private static String text(Element element) throws IOException {
        if (element == null) {
            throw new IOException("Missing element");
        }
        return element.getTextContent().trim();
    }

    private static Element child(Element parent, String name) {
        return children(parent, name).stream().findFirst().orElse(null);
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && name.equals(element.getNodeName())) {
                result.add(element);
            }
        }
        return result;
    }

    private static Element firstElement(Element parent) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                return element;
            }
        }
        return null;
    }

    /**
     * @param value a String, Integer, Long, Double, Float, Boolean, List or Map
     * @return a successful response containing the value
     */
    public static String response(Object value) {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<methodResponse><params><param>");
        appendValue(xml, value);
        return xml.append("</param></params></methodResponse>\n").toString();
    }

    /**
     * @param code the fault code
     * @param message the fault message
     * @return a fault response
     */
    public static String fault(int code, String message) {
        Map<String, Object> struct = new LinkedHashMap<>();
        struct.put("faultCode", code);
        struct.put("faultString", message);
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<methodResponse><fault>");
        appendValue(xml, struct);
        return xml.append("</fault></methodResponse>\n").toString();
    }

    private static void appendValue(StringBuilder xml, Object value) {
        xml.append("<value>");
        if (value instanceof Boolean b) {
            xml.append("<boolean>").append(b ? 1 : 0).append("</boolean>");
        }
        else if (value instanceof Integer || value instanceof Long) {
            xml.append(value instanceof Integer ? "<int>" : "<i8>").append(value)
               .append(value instanceof Integer ? "</int>" : "</i8>");
        }
        else if (value instanceof Number n) {
            xml.append("<double>").append(n.doubleValue()).append("</double>");
        }
        else if (value instanceof List<?> list) {
            xml.append("<array><data>");
            list.forEach(item -> appendValue(xml, item));
            xml.append("</data></array>");
        }
        else if (value instanceof Map<?, ?> map) {
            xml.append("<struct>");
            map.forEach((name, member) -> {
                xml.append("<member><name>").append(escape(String.valueOf(name))).append("</name>");
                appendValue(xml, member);
                xml.append("</member>");
            });
            xml.append("</struct>");
        }
        else {
            xml.append("<string>").append(escape(String.valueOf(value))).append("</string>");
        }
        xml.append("</value>");
    }

    private static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '&' -> out.append("&amp;");
                case '"' -> out.append("&quot;");
                default -> {
                    // characters that are not allowed in XML 1.0 are dropped
                    if (c >= 0x20 || c == '\t' || c == '\n' || c == '\r') {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
