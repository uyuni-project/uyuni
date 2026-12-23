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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * HTTP/1.1 {@code POST /RPC2} with an XML-RPC body. Any other path is a 404 with a small HTML page, except
 * {@code GET /healthz}. There is no authentication, the trust boundary is the loopback interface.
 */
public class HttpTransport implements AutoCloseable {

    private static final Logger LOG = LogManager.getLogger(HttpTransport.class);
    private static final int MAX_REQUEST_BYTES = 1 << 20;
    private static final int WORKER_THREADS = 16;
    private static final int BACKLOG = 64;
    private static final int STOP_DELAY_SECONDS = 5;

    private final HttpServer server;
    private final XmlRpcHandler handler;
    private final Supplier<String> health;

    /**
     * @param address the listen address
     * @param port the listen port
     * @param handlerIn translates XML-RPC calls
     * @param healthIn supplies the body of {@code /healthz}
     * @throws IOException if the port cannot be bound
     */
    public HttpTransport(InetAddress address, int port, XmlRpcHandler handlerIn, Supplier<String> healthIn)
            throws IOException {
        this.handler = handlerIn;
        this.health = healthIn;
        this.server = HttpServer.create(new InetSocketAddress(address, port), BACKLOG);
        this.server.setExecutor(Executors.newFixedThreadPool(WORKER_THREADS));
        this.server.createContext("/", this::handle);
    }

    /** Starts accepting requests. */
    public void start() {
        server.start();
        LOG.info("Listening on {}", server.getAddress());
    }

    /** @return the port actually bound, useful if configured as 0 */
    public int getPort() {
        return server.getAddress().getPort();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/RPC2")) {
                rpc(exchange);
            }
            else if ("/healthz".equals(path) && "GET".equals(exchange.getRequestMethod())) {
                respond(exchange, 200, "application/json", health.get());
            }
            else {
                LOG.info("Invalid request from {} to {}", exchange.getRemoteAddress(), path);
                String escaped = path.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                        .replace("\"", "&quot;");
                respond(exchange, 404, "text/html", "<html><body><title>Page not found</title>" +
                        "<b>" + escaped + " not found</b></body></html>\n");
            }
        }
    }

    private void rpc(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) {
            respond(exchange, 405, "text/plain", "POST required\n");
            return;
        }
        byte[] body;
        try (InputStream in = exchange.getRequestBody()) {
            body = in.readNBytes(MAX_REQUEST_BYTES + 1);
        }
        if (body.length > MAX_REQUEST_BYTES) {
            respond(exchange, 413, "text/plain", "Request too large\n");
            return;
        }
        String response;
        try {
            response = handler.handle(XmlRpcCodec.parseCall(new java.io.ByteArrayInputStream(body)));
        }
        catch (IOException e) {
            response = XmlRpcCodec.fault(XmlRpcHandler.FAULT_BAD_CALL, "Invalid request: " + e.getMessage());
        }
        respond(exchange, 200, "text/xml", response);
    }

    private static void respond(HttpExchange exchange, int status, String contentType, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType + "; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    @Override
    public void close() {
        server.stop(STOP_DELAY_SECONDS);
        ((java.util.concurrent.ExecutorService) server.getExecutor()).shutdown();
    }
}
