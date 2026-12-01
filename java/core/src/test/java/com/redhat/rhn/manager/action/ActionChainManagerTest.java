/*
 * Copyright (c) 2017 SUSE LLC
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

package com.redhat.rhn.manager.action;

import static java.util.Collections.singletonList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.action.ActionChainEntry;
import com.redhat.rhn.domain.action.ActionChainFactory;
import com.redhat.rhn.domain.action.ActionFactory;
import com.redhat.rhn.domain.action.ansible.PlaybookAction;
import com.redhat.rhn.domain.action.ansible.PlaybookActionDetails;
import com.redhat.rhn.domain.action.rhnpackage.PackageAction;
import com.redhat.rhn.domain.action.salt.ApplyStatesAction;
import com.redhat.rhn.domain.action.salt.ApplyStatesActionDetails;
import com.redhat.rhn.domain.action.script.ScriptActionDetails;
import com.redhat.rhn.domain.action.script.ScriptRunAction;
import com.redhat.rhn.domain.errata.Errata;
import com.redhat.rhn.domain.errata.ErrataFactory;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.rhnpackage.PackageFactory;
import com.redhat.rhn.domain.rhnpackage.PackageTest;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerConstants;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.manager.errata.cache.ErrataCacheManagerTest;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.testing.JMockBaseTestCaseWithUser;
import com.redhat.rhn.testing.TestUtils;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Tests for {@link ActionChainManager}.
 */
public class ActionChainManagerTest extends JMockBaseTestCaseWithUser {

    private static final TaskomaticApi TASKO_TEST_API = new TaskomaticApi() {
        @Override
        public void scheduleActionChainExecution(ActionChain actionchain) {
            // do not call API in a test
        }
        @Override
        public void scheduleActionExecution(Action action) {
            // do not call API in a test
        }
    };

    /**
     * {@inheritDoc}
     */
    @BeforeEach
    public void setUp() throws Exception {
        setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
        ActionChainManager.setTaskomaticApi(TASKO_TEST_API);
    }

    /**
     * Tests schedulePackageUpgrades().
     * @throws Exception if something goes wrong
     */
    @Test
    public void testSchedulePackageUpgrades() throws Exception {
        user.addPermanentRole(RoleFactory.ORG_ADMIN);

        Server s = ServerFactoryTest.createTestServer(user, true);

        Package p = PackageTest.createTestPackage(user.getOrg());

        Map<String, Long> packageMap = new HashMap<>();
        packageMap.put("name_id", p.getPackageName().getId());
        packageMap.put("evr_id", p.getPackageEvr().getId());
        packageMap.put("arch_id", p.getPackageArch().getId());
        Map<Long, List<Map<String, Long>>> packageMaps = new HashMap<>();
        packageMaps.put(s.getId(), singletonList(packageMap));

        List<Action> actions = ActionChainManager.schedulePackageUpgrades(user, packageMaps,
                new Date(), null);

        for (Action action : actions) {
            assertNotNull(action.getId());
            Action retrievedAction = ActionManager.lookupAction(user, action.getId());
            assertNotNull(retrievedAction);
            assertEquals(action, retrievedAction);
        }
    }

    @Test
    public void testSchedulePackageVerifyInActionChain() throws Exception {
        user.addPermanentRole(RoleFactory.ORG_ADMIN);
        Server server = ServerFactoryTest.createTestServer(user, true);
        Package p = PackageTest.createTestPackage(user.getOrg());
        Map<String, Long> packageMap = new HashMap<>();
        packageMap.put("name_id", p.getPackageName().getId());
        packageMap.put("evr_id", p.getPackageEvr().getId());
        packageMap.put("arch_id", p.getPackageArch().getId());
        ActionChain chain = ActionChainFactory.createActionChain(TestUtils.randomString(), user);

        PackageAction verify = ActionChainManager.schedulePackageVerify(
                user, server, singletonList(packageMap), new Date(), chain);

        assertNotNull(verify.getId());
        assertEquals(1, chain.getEntries().size());
        assertEquals(verify, chain.getEntries().iterator().next().getAction());
    }

    @Test
    public void testScheduleScriptRunsPreservesTransactionalUpdate() throws Exception {
        Server server = ServerFactoryTest.createTestServer(user, true);
        SystemManager.giveCapability(server.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);
        ScriptActionDetails script = ActionFactory.createScriptActionDetails(
                "root", "root", 10L, "#!/bin/sh\necho hello", true);

        Set<Action> actions = ActionChainManager.scheduleScriptRuns(
                user, List.of(server.getId()), "Run script test", script, new Date(), null);

        ScriptRunAction scheduled = (ScriptRunAction) actions.iterator().next();
        assertTrue(scheduled.getScriptActionDetails().isUseTransactionalUpdate());
    }

    @Test
    public void testScheduleApplySpecificStatesInActionChain() throws Exception {
        MinionServer minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        MinionServer minion2 = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChain chain = ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        Map<String, Object> pillar = Map.of("mykey", "myvalue");

        Set<Action> actions = ActionChainManager.scheduleApplyStates(user,
                List.of(minion1.getId(), minion2.getId()), List.of("mystate1", "mystate2"),
                Optional.of(pillar), true, new Date(), chain);

        assertEquals(2, actions.size());
        assertEquals(2, chain.getEntries().size());
        assertEquals(1, chain.getEntries().stream().map(ActionChainEntry::getSortOrder).distinct().count());
        for (Action action : actions) {
            assertEquals("Apply states [mystate1, mystate2]", action.getName());
            ApplyStatesActionDetails details = ((ApplyStatesAction) action).getDetails();
            assertEquals(List.of("mystate1", "mystate2"), details.getMods());
            assertEquals(Optional.of(pillar), details.getPillarsMap());
            assertTrue(details.isUseTransactionalUpdate());
            assertFalse(details.isTest());
            assertFalse(details.isDirect());
        }
    }

    @Test
    public void testSchedulePackageLatestInActionChain() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChain chain = ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        Long vim = PackageFactory.lookupOrCreatePackageByName("vim").getId();
        Long curl = PackageFactory.lookupOrCreatePackageByName("curl").getId();
        Long x86 = PackageFactory.lookupPackageArchByLabel("x86_64").getId();
        Long debArch = PackageFactory.lookupPackageArchByLabel("amd64-deb").getId();

        Set<Action> actions = ActionChainManager.schedulePackageLatest(user, List.of(minion.getId()),
                List.of(Map.of("name_id", vim), Map.of("name_id", curl, "arch_id", x86),
                        Map.of("name_id", curl, "arch_id", debArch)),
                new Date(), chain);

        assertEquals(1, actions.size());
        ApplyStatesActionDetails details = ((ApplyStatesAction) actions.iterator().next()).getDetails();
        assertEquals(List.of("packages.pkglatest"), details.getMods());
        assertEquals(List.of(List.of("vim", ""), List.of("curl", "x86_64"), List.of("curl", "amd64")),
                details.getPillarsMap().orElseThrow().get("param_pkgs"));
        assertFalse(details.isUseTransactionalUpdate());
    }

    @Test
    public void testSchedulePackageLatestRefusesInvalidPackages() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        List<Long> sids = List.of(minion.getId());
        Long vim = PackageFactory.lookupOrCreatePackageByName("vim").getId();
        Long salt = PackageFactory.lookupOrCreatePackageByName("salt").getId();
        Long venvSalt = PackageFactory.lookupOrCreatePackageByName("venv-salt-minion").getId();

        assertThrows(IllegalArgumentException.class,
                () -> ActionChainManager.schedulePackageLatest(user, sids, List.of(), new Date(), null));
        assertThrows(IllegalArgumentException.class,
                () -> ActionChainManager.schedulePackageLatest(user, sids, List.of(Map.of("name_id", salt)),
                        new Date(), null));
        assertThrows(IllegalArgumentException.class,
                () -> ActionChainManager.schedulePackageLatest(user, sids, List.of(Map.of("name_id", venvSalt)),
                        new Date(), null));
        assertThrows(IllegalArgumentException.class,
                () -> ActionChainManager.schedulePackageLatest(user, sids, List.of(Map.of("name_id", -1L)),
                        new Date(), null));
        assertThrows(IllegalArgumentException.class,
                () -> ActionChainManager.schedulePackageLatest(user, sids,
                        List.of(Map.of("name_id", vim, "arch_id", -1L)), new Date(), null));
    }

    @Test
    public void testScheduleHighstateInActionChain() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChain chain = ActionChainFactory.createActionChain(TestUtils.randomString(), user);

        Set<Action> actions = ActionChainManager.scheduleApplyStates(user, List.of(minion.getId()),
                Optional.of(true), new Date(), chain);

        ApplyStatesAction action = (ApplyStatesAction) actions.iterator().next();
        assertEquals("Apply highstate in test-mode", action.getName());
        assertTrue(action.getDetails().getMods().isEmpty());
        assertTrue(action.getDetails().getPillarsMap().isEmpty());
        assertTrue(action.getDetails().isTest());
    }

    @Test
    public void testScheduleApplyStatesRejectsNonMinions() throws Exception {
        Server server = ServerFactoryTest.createTestServer(user, true,
                ServerConstants.getServerGroupTypeEnterpriseEntitled());
        ActionChain chain = ActionChainFactory.createActionChain(TestUtils.randomString(), user);

        assertThrows(IllegalArgumentException.class, () -> ActionChainManager.scheduleApplyStates(user,
                List.of(server.getId()), List.of("mystate1"), Optional.empty(), false, new Date(), chain));
    }

    /**
     * Tests scheduleErrataUpdates().
     * @throws Exception if something goes wrong
     */
    @Test
    public void testScheduleErrataUpdates() throws Exception {
        user.addPermanentRole(RoleFactory.ORG_ADMIN);

        Map<String, Object> info =
                ErrataCacheManagerTest.createServerNeededCache(user,
                        ErrataFactory.ERRATA_TYPE_BUG);
        Server s = (Server) info.get("server");
        Errata e = (Errata) info.get("errata");

        List<Integer> errataIds = singletonList(e.getId().intValue());
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);
        List<Long> actions = ActionChainManager.scheduleErrataUpdate(user, List.of(s),
                errataIds, new Date(), actionChain);

        assertEquals(1, actionChain.getEntries().size());

        assertSame(actionChain.getEntries().iterator().next().getAction().getId(),
                actions.iterator().next());
    }

    /**
     * Schedule Ansible playbook application for a control node.
     *
     * @throws Exception in case of an error
     */
    @Test
    public void testScheduleAnsiblePlaybook() throws Exception {
        Server server = ServerFactoryTest.createTestServer(user);
        Date earliestAction = new Date();
        PlaybookAction action = ActionChainManager.scheduleExecutePlaybook(user, server.getId(),
                "/path/to/myplaybook.yml", "/path/to/hosts", null, earliestAction, false, false, "{test: 123}");

        // Look it up and verify
        PlaybookAction savedAction = (PlaybookAction) ActionFactory.lookupByUserAndId(user, action.getId());
        assertNotNull(savedAction);
        assertEquals("Execute playbook 'myplaybook.yml'", savedAction.getName());
        assertInstanceOf(PlaybookAction.class, savedAction);
        assertEquals(earliestAction, savedAction.getEarliestAction());

        // Verify the details
        PlaybookActionDetails details = savedAction.getDetails();
        assertNotNull(details);
        assertEquals("/path/to/myplaybook.yml", details.getPlaybookPath());
        assertEquals("/path/to/hosts", details.getInventoryPath());
        assertEquals("{test: 123}", details.getExtraVarsContents());
        assertFalse(details.isTestMode());
        assertFalse(details.isFlushCache());
    }

    /**
     * Schedule Ansible playbook application in TEST mode for a control node.
     *
     * @throws Exception in case of an error
     */
    @Test
    public void testScheduleAnsiblePlaybookTestMode() throws Exception {
        Server server = ServerFactoryTest.createTestServer(user);
        Date earliestAction = new Date();
        PlaybookAction action = ActionChainManager.scheduleExecutePlaybook(user, server.getId(),
                "/path/to/myplaybook.yml", null, null, earliestAction, true, true, "{test: 123}");

        // Look it up and verify
        PlaybookAction savedAction = (PlaybookAction) ActionFactory.lookupByUserAndId(user, action.getId());
        assertNotNull(savedAction);
        assertEquals("Execute playbook 'myplaybook.yml'", savedAction.getName());
        assertInstanceOf(PlaybookAction.class, savedAction);
        assertEquals(earliestAction, savedAction.getEarliestAction());

        // Verify the details
        PlaybookActionDetails details = savedAction.getDetails();
        assertNotNull(details);
        assertEquals("/path/to/myplaybook.yml", details.getPlaybookPath());
        assertEquals("{test: 123}", details.getExtraVarsContents());
        assertNull(details.getInventoryPath());
        assertTrue(details.isTestMode());
        assertTrue(details.isFlushCache());
    }
}
