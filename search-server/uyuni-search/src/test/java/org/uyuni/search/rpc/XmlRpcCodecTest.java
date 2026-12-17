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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

class XmlRpcCodecTest {

    private static final String SEARCH_CALL = """
            <?xml version="1.0" encoding="UTF-8"?>
            <methodCall>
              <methodName>index.search</methodName>
              <params>
                <param><value><string>12345678901</string></value></param>
                <param><value><string>package</string></value></param>
                <param><value>(name:(a &amp; b))</value></param>
                <param><value><boolean>1</boolean></value></param>
                <param><value><int>7</int></value></param>
              </params>
            </methodCall>
            """;

    @Test
    void parsesAMethodCall() throws IOException {
        XmlRpcCodec.MethodCall call = XmlRpcCodec.parseCall(SEARCH_CALL);
        assertEquals("index.search", call.method());
        assertEquals(List.of("12345678901", "package", "(name:(a & b))", true, 7), call.params());
    }

    @Test
    void refusesDocumentTypesAndGarbage() {
        assertThrows(IOException.class, () -> XmlRpcCodec.parseCall(
                "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]>" +
                "<methodCall><methodName>&e;</methodName></methodCall>"));
        assertThrows(IOException.class, () -> XmlRpcCodec.parseCall("not xml"));
        assertThrows(IOException.class, () -> XmlRpcCodec.parseCall("<other/>"));
    }

    @Test
    void writesAResponseWithStructs() {
        String xml = XmlRpcCodec.response(List.of(Map.of("id", "1", "score", 0.5f, "rank", 0, "ok", true)));
        assertTrue(xml.contains("<array><data><value><struct>"), xml);
        assertTrue(xml.contains("<member><name>id</name><value><string>1</string></value></member>"), xml);
        assertTrue(xml.contains("<name>score</name><value><double>0.5</double>"), xml);
        assertTrue(xml.contains("<name>rank</name><value><int>0</int>"), xml);
        assertTrue(xml.contains("<boolean>1</boolean>"), xml);
    }

    @Test
    void escapesText() {
        String xml = XmlRpcCodec.response("a<b>&\"c\u0001");
        assertTrue(xml.contains("<string>a&lt;b&gt;&amp;&quot;c</string>"), xml);
    }

    @Test
    void writesAFault() {
        String xml = XmlRpcCodec.fault(100, "Could not parse query");
        assertTrue(xml.contains("<fault>"), xml);
        assertTrue(xml.contains("<name>faultCode</name><value><int>100</int>"), xml);
        assertTrue(xml.contains("<name>faultString</name><value><string>Could not parse query</string>"), xml);
    }
}
