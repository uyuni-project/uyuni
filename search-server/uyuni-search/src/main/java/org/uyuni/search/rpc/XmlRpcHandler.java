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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.uyuni.search.Hit;
import org.uyuni.search.SearchApi;
import org.uyuni.search.SearchException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps the XML-RPC methods {@code index.search}, {@code db.search} and {@code admin.updateIndex} to the
 * {@link SearchApi}. Knows nothing about HTTP.
 */
public class XmlRpcHandler {

    /** Fault code for calls that are not understood. */
    static final int FAULT_BAD_CALL = 1;

    private static final Logger LOG = LogManager.getLogger(XmlRpcHandler.class);

    private final SearchApi api;

    /**
     * @param apiIn the search API
     */
    public XmlRpcHandler(SearchApi apiIn) {
        this.api = apiIn;
    }

    /**
     * @param call the method call
     * @return the XML of the response, a fault response if the call failed
     */
    public String handle(XmlRpcCodec.MethodCall call) {
        try {
            return switch (call.method()) {
                case "index.search" -> XmlRpcCodec.response(toStructs(api.search(sessionId(call, 0),
                        string(call, 1), string(call, 2), fineGrained(call))));
                case "db.search" -> XmlRpcCodec.response(toStructs(api.databaseSearch(sessionId(call, 0),
                        string(call, 2))));
                case "admin.updateIndex" -> XmlRpcCodec.response(api.updateIndex(string(call, 0)));
                default -> XmlRpcCodec.fault(FAULT_BAD_CALL, "Unknown method: " + call.method());
            };
        }
        catch (SearchException e) {
            if (e.getKind() == SearchException.Kind.QUERY) {
                LOG.warn("{} rejected: {}", call.method(), e.getMessage());
            }
            else {
                LOG.error("{} failed: {}", call.method(), e.getMessage(), e);
            }
            return XmlRpcCodec.fault(e.getKind().code(), e.getMessage());
        }
        catch (IllegalArgumentException e) {
            return XmlRpcCodec.fault(FAULT_BAD_CALL, e.getMessage());
        }
        catch (RuntimeException e) {
            LOG.error("{} failed", call.method(), e);
            return XmlRpcCodec.fault(SearchException.Kind.INDEX.code(), String.valueOf(e.getMessage()));
        }
    }

    /** The session id is a string to avoid the int overflow of XML-RPC, old clients may send a number. */
    private static long sessionId(XmlRpcCodec.MethodCall call, int position) {
        Object value = param(call, position);
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(value.toString().trim());
        }
        catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid session id: " + value);
        }
    }

    private static String string(XmlRpcCodec.MethodCall call, int position) {
        return String.valueOf(param(call, position));
    }

    /** Optional trailing parameters: the language of the legacy overloads is ignored, a boolean is fineGrained. */
    private static boolean fineGrained(XmlRpcCodec.MethodCall call) {
        for (int i = 3; i < call.params().size(); i++) {
            if (call.params().get(i) instanceof Boolean fine) {
                return fine;
            }
        }
        return false;
    }

    private static Object param(XmlRpcCodec.MethodCall call, int position) {
        if (position >= call.params().size()) {
            throw new IllegalArgumentException(call.method() + " needs at least " + (position + 1) + " parameters");
        }
        return call.params().get(position);
    }

    private static List<Map<String, Object>> toStructs(List<Hit> hits) {
        List<Map<String, Object>> structs = new ArrayList<>(hits.size());
        for (Hit hit : hits) {
            Map<String, Object> struct = new LinkedHashMap<>();
            struct.put("rank", hit.getRank());
            struct.put("id", hit.getId());
            struct.put("name", hit.getName());
            struct.put("uuid", hit.getUuid());
            struct.put("score", hit.getScore());
            struct.put("matchingField", hit.getMatchingField());
            struct.put("matchingFieldValue", hit.getMatchingFieldValue());
            struct.putAll(hit.getExtras());
            structs.add(struct);
        }
        return structs;
    }
}
