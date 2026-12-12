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
package com.redhat.rhn.manager.action.chaintemplate;

import static com.redhat.rhn.domain.role.RoleFactory.ORG_ADMIN;
import static com.suse.manager.model.maintenance.MaintenanceSchedule.ScheduleType.SINGLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.common.hibernate.LookupException;
import com.redhat.rhn.common.security.PermissionException;
import com.redhat.rhn.common.util.FileUtils;
import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.action.ActionChainEntry;
import com.redhat.rhn.domain.action.ActionChainFactory;
import com.redhat.rhn.domain.action.ActionTypeEnum;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplateFactory;
import com.redhat.rhn.domain.server.ManagedServerGroup;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerConstants;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.domain.server.ServerHistoryEvent;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.EntityExistsException;
import com.redhat.rhn.manager.action.ActionChainManager;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateRunResult.SkipReason;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateRunResult.SkippedSystem;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.ServerGroupTestUtils;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import com.suse.manager.maintenance.MaintenanceManager;
import com.suse.manager.model.maintenance.MaintenanceCalendar;
import com.suse.manager.model.maintenance.MaintenanceSchedule;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.OptimisticLockException;

/**
 * Tests for {@link ActionChainTemplateManager}.
 */
public class ActionChainTemplateManagerTest extends BaseTestCaseWithUser {

    // inside and outside of a maintenance window of the test calendar
    private static final Date IN_WINDOW = Date.from(ZonedDateTime.parse("2020-07-27T09:00:00+02:00").toInstant());
    private static final Date OUTSIDE_WINDOW = Date.from(ZonedDateTime.parse("2020-07-27T11:00:00+02:00")
            .toInstant());

    private final ActionChainTemplateManager manager = new ActionChainTemplateManager();

    @BeforeEach
    public void setUpTest() {
        user.addPermanentRole(ORG_ADMIN);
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
    }

    @Test
    public void testRunCreatesAndSchedulesDispatchedChain() throws Exception {
        MinionServer explicit = MinionServerFactoryTest.createTestMinionServer(user);
        MinionServer member = MinionServerFactoryTest.createTestMinionServer(user);
        Server traditional = ServerFactoryTest.createTestServer(user, true,
                ServerConstants.getServerGroupTypeEnterpriseEntitled());
        for (Server server : List.of(explicit, member)) {
            SystemManager.giveCapability(server.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);
        }
        ManagedServerGroup group = ServerGroupTestUtils.createManaged(user);
        ServerFactory.addServerToGroup(member, group);
        ServerFactory.addServerToGroup(traditional, group);
        ServerFactory.addServerToGroup(explicit, group);
        ActionChainTemplate template = createTemplate(List.of(
                new ApplyStatesPayload(List.of("mystate"), Map.of(), false),
                new ScriptPayload("my script", "#!/bin/sh\necho hello", "root", "root", 60L, false),
                new RebootPayload()));

        ActionChainTemplateRunResult result = manager.run(user, template, Set.of(explicit.getId()),
                Set.of(group.getId()), new Date(), Optional.empty());

        ActionChain chain = result.chain().orElseThrow();
        assertTrue(chain.isDispatched());
        assertSame(template, chain.getTemplate());
        assertEquals(user, chain.getUser());
        assertEquals(Set.of(explicit, member), Set.copyOf(result.scheduledSystems()));
        assertEquals(List.of(new SkippedSystem(traditional, SkipReason.NOT_A_MINION)), result.skippedSystems());
        assertEquals(6, chain.getEntries().size());
        for (ActionChainEntry entry : chain.getEntries()) {
            ActionTypeEnum expected = List.of(ActionTypeEnum.TYPE_APPLY_STATES, ActionTypeEnum.TYPE_SCRIPT_RUN,
                    ActionTypeEnum.TYPE_REBOOT).get(entry.getSortOrder());
            assertTrue(expected.equalsType(entry.getAction().getActionType()));
            assertEquals(user, entry.getAction().getSchedulerUser());
            assertEquals(1, entry.getAction().getServerActions().size(), "the chain is scheduled");
        }
    }

    @Test
    public void testRunWithGroupTargets() throws Exception {
        MinionServer explicit = MinionServerFactoryTest.createTestMinionServer(user);
        MinionServer member = MinionServerFactoryTest.createTestMinionServer(user);
        Server traditional = ServerFactoryTest.createTestServer(user, true,
                ServerConstants.getServerGroupTypeEnterpriseEntitled());
        ManagedServerGroup group = ServerGroupTestUtils.createManaged(user);
        ServerFactory.addServerToGroup(member, group);
        ServerFactory.addServerToGroup(explicit, group);
        ServerFactory.addServerToGroup(traditional, group);
        ActionChainTemplate template = createTemplate(List.of(new HighstatePayload()));

        ActionChainTemplateRunResult result = manager.run(user, template, Set.of(explicit.getId()),
                Set.of(group.getId()), new Date(), Optional.empty());

        assertEquals(2, result.scheduledSystems().size());
        assertEquals(Set.of(explicit, member), Set.copyOf(result.scheduledSystems()));
        assertEquals(List.of(new SkippedSystem(traditional, SkipReason.NOT_A_MINION)), result.skippedSystems());
        assertEquals(Set.of(explicit.getId(), member.getId()), chainServerIds(result.chain().orElseThrow()));
    }

    @Test
    public void testRunRefusesSystemsWithoutAccess() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChainTemplate template = createTemplate(List.of(new RebootPayload()));
        User regularUser = UserTestUtils.createUser("regular" + TestUtils.randomString(), user.getOrg().getId());

        PermissionException e = assertThrows(PermissionException.class,
                () -> manager.run(regularUser, template, Set.of(minion.getId()), Set.of(), new Date(),
                        Optional.empty()));

        assertTrue(e.getMessage().contains(minion.getId().toString()));
        assertTrue(ActionChainFactory.getActionChainsByServer(minion).isEmpty());
    }

    @Test
    public void testRunRefusesOverrideWithSystemOfOtherOrg() throws Exception {
        User otherUser = UserTestUtils.createUser("other" + TestUtils.randomString(), "other-org" +
                TestUtils.randomString());
        MinionServer foreign = MinionServerFactoryTest.createTestMinionServer(otherUser);
        ActionChainTemplate template = createTemplate(List.of(new RebootPayload()));

        assertThrows(PermissionException.class,
                () -> manager.run(user, template, Set.of(foreign.getId()), Set.of(), new Date(),
                        Optional.empty()));
    }

    @Test
    public void testRunRefusesExplicitNonMinionAndEmptyTemplate() throws Exception {
        Server traditional = ServerFactoryTest.createTestServer(user, true,
                ServerConstants.getServerGroupTypeEnterpriseEntitled());
        ActionChainTemplate template = createTemplate(List.of(new RebootPayload()));
        ActionChainTemplate empty = createTemplate(List.of());
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);

        assertThrows(IllegalArgumentException.class,
                () -> manager.run(user, template, Set.of(traditional.getId()), Set.of(), new Date(),
                        Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> manager.run(user, empty, Set.of(minion.getId()), Set.of(), new Date(), Optional.empty()));
    }

    @Test
    public void testRunRefusesMissingTargets() throws Exception {
        ActionChainTemplate template = createTemplate(List.of(new RebootPayload()));
        ManagedServerGroup emptyGroup = ServerGroupTestUtils.createManaged(user);

        assertThrows(IllegalArgumentException.class,
                () -> manager.run(user, template, Set.of(), Set.of(), new Date(), Optional.empty()));
        assertThrows(IllegalArgumentException.class,
                () -> manager.run(user, template, Set.of(), Set.of(emptyGroup.getId()), new Date(),
                        Optional.empty()));
    }

    @Test
    public void testRunRefusesUnknownGroup() throws Exception {
        ActionChainTemplate template = createTemplate(List.of(new RebootPayload()));

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> manager.run(user, template, Set.of(), Set.of(-1L), new Date(), Optional.empty()));

        assertTrue(e.getMessage().contains("No system group with id -1"), e.getMessage());
    }

    @Test
    public void testRunRefusesStaleVersion() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChainTemplate template = createTemplate(List.of(new RebootPayload()));
        HibernateFactory.getSession().flush();
        long version = template.getVersion();

        assertThrows(OptimisticLockException.class, () -> manager.run(user, template, Set.of(minion.getId()),
                Set.of(), new Date(), Optional.of(version + 1)));
        assertTrue(ActionChainFactory.getActionChainsByServer(minion).isEmpty());

        ActionChainTemplateRunResult result = manager.run(user, template, Set.of(minion.getId()), Set.of(),
                new Date(), Optional.of(version));
        assertEquals(List.of(minion), result.scheduledSystems());
    }

    @Test
    public void testRunSkipsSystemsOutsideMaintenanceWindow() throws Exception {
        MinionServer withSchedule = MinionServerFactoryTest.createTestMinionServer(user);
        MinionServer withoutSchedule = MinionServerFactoryTest.createTestMinionServer(user);
        MaintenanceSchedule schedule = assignSchedule(withSchedule);
        ActionChainTemplate template = createTemplate(List.of(new HighstatePayload(), new RebootPayload()));

        ActionChainTemplateRunResult result = manager.run(user, template,
                Set.of(withSchedule.getId(), withoutSchedule.getId()), Set.of(), OUTSIDE_WINDOW, Optional.empty());

        assertEquals(List.of(withoutSchedule), result.scheduledSystems());
        assertEquals(List.of(new SkippedSystem(withSchedule, SkipReason.OUTSIDE_MAINTENANCE_WINDOW)),
                result.skippedSystems());
        assertEquals(Set.of(withoutSchedule.getId()), chainServerIds(result.chain().orElseThrow()));
        String summary = "Skipped run of action chain template '" + template.getLabel() + "'";
        ServerHistoryEvent event = withSchedule.getHistory().stream()
                .filter(e -> summary.equals(e.getSummary()))
                .findFirst().orElseThrow();
        assertTrue(event.getDetails().contains(schedule.getName()), event.getDetails());
        assertTrue(withoutSchedule.getHistory().stream().noneMatch(e -> summary.equals(e.getSummary())));
    }

    @Test
    public void testRunInsideMaintenanceWindow() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        assignSchedule(minion);
        ActionChainTemplate template = createTemplate(List.of(new HighstatePayload()));

        ActionChainTemplateRunResult result = manager.run(user, template, Set.of(minion.getId()), Set.of(),
                IN_WINDOW, Optional.empty());

        assertEquals(List.of(minion), result.scheduledSystems());
        assertTrue(result.skippedSystems().isEmpty());
    }

    @Test
    public void testRunWithAllSystemsSkippedCreatesNoChain() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        assignSchedule(minion);
        ActionChainTemplate template = createTemplate(List.of(new RebootPayload()));

        ActionChainTemplateRunResult result = manager.run(user, template, Set.of(minion.getId()), Set.of(),
                OUTSIDE_WINDOW, Optional.empty());

        assertTrue(result.chain().isEmpty());
        assertTrue(result.scheduledSystems().isEmpty());
        assertEquals(1, result.skippedSystems().size());
        assertTrue(ActionChainFactory.getActionChainsByServer(minion).isEmpty());
    }

    @Test
    public void testChannelsStateIgnoresMaintenanceWindow() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        assignSchedule(minion);
        ActionChainTemplate template = createTemplate(List.of(
                new ApplyStatesPayload(List.of("channels"), Map.of(), false), new RebootPayload()));

        ActionChainTemplateRunResult result = manager.run(user, template, Set.of(minion.getId()), Set.of(),
                OUTSIDE_WINDOW, Optional.empty());

        assertEquals(List.of(minion), result.scheduledSystems());
    }

    @Test
    public void testCreate() throws Exception {
        ActionChainTemplate template = manager.create(user, "  my template ",
                List.of(new HighstatePayload(), new RebootPayload()));
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();

        ActionChainTemplate loaded = manager.lookup(user, template.getId());
        assertEquals("my template", loaded.getLabel());
        assertEquals(user.getId(), loaded.getCreator().getId());
        assertEquals(List.of(new HighstatePayload(), new RebootPayload()),
                loaded.getSteps().stream().map(StepPayloads::fromStep).toList());
    }

    @Test
    public void testCreateValidatesInput() throws Exception {
        manager.create(user, "taken", List.of(new RebootPayload()));
        PackagesPayload unknownArch = new PackagesPayload(PackagesPayload.Mode.INSTALLED,
                List.of(new PackagesPayload.PackageItem("name", "no-such-arch", null, "1.0", "1")));

        assertThrows(EntityExistsException.class, () -> manager.create(user, "taken", List.of(new RebootPayload())));
        assertThrows(IllegalArgumentException.class, () -> manager.create(user, " ", List.of(new RebootPayload())));
        assertThrows(IllegalArgumentException.class,
                () -> manager.create(user, "x".repeat(201), List.of(new RebootPayload())));
        assertThrows(IllegalArgumentException.class, () -> manager.create(user, "arch", List.of(unknownArch)));
        assertThrows(IllegalArgumentException.class, () -> manager.create(user, "no-steps", List.of()));
    }

    @Test
    public void testUpdateValidatesInput() throws Exception {
        ActionChainTemplate template = manager.create(user, "my template", List.of(new RebootPayload()));
        HibernateFactory.getSession().flush();

        assertThrows(IllegalArgumentException.class,
                () -> manager.update(user, template, template.getVersion(), "my template", List.of()));
    }

    @Test
    public void testUpdateChecksVersion() throws Exception {
        User otherAdmin = UserTestUtils.createUser("admin" + TestUtils.randomString(), user.getOrg().getId());
        otherAdmin.addPermanentRole(ORG_ADMIN);
        ActionChainTemplate template = manager.create(user, "my template", List.of(new RebootPayload()));
        HibernateFactory.getSession().flush();
        long version = template.getVersion();

        manager.update(otherAdmin, template, version, "renamed", List.of(new HighstatePayload()));
        HibernateFactory.getSession().flush();

        assertEquals("renamed", template.getLabel());
        assertEquals(otherAdmin, template.getModifiedBy());
        assertEquals(version + 1, template.getVersion());
        assertThrows(OptimisticLockException.class,
                () -> manager.update(user, template, version, "again", List.of(new RebootPayload())));
        assertThrows(OptimisticLockException.class, () -> manager.delete(user, template, version));
    }

    @Test
    public void testChangeNeedsNoSystemAccess() throws Exception {
        ActionChainTemplate template = manager.create(user, "my template", List.of(new RebootPayload()));
        HibernateFactory.getSession().flush();
        User regularUser = UserTestUtils.createUser("regular" + TestUtils.randomString(), user.getOrg().getId());

        manager.update(regularUser, template, template.getVersion(), "mine now", List.of(new HighstatePayload()));
        HibernateFactory.getSession().flush();
        assertEquals("mine now", template.getLabel());
        assertEquals(regularUser, template.getModifiedBy());

        manager.delete(regularUser, template, template.getVersion());
        HibernateFactory.getSession().flush();
        assertThrows(LookupException.class, () -> manager.lookup(user, template.getId()));
    }

    @Test
    public void testDeleteKeepsRuns() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChainTemplate template = manager.create(user, "my template", List.of(new RebootPayload()));
        ActionChain run = manager.run(user, template, Set.of(minion.getId()), Set.of(), new Date(),
                Optional.empty()).chain().orElseThrow();
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();

        ActionChainTemplate loaded = manager.lookup(user, template.getId());
        manager.delete(user, loaded, loaded.getVersion());
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();

        assertThrows(LookupException.class, () -> manager.lookup(user, template.getId()));
        assertTrue(ActionChainFactory.getActionChain(run.getId()).isPresent());
    }

    private ActionChainTemplate createTemplate(List<StepPayload> steps) {
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), "template-" + TestUtils.randomString(),
                user);
        template.replaceSteps(steps.stream().map(StepPayloads::toStep).toList());
        ActionChainTemplateFactory.save(template);
        return template;
    }

    private MaintenanceSchedule assignSchedule(Server server) throws Exception {
        MaintenanceManager mm = new MaintenanceManager();
        File ical = new File(TestUtils.findTestData(new File(
                "/com/suse/manager/maintenance/testdata/maintenance-windows-exchange.ics").getAbsolutePath())
                .getPath());
        MaintenanceCalendar calendar = mm.createCalendar(user, "calendar-" + TestUtils.randomString(),
                FileUtils.readStringFromFile(ical.getAbsolutePath()));
        MaintenanceSchedule schedule = mm.createSchedule(user, "schedule-" + TestUtils.randomString(), SINGLE,
                Optional.of(calendar));
        mm.assignScheduleToSystems(user, schedule, Set.of(server.getId()), false);
        return schedule;
    }

    private static Set<Long> chainServerIds(ActionChain chain) {
        return chain.getEntries().stream().map(ActionChainEntry::getServerId).collect(Collectors.toSet());
    }
}
