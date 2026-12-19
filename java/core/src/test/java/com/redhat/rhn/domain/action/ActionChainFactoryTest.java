/*
 * Copyright (c) 2025 SUSE LLC
 * Copyright (c) 2014 Red Hat, Inc.
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */
package com.redhat.rhn.domain.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplateFactory;
import com.redhat.rhn.domain.action.errata.ErrataAction;
import com.redhat.rhn.domain.action.rhnpackage.PackageUpdateAction;
import com.redhat.rhn.domain.action.server.ServerActionFactory;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.taskomatic.TaskoFactory;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.taskomatic.TaskomaticApiException;
import com.redhat.rhn.taskomatic.domain.TaskoBunch;
import com.redhat.rhn.taskomatic.domain.TaskoSchedule;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import org.hibernate.ObjectNotFoundException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tests for {@link ActionChainFactory}.
 * @author Silvio Moioli {@literal <smoioli@suse.de>}
 */
public class ActionChainFactoryTest extends BaseTestCaseWithUser {

    /**
     * Tests createActionChain() and getActionChain().
     */
    @Test
    public void testCreateActionChain() {
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);
        assertNotNull(actionChain);

        ActionChain retrievedActionChain = ActionChainFactory.getActionChain(user, label);
        assertNotNull(retrievedActionChain);
        assertEquals(label, retrievedActionChain.getLabel());
        assertEquals(user, retrievedActionChain.getUser());

        retrievedActionChain = ActionChainFactory.getActionChain(user, actionChain.getId());
        assertNotNull(retrievedActionChain);
        assertEquals(label, retrievedActionChain.getLabel());
        assertEquals(user, retrievedActionChain.getUser());
    }

    /**
     * Tests delete().
     */
    @Test
    public void testDelete() {
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);
        assertNotNull(actionChain);

        ActionChainFactory.delete(actionChain);

        assertDeleted(actionChain);
    }

    /**
     * Tests getActionChains().
     */
    @Test
    public void testGetActionChains() {
        int previousSize = ActionChainFactory.getActionChains(user).size();

        ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        ActionChainFactory.createActionChain(TestUtils.randomString(), user);

        assertEquals(previousSize + 3, ActionChainFactory.getActionChains(user).size());
    }


    /**
     * Tests getActionChainsByServer().
     * @throws Exception if something bad happens
     */
    @Test
    public void testGetActionChainsByServer() throws Exception {
        ActionChain actionChain1 = ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        ActionChain actionChain2 = ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        ActionChain actionChain3 = ActionChainFactory.createActionChain(TestUtils.randomString(), user);

        Action action1 = new ActionBuilder()
                .ofType(ActionTypeEnum.TYPE_ERRATA)
                .withOrg(user.getOrg())
                .build();
        Server server1 = ServerFactoryTest.createTestServer(user);

        ActionChainFactory.queueActionChainEntry(action1, actionChain1, server1);

        Action action2 = new ActionBuilder()
                .ofType(ActionTypeEnum.TYPE_ERRATA)
                .withOrg(user.getOrg())
                .build();

        ActionChainFactory.queueActionChainEntry(action2, actionChain2, server1);

        Action action3 = new ActionBuilder()
                .ofType(ActionTypeEnum.TYPE_ERRATA)
                .withOrg(user.getOrg())
                .build();
        Server server2 = ServerFactoryTest.createTestServer(user);

        ActionChainFactory.queueActionChainEntry(action3, actionChain3, server2);

        TaskomaticApi taskomaticTestApi = new TaskomaticApi() {
            @Override
            public void scheduleActionChainExecution(ActionChain actionchain) {
                // for testing only prevent contacting taskomatic API
            }
        };

        ActionChainFactory.setTaskomaticApi(taskomaticTestApi);
        ActionChainFactory.schedule(actionChain1, new Date());
        ActionChainFactory.schedule(actionChain2, new Date());
        ActionChainFactory.schedule(actionChain3, new Date());

        TestUtils.flushAndClearSession();

        List<ActionChain> list1 = ActionChainFactory.getActionChainsByServer(server1);
        assertEquals(2, list1.size());
        TestUtils.assertContains(list1, actionChain1);
        TestUtils.assertContains(list1, actionChain2);


        List<ActionChain> list2 = ActionChainFactory.getActionChainsByServer(server2);
        assertEquals(1, list2.size());
        TestUtils.assertContains(list2, actionChain3);
    }

    /**
     * Tests getOrCreateActionChain().
     */
    @Test
    public void testGetOrCreateActionChain() {
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.getActionChain(user, label);
        assertNull(actionChain);

        ActionChain newActionChain = ActionChainFactory.getOrCreateActionChain(label, user);
        assertNotNull(newActionChain);

        ActionChain retrievedActionChain = ActionChainFactory.getActionChain(user, label);
        assertNotNull(retrievedActionChain);
    }

    /**
     * Tests queueActionChainEntry().
     * @throws Exception if something bad happens
     */
    @Test
    public void testQueueActionChainEntry() throws Exception {
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);
        Action action = new ActionBuilder()
                .ofType(ActionTypeEnum.TYPE_ERRATA)
                .withOrg(user.getOrg())
                .build();

        Server server = ServerFactoryTest.createTestServer(user);

        assertEquals(0, actionChain.getEntries().size());

        ActionChainEntry entry = ActionChainFactory.queueActionChainEntry(action, actionChain, server);
        assertNotNull(entry);
        assertEquals(0, entry.getSortOrder().intValue());

        // test that entries are correct after reload()
        actionChain = TestUtils.reload(actionChain);
        assertEquals(1, actionChain.getEntries().size());

        Action secondAction = new ActionBuilder()
                .ofType(ActionTypeEnum.TYPE_ERRATA)
                .withOrg(user.getOrg())
                .build();

        ActionChainEntry secondEntry = ActionChainFactory.queueActionChainEntry(secondAction, actionChain, server);
        assertNotNull(secondEntry);
        assertEquals(1, secondEntry.getSortOrder().intValue());
        assertEquals(2, actionChain.getEntries().size());

        // test that entries are correct after flush()
        TestUtils.flushAndClearSession();
        actionChain = TestUtils.reload(actionChain);
        assertEquals(2, actionChain.getEntries().size());

        ActionChain secondActionChain = ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        ActionChainEntry thirdEntry = ActionChainFactory.queueActionChainEntry(action, secondActionChain, server);
        assertNotNull(thirdEntry);
        assertEquals(0, thirdEntry.getSortOrder().intValue());
    }

    /**
     * Tests testGetActionChainEntry().
     * @throws Exception if something bad happens
     */
    @Test
    public void testGetActionChainEntry() throws Exception {
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);
        Action action = new ActionBuilder()
                .ofType(ActionTypeEnum.TYPE_ERRATA)
                .withOrg(user.getOrg())
                .build();

        ActionChainEntry entry = ActionChainFactory.queueActionChainEntry(action,
            actionChain, ServerFactoryTest.createTestServer(user), 0);

        TestUtils.flushSession();

        ActionChainEntry retrievedEntry = ActionChainFactory.getActionChainEntry(user,
            entry.getId());
        assertEquals(entry.getServerId(), retrievedEntry.getServerId());
        assertEquals(entry.getSortOrder(), retrievedEntry.getSortOrder());
    }

    /**
     * Tests getActionChainEntryGroups().
     * @throws Exception if something bad happens
     */
    @Test
    public void testGetActionChainEntryGroups() throws Exception {
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);
        for (int i = 0; i < 5; i++) {
            Action action = new ActionBuilder()
                    .ofType(ActionTypeEnum.TYPE_ERRATA)
                    .withOrg(user.getOrg())
                    .build();

            ActionChainFactory.queueActionChainEntry(action, actionChain,
                ServerFactoryTest.createTestServer(user), 0);
        }
        for (int i = 5; i < 10; i++) {
            Action action = new ActionBuilder()
                    .ofType(ActionTypeEnum.TYPE_PACKAGES_UPDATE)
                    .withOrg(user.getOrg())
                    .build();

            ActionChainFactory.queueActionChainEntry(action, actionChain,
                ServerFactoryTest.createTestServer(user), 1);
        }

        List<ActionChainEntryGroup> result = ActionChainFactory
            .getActionChainEntryGroups(actionChain);
        ActionChainEntryGroup secondGroup = result.get(0);

        assertInstanceOf(ErrataAction.class, ActionFactory.lookupById(secondGroup.getActionId()));

        assertEquals((Integer) 0, secondGroup.getSortOrder());
        assertEquals((Long) 5L, secondGroup.getSystemCount());

        ActionChainEntryGroup firstGroup = result.get(1);

        assertInstanceOf(PackageUpdateAction.class, ActionFactory.lookupById(firstGroup.getActionId()));

        assertEquals((Integer) 1, firstGroup.getSortOrder());
        assertEquals((Long) 5L, firstGroup.getSystemCount());
    }

    private List<Integer> getOrders(Set<ActionChainEntry> entries) {
        List<Integer> orders = new ArrayList<>();
        for (ActionChainEntry entry : entries) {
            orders.add(entry.getSortOrder());
        }
        Collections.sort(orders);
        return orders;
    }

    @Test
    public void testRemoveActionChainEntrySortGaps() throws Exception {
        ActionChain actionChain = ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        Action action;
        for (int i = 0; i < 2; i++) {
            action = new ActionBuilder()
                    .ofType(ActionTypeEnum.TYPE_ERRATA)
                    .withOrg(user.getOrg())
                    .build();

            ActionChainFactory.queueActionChainEntry(action, actionChain, ServerFactoryTest.createTestServer(user), 0);
        }

        for (int i = 0; i < 2; i++) {
            action = new ActionBuilder()
                    .ofType(ActionTypeEnum.TYPE_PACKAGES_UPDATE)
                    .withOrg(user.getOrg())
                    .build();

            ActionChainFactory.queueActionChainEntry(action, actionChain, ServerFactoryTest.createTestServer(user), 2);
        }

        ActionChainFactory.removeActionChainEntrySortGaps(actionChain, 1);

        TestUtils.flushAndClearSession();
        actionChain = TestUtils.reload(actionChain);

        List<Integer> result = new ArrayList<>();
        result.add(0);
        result.add(0);
        result.add(1);
        result.add(1);
        assertEquals(result, getOrders(actionChain.getEntries()));
    }

    @Test
    public void testRemoveActionChainEntry() throws Exception {

        ActionChain actionChain =
                ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        Action action;
        for (int i = 0; i < 2; i++) {
            action = new ActionBuilder()
                    .ofType(ActionTypeEnum.TYPE_ERRATA)
                    .withOrg(user.getOrg())
                    .build();

            action = TestUtils.saveAndFlush(action);
            ActionChainFactory.queueActionChainEntry(action, actionChain,
                ServerFactoryTest.createTestServer(user), 0);
        }

        action = new ActionBuilder()
                .ofType(ActionTypeEnum.TYPE_ERRATA)
                .withOrg(user.getOrg())
                .build();

        action = TestUtils.saveAndFlush(action);
        ActionChainEntry toRemove =
                ActionChainFactory.queueActionChainEntry(action, actionChain,
                        ServerFactoryTest.createTestServer(user), 1);

        for (int i = 0; i < 2; i++) {
            action = new ActionBuilder()
                    .ofType(ActionTypeEnum.TYPE_PACKAGES_UPDATE)
                    .withOrg(user.getOrg())
                    .build();

            action = TestUtils.saveAndFlush(action);
            ActionChainFactory.queueActionChainEntry(action, actionChain,
                ServerFactoryTest.createTestServer(user), 2);
        }

        for (ActionChainEntry entry : actionChain.getEntries()) {
            System.out.println(entry + " " + entry.hashCode());
        }

        ActionChainFactory.removeActionChainEntry(actionChain, toRemove);

        System.out.println(toRemove + " ** " + toRemove.hashCode());
        for (ActionChainEntry entry : actionChain.getEntries()) {
            System.out.println(entry + " " + entry.hashCode());
        }

        List<Integer> result = new ArrayList<>();
        result.add(0);
        result.add(0);
        result.add(1);
        result.add(1);
        assertEquals(4, actionChain.getEntries().size());
        assertEquals(result, getOrders(actionChain.getEntries()));
    }

    /**
     * Test getActionChainEntries().
     * @throws Exception if something bad happens
     */
    @Test
    public void testGetActionChainEntries() throws Exception {
        ActionChain actionChain = ActionChainFactory.createActionChain(
            TestUtils.randomString(), user);
        for (int i = 0; i < 10; i++) {
            Action action = new ActionBuilder()
                    .ofType(ActionTypeEnum.TYPE_ERRATA)
                    .withOrg(user.getOrg())
                    .build();

            ActionChainFactory.queueActionChainEntry(action, actionChain,
                ServerFactoryTest.createTestServer(user), i % 2);
        }

        List<ActionChainEntry> entries = ActionChainFactory.getActionChainEntries(
            actionChain, 0);
        assertEquals(5, entries.size());
        for (ActionChainEntry entry : entries) {
            assertEquals(actionChain.getId(), entry.getActionChainId());
            assertEquals((Integer) 0, entry.getSortOrder());
        }
    }

    /**
     * Tests schedule().
     * @throws Exception if something bad happens
     */
    @Test
    public void testSchedule() throws Exception {
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);
        Server server1 = ServerFactoryTest.createTestServer(user);
        Server server2 = ServerFactoryTest.createTestServer(user);
        Map<Long, Integer> sortOrders = new HashMap<>();
        for (int i = 0; i < 10; i++) {
            Action action = new ActionBuilder()
                    .ofType(ActionTypeEnum.TYPE_ERRATA)
                    .withOrg(user.getOrg())
                    .build();

            ActionChainFactory.queueActionChainEntry(action, actionChain, server1, i);
            action = TestUtils.saveAndFlush(action);
            sortOrders.put(action.getId(), i);
            if (i % 2 == 0) {
                action = new ActionBuilder()
                        .ofType(ActionTypeEnum.TYPE_ERRATA)
                        .withOrg(user.getOrg())
                        .build();

                ActionChainFactory.queueActionChainEntry(action, actionChain, server2, i);
                action = TestUtils.saveAndFlush(action);
                sortOrders.put(action.getId(), i);
            }
        }

        TaskomaticApi taskomaticTestApi = new TaskomaticApi() {
            @Override
            public void scheduleActionChainExecution(ActionChain actionchain) {
                // for testing only
            }
        };

        ActionChainFactory.setTaskomaticApi(taskomaticTestApi);
        ActionChainFactory.schedule(actionChain, new Date());

        // check actions are scheduled in correct order
        for (ActionChainEntry entry : actionChain.getEntries()) {
            Action action = entry.getAction();
            Action prerequisite = action.getPrerequisite();
            if (prerequisite != null) {
                assertTrue(sortOrders.get(action.getId()) > sortOrders.get(prerequisite
                    .getId()));
            }
        }

        // check ServerAction objects have been created
        for (ActionChainEntry entry : actionChain.getEntries()) {
            TestUtils.assertNotEmpty(entry.getAction().getServerActions());
        }
    }

    /**
     * Tests unschedule().
     * @throws Exception if something bad happens
     */
    @Test
    public void testUnSchedule() throws Exception {
        TaskomaticApi tapi = new TaskomaticApi() {
            @Override
            protected Object invoke(String name, Object... args) throws TaskomaticApiException {
                if (name.equals("tasko.scheduleSingleSatBunchRun")) {
                    if (args.length != 4) {
                        fail("Unexpected number of arguments");
                    }
                    String bunchName = (String) args[0];
                    String jobLabel = (String) args[1];
                    assertEquals(TaskomaticApi.MINION_ACTIONCHAIN_BUNCH_LABEL, bunchName);
                    TestUtils.assertContains(jobLabel, TaskomaticApi.MINION_ACTIONCHAIN_JOB_PREFIX);
                    TaskoBunch bunch = TaskoFactory.lookupSatBunchByName(bunchName);
                    TaskoSchedule schedule = new TaskoSchedule(null, bunch, jobLabel, (Map) args[2],
                            (Date) args[3], null, null);
                    TaskoFactory.save(schedule);
                }
                else if (name.equals("tasko.unscheduleSatBunches")) {
                    if (args.length != 1) {
                        fail("Unexpected number of arguments");
                    }
                    List<String> jobLabels = (List<String>) args[0];
                    assertEquals(1, jobLabels.size());
                    TestUtils.assertContains(jobLabels.get(0), TaskomaticApi.MINION_ACTIONCHAIN_JOB_PREFIX);

                    // Fake unschedule by removing TaskoSchedule
                    List<TaskoSchedule> scheduleList = TaskoFactory.listScheduleByLabel(jobLabels.get(0));
                    assertEquals(1, scheduleList.size());
                    TaskoFactory.delete(scheduleList.get(0));
                }
                else {
                    fail("unexpected API call " + name);
                }
                return null;
            }
        };

        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);
        MinionServer server1 = MinionServerFactoryTest.createTestMinionServer(user);
        MinionServer server2 = MinionServerFactoryTest.createTestMinionServer(user);
        Map<Long, Integer> sortOrders = new HashMap<>();
        long firstActionIdServer1 = 0;
        long firstActionIdServer2 = 0;
        for (int i = 0; i < 5; i++) {
            // Server 1
            Action action = new ActionBuilder()
                    .ofType(ActionTypeEnum.TYPE_ERRATA)
                    .withOrg(user.getOrg())
                    .build();

            ActionChainFactory.queueActionChainEntry(action, actionChain, server1, i);
            action = TestUtils.saveAndFlush(action);
            sortOrders.put(action.getId(), i);
            if (i == 0) {
                firstActionIdServer1 = action.getId();
            }
            // Server 2
            action = new ActionBuilder()
                    .ofType(ActionTypeEnum.TYPE_ERRATA)
                    .withOrg(user.getOrg())
                    .build();

            ActionChainFactory.queueActionChainEntry(action, actionChain, server2, i);
            action = TestUtils.saveAndFlush(action);
            sortOrders.put(action.getId(), i);
            if (i == 0) {
                firstActionIdServer2 = action.getId();
            }
        }

        ActionChainFactory.setTaskomaticApi(tapi);
        ActionChainFactory.schedule(actionChain, Date.from(Instant.now().plus(1, ChronoUnit.HOURS)));

        // check actions are scheduled in correct order
        for (ActionChainEntry entry : actionChain.getEntries()) {
            Action action = entry.getAction();
            Action prerequisite = action.getPrerequisite();
            if (prerequisite != null) {
                assertTrue(sortOrders.get(action.getId()) > sortOrders.get(prerequisite
                        .getId()));
            }
        }

        // check ServerAction objects have been created
        for (ActionChainEntry entry : actionChain.getEntries()) {
            TestUtils.assertNotEmpty(entry.getAction().getServerActions());
        }
        String jobLabel = TaskomaticApi.MINION_ACTIONCHAIN_JOB_PREFIX + actionChain.getId();
        List<TaskoSchedule> schedules = TaskoFactory.listScheduleByLabel(jobLabel);
        assertEquals(1, schedules.size());
        TestUtils.flushSession();

        Action actionServer1 = ActionFactory.lookupById(firstActionIdServer1);
        tapi.deleteScheduledActions(Map.of(actionServer1, Set.of(server1)));
        // we need to remove the ServerAction
        actionServer1.getServerActions().forEach(sa -> {
            if (sa.getServerId().equals(server1.getId())) {
                sa.getParentAction().getServerActions().remove(sa);
                ServerActionFactory.delete(sa);
            }
        });
        TestUtils.flushSession();

        schedules = TaskoFactory.listScheduleByLabel(jobLabel);
        assertEquals(1, schedules.size());
        TestUtils.flushSession();

        Action actionServer2 = ActionFactory.lookupById(firstActionIdServer2);
        tapi.deleteScheduledActions(Collections.singletonMap(actionServer2, Set.of(server2)));
        // we need to remove the ServerAction
        actionServer2.getServerActions().forEach(sa -> {
            if (sa.getServerId().equals(server2.getId())) {
                sa.getParentAction().getServerActions().remove(sa);
                ServerActionFactory.delete(sa);
            }
        });

        schedules = TaskoFactory.listScheduleByLabel(jobLabel);
        assertEquals(0, schedules.size());

    }

    @Test
    public void testDispatchedChainIsNeverPending() throws Exception {
        Server server = ServerFactoryTest.createTestServer(user);
        ActionChain oneShot = createChainWithErrataAction(server);
        ActionChain dispatched = createChainWithErrataAction(server);
        dispatched.setDispatched(true);
        TestUtils.flushSession();

        // without server actions, e.g. after cancelling, only the one-shot chain is pending
        assertEquals(oneShot, ActionChainFactory.getActionChain(user, oneShot.getLabel()));
        assertNull(ActionChainFactory.getActionChain(user, dispatched.getLabel()));
        assertThrows(ObjectNotFoundException.class, () -> ActionChainFactory.getActionChain(user, dispatched.getId()));
        assertEquals(List.of(oneShot), ActionChainFactory.getActionChains(user));
        assertEquals(List.of(oneShot), ActionChainFactory.getActionChainsByModificationDate(user));
    }

    @Test
    public void testDeleteIfDoneKeepsDispatchedChains() throws Exception {
        Server server = ServerFactoryTest.createTestServer(user);
        ActionChain oneShot = createChainWithErrataAction(server);
        ActionChain dispatched = createChainWithErrataAction(server);
        dispatched.setDispatched(true);
        ActionChain notDone = createChainWithErrataAction(server);
        ActionChainFactory.setTaskomaticApi(new TaskomaticApi() {
            @Override
            public void scheduleActionChainExecution(ActionChain actionchain) {
                // for testing only
            }
        });
        for (ActionChain chain : List.of(oneShot, dispatched, notDone)) {
            ActionChainFactory.schedule(chain, new Date());
        }
        for (ActionChain chain : List.of(oneShot, dispatched)) {
            chain.getEntries().forEach(e -> e.getAction().getServerActions().forEach(sa -> sa.setStatusCompleted()));
        }

        for (ActionChain chain : List.of(oneShot, dispatched, notDone)) {
            ActionChainFactory.deleteIfDone(chain);
        }
        TestUtils.flushSession();

        assertTrue(ActionChainFactory.getActionChain(oneShot.getId()).isEmpty());
        assertTrue(ActionChainFactory.getActionChain(dispatched.getId()).isPresent());
        assertTrue(ActionChainFactory.getActionChain(notDone.getId()).isPresent());
    }

    @Test
    public void testDeletingTheTemplateKeepsTheRun() throws Exception {
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), TestUtils.randomString(), user);
        ActionChainTemplateFactory.save(template);
        ActionChain run = createChainWithErrataAction(ServerFactoryTest.createTestServer(user));
        run.setDispatched(true);
        run.setTemplate(template);
        TestUtils.flushSession();
        HibernateFactory.getSession().clear();

        ActionChainTemplateFactory.delete(
                ActionChainTemplateFactory.lookupById(user.getOrg(), template.getId()).orElseThrow());
        TestUtils.flushSession();
        HibernateFactory.getSession().clear();

        ActionChain loaded = ActionChainFactory.getActionChain(run.getId()).orElseThrow();
        assertNull(loaded.getTemplate());
        assertTrue(loaded.isDispatched());
    }

    private ActionChain createChainWithErrataAction(Server server) {
        ActionChain chain = ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        Action action = new ActionBuilder()
                .ofType(ActionTypeEnum.TYPE_ERRATA)
                .withOrg(user.getOrg())
                .build();
        ActionChainFactory.queueActionChainEntry(action, chain, server, 0);
        TestUtils.saveAndFlush(action);
        return chain;
    }

    /**
     * Tests that actionchains are only accessible to the user that created them
     * @throws Exception if something bad happens
     */
    @Test
    public void testPermissions() throws Exception {
        Org otherOrg = UserTestUtils.createOrg("OtherOrg");
        User other = UserTestUtils.createUser("otherAdmin", otherOrg.getId());

        // Create the thing
        ActionChain ac = ActionChainFactory.getOrCreateActionChain("chain1", user);
        assertNotNull(ac);
        Long acId = ac.getId();

        // Can we find our own thing?
        ac = ActionChainFactory.getActionChain(user, "chain1");
        assertNotNull(ac);

        // Can someone else find our thing by-label?
        ac = ActionChainFactory.getActionChain(other, "chain1");
        assertNull(ac);

        // Can someone else find our thing by-id?
        try {
            ActionChainFactory.getActionChain(other, acId);
        }
        catch (ObjectNotFoundException onfe) {
            return;
        }
        catch (Throwable t) {
            fail();
        }

        Action action = new ActionBuilder()
                .ofType(ActionTypeEnum.TYPE_ERRATA)
                .withOrg(user.getOrg())
                .build();

        Server server = ServerFactoryTest.createTestServer(user);
        ac = ActionChainFactory.getActionChain(user, "chain1");
        ActionChainEntry entry = ActionChainFactory.queueActionChainEntry(action,
                        ac, server);

        ActionChainEntry ace = ActionChainFactory.getActionChainEntry(user, entry.getId());
        assertNotNull(ace);

        ace = ActionChainFactory.getActionChainEntry(other, entry.getId());
        assertNull(ace);
    }

    /**
     * Checks that an Action Chain does not exist anymore.
     * @param actionChain the Action Chain to check
     */
    public static void assertDeleted(ActionChain actionChain) {
        try {
            ActionChainFactory.getActionChain(actionChain.getUser(),
                            actionChain.getId());
            fail();
        }
        catch (ObjectNotFoundException e) {
            // correct
        }
    }
}
