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

package com.redhat.rhn.frontend.xmlrpc.recurringaction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.recurringactions.RecurringAction;
import com.redhat.rhn.domain.recurringactions.RecurringActionFactory;
import com.redhat.rhn.domain.recurringactions.type.RecurringActionType;
import com.redhat.rhn.domain.recurringactions.type.RecurringChainTemplate;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.xmlrpc.EntityNotExistsFaultException;
import com.redhat.rhn.frontend.xmlrpc.InvalidArgsException;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateManager;
import com.redhat.rhn.manager.action.chaintemplate.HighstatePayload;
import com.redhat.rhn.manager.action.chaintemplate.RebootPayload;
import com.redhat.rhn.manager.recurringactions.RecurringActionManager;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.testing.JMockBaseTestCaseWithUser;
import com.redhat.rhn.testing.ServerGroupTestUtils;

import org.jmock.Expectations;
import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Test for {@link RecurringChainTemplateHandler}
 */
public class RecurringChainTemplateHandlerTest extends JMockBaseTestCaseWithUser {

    private static final String TEST_CRON_EXPR = "0 * * * * ?";

    private final RecurringChainTemplateHandler handler = new RecurringChainTemplateHandler();
    private final ActionChainTemplateManager templateManager = new ActionChainTemplateManager();
    private ActionChainTemplate template;

    {
        context().setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
    }

    @BeforeEach
    public void setUp() throws Exception {
        user.addPermanentRole(RoleFactory.ORG_ADMIN);
        TaskomaticApi taskomaticMock = context().mock(TaskomaticApi.class);
        RecurringActionManager.setTaskomaticApi(taskomaticMock);
        context().checking(new Expectations() { {
            allowing(taskomaticMock).scheduleRecurringAction(with(any(RecurringAction.class)), with(any(User.class)));
            allowing(taskomaticMock).unscheduleRecurringAction(with(any(RecurringAction.class)),
                    with(any(User.class)));
        } });
        template = templateManager.create(user, "patch template", List.of(new RebootPayload()));
    }

    @Test
    public void testCreateForMinionGroupAndOrg() {
        long minionId = MinionServerFactoryTest.createTestMinionServer(user).getId();
        long groupId = ServerGroupTestUtils.createManaged(user).getId();
        Map<String, Long> targets = Map.of(
                "minion", minionId,
                "group", groupId,
                "org", user.getOrg().getId());

        targets.forEach((entityType, entityId) -> {
            int actionId = handler.create(user, props(entityType, entityId, "run on " + entityType));

            RecurringAction action = RecurringActionFactory.lookupById(actionId).orElseThrow();
            assertEquals(RecurringActionType.ActionType.CHAIN_TEMPLATE, action.getActionType());
            assertEquals(entityId, action.getEntityId());
            assertEquals(template.getId(),
                    ((RecurringChainTemplate) action.getRecurringActionType()).getTemplate().getId());
        });
        assertEquals(3, RecurringActionFactory.listActionsForChainTemplate(template).size());
    }

    @Test
    public void testCreateNeedsAnExistingTemplate() {
        Map<String, Object> noTemplate = props("org", user.getOrg().getId(), "no template");
        noTemplate.remove("template_id");
        assertThrows(InvalidArgsException.class, () -> handler.create(user, noTemplate));

        Map<String, Object> unknownTemplate = props("org", user.getOrg().getId(), "unknown template");
        unknownTemplate.put("template_id", -1);
        assertThrows(EntityNotExistsFaultException.class, () -> handler.create(user, unknownTemplate));
    }

    @Test
    public void testCreateRejectsTestMode() {
        Map<String, Object> withTest = props("org", user.getOrg().getId(), "test mode");
        withTest.put("test", true);

        assertThrows(InvalidArgsException.class, () -> handler.create(user, withTest));
    }

    @Test
    public void testUpdateChangesTemplateAndProperties() {
        int actionId = handler.create(user, props("org", user.getOrg().getId(), "weekly"));
        ActionChainTemplate other = templateManager.create(user, "other template", List.of(new HighstatePayload()));

        handler.update(user, Map.of("id", actionId, "template_id", other.getId().intValue(), "name", "daily",
                "active", false));

        RecurringAction action = RecurringActionFactory.lookupById(actionId).orElseThrow();
        assertEquals("daily", action.getName());
        assertFalse(action.isActive());
        assertEquals(other.getId(),
                ((RecurringChainTemplate) action.getRecurringActionType()).getTemplate().getId());
    }

    @Test
    public void testUpdateRefusesOtherActionTypes() {
        int highstateId = new RecurringHighstateHandler().create(user, Map.of(
                "entity_type", "org",
                "entity_id", user.getOrg().getId().intValue(),
                "name", "highstate",
                "cron_expr", TEST_CRON_EXPR));

        assertThrows(InvalidArgsException.class,
                () -> handler.update(user, Map.of("id", highstateId, "name", "renamed")));
    }

    @Test
    public void testTemplateCanBeDeletedAfterTheRecurringActionIsDeleted() throws Exception {
        int actionId = handler.create(user, props("org", user.getOrg().getId(), "weekly"));

        assertThrows(IllegalStateException.class,
                () -> templateManager.delete(user, template, template.getVersion()));

        RecurringActionManager.deleteAndUnschedule(RecurringActionFactory.lookupById(actionId).orElseThrow(), user);
        templateManager.delete(user, template, template.getVersion());
        assertTrue(RecurringActionFactory.listActionsForChainTemplate(template).isEmpty());
    }

    private Map<String, Object> props(String entityType, long entityId, String name) {
        Map<String, Object> props = new HashMap<>();
        props.put("entity_type", entityType);
        props.put("entity_id", Math.toIntExact(entityId));
        props.put("template_id", template.getId().intValue());
        props.put("name", name);
        props.put("cron_expr", TEST_CRON_EXPR);
        return props;
    }
}
