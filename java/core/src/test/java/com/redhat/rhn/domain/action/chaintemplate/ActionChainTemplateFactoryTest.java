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
package com.redhat.rhn.domain.action.chaintemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.server.ManagedServerGroup;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.domain.user.UserFactory;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.ServerGroupTestUtils;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tests for {@link ActionChainTemplateFactory}.
 */
public class ActionChainTemplateFactoryTest extends BaseTestCaseWithUser {

    @Test
    public void testSaveAndLookup() throws Exception {
        Server server = ServerFactoryTest.createTestServer(user);
        ManagedServerGroup group = ServerGroupTestUtils.createManaged(user);
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), "my-template", user);
        template.replaceSteps(List.of(
                new ActionChainTemplateStep("states.apply", Map.of("mods", List.of("mystate"),
                        "pillar", Map.of("key", "value"))),
                new ActionChainTemplateStep("reboot.reboot", Map.of())));
        template.replaceTargets(Set.of(ActionChainTemplateTarget.forServer(server),
                ActionChainTemplateTarget.forGroup(group)));
        ActionChainTemplateFactory.save(template);
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();

        ActionChainTemplate loaded = ActionChainTemplateFactory.lookupByLabel(user.getOrg(), "my-template")
                .orElseThrow();
        assertEquals(template.getId(), loaded.getId());
        assertEquals(user.getId(), loaded.getCreator().getId());
        assertEquals(user.getId(), loaded.getModifiedBy().getId());
        assertEquals(List.of("states.apply", "reboot.reboot"),
                loaded.getSteps().stream().map(ActionChainTemplateStep::getStepType).toList());
        assertEquals(List.of(0, 1), loaded.getSteps().stream().map(ActionChainTemplateStep::getSortOrder).toList());
        Map<String, Object> payload = loaded.getSteps().get(0).getPayload();
        assertEquals(List.of("mystate"), payload.get("mods"));
        assertEquals(Map.of("key", "value"), payload.get("pillar"));
        assertEquals(2, loaded.getTargets().size());
        assertTrue(loaded.getTargets().stream().anyMatch(t -> server.equals(t.getServer())));
        assertTrue(loaded.getTargets().stream().anyMatch(t -> group.equals(t.getGroup())));

        assertEquals(loaded, ActionChainTemplateFactory.lookupById(user.getOrg(), loaded.getId()).orElseThrow());
        assertEquals(List.of(loaded), ActionChainTemplateFactory.listByOrg(user.getOrg()));
    }

    @Test
    public void testLookupIsRestrictedToOrg() {
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), "my-template", user);
        ActionChainTemplateFactory.save(template);
        Org otherOrg = UserTestUtils.createOrg("other-org" + TestUtils.randomString());

        assertTrue(ActionChainTemplateFactory.lookupById(otherOrg, template.getId()).isEmpty());
        assertTrue(ActionChainTemplateFactory.lookupByLabel(otherOrg, "my-template").isEmpty());
        assertTrue(ActionChainTemplateFactory.listByOrg(otherOrg).isEmpty());
    }

    @Test
    public void testLabelIsUniquePerOrg() {
        ActionChainTemplateFactory.save(new ActionChainTemplate(user.getOrg(), "my-template", user));
        HibernateFactory.getSession().flush();
        ActionChainTemplate duplicate = new ActionChainTemplate(user.getOrg(), "my-template", user);

        assertThrows(ConstraintViolationException.class, () -> ActionChainTemplateFactory.save(duplicate));
    }

    @Test
    public void testReplaceStepsReordersExistingSteps() {
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), "my-template", user);
        ActionChainTemplateStep first = new ActionChainTemplateStep("reboot.reboot", Map.of());
        ActionChainTemplateStep second = new ActionChainTemplateStep("states.apply", Map.of());
        template.replaceSteps(List.of(first, second));
        ActionChainTemplateFactory.save(template);
        HibernateFactory.getSession().flush();

        template.replaceSteps(List.of(second, first, new ActionChainTemplateStep("reboot.reboot", Map.of())));
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();

        ActionChainTemplate loaded = ActionChainTemplateFactory.lookupById(user.getOrg(), template.getId())
                .orElseThrow();
        assertEquals(List.of(second.getId(), first.getId()),
                loaded.getSteps().subList(0, 2).stream().map(ActionChainTemplateStep::getId).toList());
        assertEquals(3, loaded.getSteps().size());
    }

    @Test
    public void testReplaceTargetsKeepsUnchangedTargets() throws Exception {
        Server kept = ServerFactoryTest.createTestServer(user);
        Server removed = ServerFactoryTest.createTestServer(user);
        ManagedServerGroup added = ServerGroupTestUtils.createManaged(user);
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), "my-template", user);
        template.replaceTargets(Set.of(ActionChainTemplateTarget.forServer(kept),
                ActionChainTemplateTarget.forServer(removed)));
        ActionChainTemplateFactory.save(template);
        HibernateFactory.getSession().flush();
        Long keptTargetId = template.getTargets().stream().filter(t -> kept.equals(t.getServer())).findFirst()
                .orElseThrow().getId();

        template.replaceTargets(Set.of(ActionChainTemplateTarget.forServer(kept),
                ActionChainTemplateTarget.forGroup(added)));
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();

        ActionChainTemplate loaded = ActionChainTemplateFactory.lookupById(user.getOrg(), template.getId())
                .orElseThrow();
        assertEquals(2, loaded.getTargets().size());
        assertTrue(loaded.getTargets().stream().anyMatch(t -> keptTargetId.equals(t.getId())));
        assertTrue(loaded.getTargets().stream().anyMatch(t -> added.equals(t.getGroup())));
    }

    @Test
    public void testVersionIsIncrementedOnChange() {
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), "my-template", user);
        ActionChainTemplateFactory.save(template);
        HibernateFactory.getSession().flush();
        long version = template.getVersion();

        template.setLabel("renamed");
        HibernateFactory.getSession().flush();

        assertEquals(version + 1, template.getVersion());
    }

    @Test
    public void testDeleteRemovesStepsAndTargets() throws Exception {
        Server server = ServerFactoryTest.createTestServer(user);
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), "my-template", user);
        template.replaceSteps(List.of(new ActionChainTemplateStep("reboot.reboot", Map.of())));
        template.replaceTargets(Set.of(ActionChainTemplateTarget.forServer(server)));
        ActionChainTemplateFactory.save(template);
        HibernateFactory.getSession().flush();

        ActionChainTemplateFactory.delete(template);
        HibernateFactory.getSession().flush();

        assertTrue(ActionChainTemplateFactory.lookupById(user.getOrg(), template.getId()).isEmpty());
        assertEquals(0L, countRows("suseActionChainTemplateStep", template.getId()));
        assertEquals(0L, countRows("suseActionChainTemplateTarget", template.getId()));
    }

    @Test
    public void testTemplateSurvivesDeletionOfItsCreator() {
        User creator = UserTestUtils.createUser("creator" + TestUtils.randomString(), user.getOrg().getId());
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), "my-template", creator);
        ActionChainTemplateFactory.save(template);
        HibernateFactory.getSession().flush();

        UserFactory.deleteUser(creator.getId());
        HibernateFactory.getSession().clear();

        ActionChainTemplate loaded = ActionChainTemplateFactory.lookupById(user.getOrg(), template.getId())
                .orElseThrow();
        assertNull(loaded.getCreator());
        assertNull(loaded.getModifiedBy());
    }

    private long countRows(String table, long templateId) {
        return HibernateFactory.getSession()
                .createNativeQuery("SELECT COUNT(*) FROM " + table + " WHERE template_id = :id", Long.class)
                .setParameter("id", templateId)
                .getSingleResult();
    }
}
