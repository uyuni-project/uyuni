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
package com.redhat.rhn.frontend.xmlrpc.serializer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.manager.audit.SystemCVEResult;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.persistence.Tuple;


public class SystemCVEResultSerializerTest {

    private final SystemCVEResultSerializer serializer = new SystemCVEResultSerializer();

    private static SystemCVEResult createResult(List<SystemCVEResult.Errata> errata) {
        Map<String, Object> columns = Map.of(
                "id", 42L,
                "cve_name", "CVE-2099-0001",
                "status", "AFFECTED_FULL_PATCH_APPLICABLE",
                "severity", "CRITICAL");
        Tuple tuple = (Tuple) Proxy.newProxyInstance(Tuple.class.getClassLoader(), new Class<?>[] {Tuple.class},
                (proxy, method, args) -> columns.get((String) args[0]));
        SystemCVEResult result = new SystemCVEResult(tuple);
        result.setErrata(errata);
        return result;
    }

    @Test
    public void testErrataArePlainMaps() {
        SystemCVEResult result = createResult(List.of(new SystemCVEResult.Errata(7, "SUSE-2099-1", "sles-updates",
                true)));

        Map<String, Object> properties = new HashMap<>();
        serializer.serialize(result).forEach(properties::put);

        List<?> errata = assertInstanceOf(List.class, properties.get("errata"));
        assertEquals(1, errata.size());
        Map<?, ?> patch = assertInstanceOf(Map.class, errata.get(0));
        assertEquals(Map.of("id", 7L, "advisory", "SUSE-2099-1", "channel_label", "sles-updates", "assigned", true),
                patch);
    }

    @Test
    public void testJsonErrataHaveNoPropertiesWrapper() {
        SystemCVEResult result = createResult(List.of(new SystemCVEResult.Errata(7, "SUSE-2099-1", "sles-updates",
                false)));
        Gson gson = new GsonBuilder().registerTypeAdapter(SystemCVEResult.class, serializer).create();

        JsonObject json = gson.toJsonTree(result).getAsJsonObject();

        assertEquals("AFFECTED_FULL_PATCH_APPLICABLE", json.get("patch_status").getAsString());
        JsonArray errata = json.getAsJsonArray("errata");
        assertEquals(1, errata.size());
        JsonObject patch = errata.get(0).getAsJsonObject();
        assertFalse(patch.has("properties"));
        assertEquals(7, patch.get("id").getAsLong());
        assertEquals("SUSE-2099-1", patch.get("advisory").getAsString());
        assertEquals("sles-updates", patch.get("channel_label").getAsString());
        assertFalse(patch.get("assigned").getAsBoolean());
    }

    @Test
    public void testNoErrata() {
        Gson gson = new GsonBuilder().registerTypeAdapter(SystemCVEResult.class, serializer).create();

        JsonObject json = gson.toJsonTree(createResult(List.of())).getAsJsonObject();

        assertTrue(json.getAsJsonArray("errata").isEmpty());
    }
}
