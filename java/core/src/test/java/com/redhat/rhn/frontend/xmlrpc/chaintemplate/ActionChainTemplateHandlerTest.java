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
package com.redhat.rhn.frontend.xmlrpc.chaintemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.action.ActionChainFactory;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.server.ManagedServerGroup;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.frontend.xmlrpc.BaseHandlerTestCase;
import com.redhat.rhn.frontend.xmlrpc.EntityExistsFaultException;
import com.redhat.rhn.frontend.xmlrpc.EntityNotExistsFaultException;
import com.redhat.rhn.frontend.xmlrpc.InvalidArgsException;
import com.redhat.rhn.frontend.xmlrpc.InvalidParameterException;
import com.redhat.rhn.frontend.xmlrpc.PermissionCheckFailureException;
import com.redhat.rhn.frontend.xmlrpc.serializer.ActionChainTemplateSerializer;
import com.redhat.rhn.manager.action.ActionChainManager;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.testing.ServerGroupTestUtils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Tests for {@link ActionChainTemplateHandler}.
 */
public class ActionChainTemplateHandlerTest extends BaseHandlerTestCase {

    private final ActionChainTemplateHandler handler = new ActionChainTemplateHandler();
    private MinionServer minion;

    @BeforeEach
    public void setUpTest() throws Exception {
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
        minion = MinionServerFactoryTest.createTestMinionServer(admin);
        SystemManager.giveCapability(minion.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);
    }

    @Test
    public void testCreateGetAndRun() {
        ManagedServerGroup group = ServerGroupTestUtils.createManaged(admin);
        List<Map<String, Object>> steps = allStepTypes();

        int id = handler.create(admin, "my template", steps, List.of(minion.getId().intValue()),
                List.of(group.getId().intValue()));
        HibernateFactory.getSession().flush();

        ActionChainTemplate template = handler.getDetails(admin, id);
        assertEquals("my template", template.getLabel());
        assertEquals(List.of(template), handler.listTemplates(admin));
        Map<String, Object> serialized = serialize(template);
        assertEquals(steps, serialized.get("steps"));
        assertEquals(List.of(minion.getId()), serialized.get("system_ids"));
        assertEquals(List.of(group.getId()), serialized.get("group_ids"));
        assertEquals(admin.getLogin(), serialized.get("creator"));

        Map<String, Object> result = handler.run(admin, id, new Date());

        assertTrue(result.containsKey("action_chain_id"));
        assertEquals(List.of(minion.getId()), result.get("scheduled_system_ids"));
        assertEquals(List.of(), result.get("skipped_systems"));
    }

    @Test
    public void testRunOnSystems() {
        MinionServer other = MinionServerFactoryTest.createTestMinionServer(admin);
        int id = handler.create(admin, "my template", List.of(Map.of("type", "reboot")),
                List.of(minion.getId().intValue()), List.of());

        Map<String, Object> result = handler.runOnSystems(admin, id, new Date(), List.of(other.getId().intValue()));

        assertEquals(List.of(other.getId()), result.get("scheduled_system_ids"));
    }

    @Test
    public void testUpdateAndDelete() {
        int id = handler.create(admin, "my template", List.of(Map.of("type", "reboot")), List.of(), List.of());
        HibernateFactory.getSession().flush();
        int version = (int) handler.getDetails(admin, id).getVersion();

        handler.update(admin, id, version, "renamed", List.of(Map.of("type", "highstate")),
                List.of(minion.getId().intValue()), List.of());
        HibernateFactory.getSession().flush();

        assertEquals("renamed", handler.getDetails(admin, id).getLabel());
        assertThrows(InvalidParameterException.class, () -> handler.delete(admin, id, version));
        handler.delete(admin, id, (int) handler.getDetails(admin, id).getVersion());
        assertThrows(EntityNotExistsFaultException.class, () -> handler.getDetails(admin, id));
    }

    @Test
    public void testErrors() {
        List<Map<String, Object>> reboot = List.of(Map.of("type", "reboot"));
        handler.create(admin, "taken", reboot, List.of(), List.of());

        assertThrows(EntityExistsFaultException.class, () -> handler.create(admin, "taken", reboot, List.of(),
                List.of()));
        assertThrows(EntityNotExistsFaultException.class, () -> handler.getDetails(admin, -1));
        assertThrows(InvalidArgsException.class, () -> handler.create(admin, "unknown type",
                List.of(Map.of("type", "unknown")), List.of(), List.of()));
        assertThrows(InvalidArgsException.class, () -> handler.create(admin, "no states",
                List.of(Map.of("type", "apply_states")), List.of(), List.of()));
        assertThrows(InvalidArgsException.class, () -> handler.create(admin, "bad timeout",
                List.of(Map.of("type", "script", "label", "l", "script", "#!/bin/sh", "username", "root",
                        "groupname", "root", "timeout", "ten")), List.of(), List.of()));
        assertThrows(PermissionCheckFailureException.class, () -> handler.create(regular, "no access", reboot,
                List.of(minion.getId().intValue()), List.of()));
    }

    private static List<Map<String, Object>> allStepTypes() {
        Map<String, Object> applyStates = new HashMap<>();
        applyStates.put("type", "apply_states");
        applyStates.put("states", List.of("mystate"));
        applyStates.put("pillar", Map.of("key", "value"));
        applyStates.put("transactional_update", false);
        Map<String, Object> script = new HashMap<>();
        script.put("type", "script");
        script.put("label", "my script");
        script.put("script", "#!/bin/sh\necho hello");
        script.put("username", "root");
        script.put("groupname", "root");
        script.put("timeout", 60L);
        script.put("transactional_update", false);
        Map<String, Object> packages = new HashMap<>();
        packages.put("type", "packages");
        packages.put("mode", "installed");
        packages.put("packages", List.of(Map.of("name", "mypackage", "arch", "x86_64", "version", "1.0",
                "release", "1")));
        return List.of(applyStates, Map.of("type", "highstate"), script, packages, Map.of("type", "reboot"));
    }

    private static Map<String, Object> serialize(ActionChainTemplate template) {
        Map<String, Object> result = new HashMap<>();
        new ActionChainTemplateSerializer().serialize(template).forEach(result::put);
        return result;
    }
}
