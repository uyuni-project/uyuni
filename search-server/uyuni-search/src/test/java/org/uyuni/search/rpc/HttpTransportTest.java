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
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.uyuni.search.Hit;
import org.uyuni.search.SearchApi;
import org.uyuni.search.SearchException;
import org.uyuni.search.SearchException.Kind;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

class HttpTransportTest {

    /** Records the calls and answers with canned data. */
    private static final class FakeApi implements SearchApi {
        private final List<String> calls = new ArrayList<>();

        @Override
        public List<Hit> search(long sessionId, String indexName, String query, boolean fineGrained)
                throws SearchException {
            calls.add("search " + sessionId + " " + indexName + " " + query + " " + fineGrained);
            if (query.contains("broken")) {
                throw new SearchException(Kind.QUERY, "Could not parse query: '" + query + "'");
            }
            if ("slow".equals(indexName)) {
                throw new SearchException(Kind.DATABASE, "db is down");
            }
            Hit hit = new Hit("42", "kernel");
            hit.setRank(0);
            hit.setScore(1.0f);
            hit.setMatchingField("name");
            hit.setMatchingFieldValue("kernel");
            hit.getExtras().put("serverId", "7");
            return List.of(hit);
        }

        @Override
        public List<Hit> databaseSearch(long sessionId, String query) {
            calls.add("db " + sessionId + " " + query);
            return List.of(new Hit("5", ""));
        }

        @Override
        public boolean updateIndex(String taskName) {
            calls.add("update " + taskName);
            return "packages".equals(taskName);
        }
    }

    private FakeApi api;
    private HttpTransport transport;
    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach
    void setUp() throws IOException {
        api = new FakeApi();
        transport = new HttpTransport(InetAddress.getLoopbackAddress(), 0, new XmlRpcHandler(api), () -> "{}");
        transport.start();
    }

    @AfterEach
    void tearDown() {
        transport.close();
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + transport.getPort() + path))
                .header("Content-Type", "text/xml").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String call(String method, String... stringParams) {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\"?><methodCall><methodName>")
                .append(method).append("</methodName><params>");
        for (String param : stringParams) {
            if ("true".equals(param) || "false".equals(param)) {
                xml.append("<param><value><boolean>").append("true".equals(param) ? 1 : 0)
                   .append("</boolean></value></param>");
            }
            else {
                xml.append("<param><value><string>").append(param).append("</string></value></param>");
            }
        }
        return xml.append("</params></methodCall>").toString();
    }

    @Test
    void searchWithAStringSessionIdLargerThanTwoToThe31() throws Exception {
        HttpResponse<String> response = post("/RPC2",
                call("index.search", "9876543210123", "package", "name:(kernel)", "true"));
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("text/xml"));
        assertEquals(List.of("search 9876543210123 package name:(kernel) true"), api.calls);
        String body = response.body();
        assertTrue(body.contains("<name>id</name><value><string>42</string>"), body);
        assertTrue(body.contains("<name>name</name><value><string>kernel</string>"), body);
        assertTrue(body.contains("<name>matchingField</name><value><string>name</string>"), body);
        assertTrue(body.contains("<name>serverId</name><value><string>7</string>"), body);
    }

    @Test
    void theLegacyFormWithoutFineGrainedStillWorks() throws Exception {
        post("/RPC2", call("index.search", "5", "errata", "name:(a)"));
        assertEquals(List.of("search 5 errata name:(a) false"), api.calls);
    }

    @Test
    void dbSearchAndUpdateIndex() throws Exception {
        assertTrue(post("/RPC2", call("db.search", "5", "errata", "listErrataByCVE:(%cve-2020%)")).body()
                .contains("<string>5</string>"));
        assertTrue(post("/RPC2", call("admin.updateIndex", "packages")).body().contains("<boolean>1</boolean>"));
        assertTrue(post("/RPC2", call("admin.updateIndex", "package")).body().contains("<boolean>0</boolean>"));
    }

    @Test
    void errorsAreFaultsWithTheOldCodes() throws Exception {
        String query = post("/RPC2", call("index.search", "1", "package", "broken", "false")).body();
        assertTrue(query.contains("<name>faultCode</name><value><int>100</int>"), query);
        String db = post("/RPC2", call("index.search", "1", "slow", "x", "false")).body();
        assertTrue(db.contains("<name>faultCode</name><value><int>300</int>"), db);
    }

    @Test
    void badCallsAreFaultsNotServerErrors() throws Exception {
        assertEquals(200, post("/RPC2", "garbage").statusCode());
        assertTrue(post("/RPC2", "garbage").body().contains("<fault>"));
        assertTrue(post("/RPC2", call("no.such")).body().contains("<fault>"));
        assertTrue(post("/RPC2", call("index.search", "notanumber", "package", "x")).body().contains("<fault>"));
    }

    @Test
    void otherPathsAre404WithAnEscapedHtmlPage() throws Exception {
        HttpResponse<String> response = post("/elsewhere%3Cscript%3E", "x");
        assertEquals(404, response.statusCode());
        assertTrue(response.body().contains("not found"));
        assertTrue(!response.body().contains("<script>"), response.body());
    }

    @Test
    void healthzIsAvailable() throws Exception {
        HttpResponse<String> response = client.send(HttpRequest
                .newBuilder(URI.create("http://127.0.0.1:" + transport.getPort() + "/healthz")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
    }
}
