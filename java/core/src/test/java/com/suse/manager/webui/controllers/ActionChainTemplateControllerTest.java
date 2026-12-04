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
package com.suse.manager.webui.controllers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.action.ActionChainFactory;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplateFactory;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.manager.action.ActionChainManager;
import com.redhat.rhn.taskomatic.TaskomaticApi;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

/**
 * Tests for {@link ActionChainTemplateController}.
 */
public class ActionChainTemplateControllerTest extends BaseControllerTestCase {

    private static final String BASE = "/manager/api/schedule/action-chain-templates";

    private MinionServer minion;

    @BeforeEach
    public void setUpTest() {
        TaskomaticApi taskomatic = new TaskomaticApi() {
            @Override
            public void scheduleActionChainExecution(ActionChain actionchain) {
                // not called in tests
            }

            @Override
            public void scheduleActionExecution(Action action) {
                // not called in tests
            }
        };
        ActionChainFactory.setTaskomaticApi(taskomatic);
        ActionChainManager.setTaskomaticApi(taskomatic);
        minion = MinionServerFactoryTest.createTestMinionServer(user);
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private JsonObject save(String body) throws Exception {
        return parse(ActionChainTemplateController.save(getPostRequestWithCsrfAndBody(BASE + "/save", body),
                response, user));
    }

    @Test
    public void testSaveListRunAndDelete() throws Exception {
        JsonObject created = save("""
                {"label": "my template", "steps": [{"type": "highstate"}, {"type": "reboot"}]}
                """);
        assertTrue(created.get("success").getAsBoolean(), created.toString());
        long id = created.getAsJsonObject("data").get("id").getAsLong();
        long version = created.getAsJsonObject("data").get("version").getAsLong();

        JsonObject updated = save("""
                {"id": %d, "version": %d, "label": "renamed", "steps": [{"type": "reboot"}]}
                """.formatted(id, version));
        assertTrue(updated.get("success").getAsBoolean(), updated.toString());

        JsonObject list = parse(ActionChainTemplateController.list(getRequestWithCsrf(BASE), response, user));
        JsonObject listed = list.getAsJsonArray("data").get(0).getAsJsonObject();
        assertEquals("renamed", listed.get("label").getAsString());
        assertEquals(1, listed.getAsJsonArray("steps").size());
        // the web UI parses the modification time as ISO 8601
        if (listed.has("modified")) {
            Instant.parse(listed.get("modified").getAsString());
        }

        JsonObject run = parse(ActionChainTemplateController.run(getPostRequestWithCsrfAndBody(BASE + "/:id/run",
                "{\"earliest\": \"2026-11-30T10:00:00Z\", \"systemIds\": [" + minion.getId() + "]}", id),
                response, user));
        assertTrue(run.get("success").getAsBoolean(), run.toString());
        assertTrue(run.getAsJsonObject("data").has("actionChainId"));
        assertEquals(1, run.getAsJsonObject("data").get("scheduledSystems").getAsInt());

        long newVersion = listed.get("version").getAsLong();
        // the delete is a separate request with a new session, in which the run chain is not loaded
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();
        JsonObject deleted = parse(ActionChainTemplateController.delete(getPostRequestWithCsrfAndBody(
                BASE + "/:id/delete", "{\"version\": " + newVersion + "}", id), response, user));
        assertTrue(deleted.get("success").getAsBoolean(), deleted.toString());
        HibernateFactory.getSession().flush();
        assertTrue(ActionChainTemplateFactory.lookupById(user.getOrg(), id).isEmpty());
    }

    @Test
    public void testErrorsAreReportedWithStatus() throws Exception {
        save("{\"label\": \"taken\", \"steps\": [{\"type\": \"reboot\"}]}");

        JsonObject duplicate = save("{\"label\": \"taken\", \"steps\": [{\"type\": \"reboot\"}]}");
        assertFalse(duplicate.get("success").getAsBoolean());
        assertEquals(400, response.status());

        JsonObject invalid = save("{\"label\": \"invalid\", \"steps\": [{\"type\": \"apply_states\"}]}");
        assertFalse(invalid.get("success").getAsBoolean());
        assertEquals(400, response.status());

        long templateId = ActionChainTemplateFactory.lookupByLabel(user.getOrg(), "taken").orElseThrow().getId();
        JsonObject staleVersion = save("{\"id\": " + templateId +
                ", \"version\": 99, \"label\": \"taken\", \"steps\": []}");
        assertFalse(staleVersion.get("success").getAsBoolean());
        assertEquals(400, response.status());

        JsonObject noTargets = parse(ActionChainTemplateController.run(getPostRequestWithCsrfAndBody(
                BASE + "/:id/run", "{\"earliest\": \"2026-11-30T10:00:00Z\"}", templateId), response, user));
        assertFalse(noTargets.get("success").getAsBoolean());
        assertEquals(400, response.status());

        JsonObject staleRun = parse(ActionChainTemplateController.run(getPostRequestWithCsrfAndBody(
                BASE + "/:id/run", "{\"earliest\": \"2026-11-30T10:00:00Z\", \"version\": 99, " +
                "\"systemIds\": [" + minion.getId() + "]}", templateId), response, user));
        assertFalse(staleRun.get("success").getAsBoolean());
        assertEquals(400, response.status());

        JsonObject notFound = parse(ActionChainTemplateController.run(getPostRequestWithCsrfAndBody(
                BASE + "/:id/run", "{\"earliest\": \"2026-11-30T10:00:00Z\"}", -1), response, user));
        assertFalse(notFound.get("success").getAsBoolean());
        assertEquals(404, response.status());

        JsonObject missingDate = parse(ActionChainTemplateController.run(getPostRequestWithCsrfAndBody(
                BASE + "/:id/run", "{}", -1), response, user));
        assertFalse(missingDate.get("success").getAsBoolean());
        assertEquals(400, response.status());
    }

    @Test
    public void testTargets() {
        JsonObject targets = parse(ActionChainTemplateController.targets(getRequestWithCsrf(BASE + "/targets"),
                response, user));
        assertTrue(targets.getAsJsonObject("data").getAsJsonArray("systems").toString()
                .contains("\"id\":" + minion.getId()));
    }
}
