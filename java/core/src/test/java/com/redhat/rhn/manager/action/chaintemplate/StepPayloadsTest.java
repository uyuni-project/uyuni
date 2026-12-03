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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.action.ActionChainEntry;
import com.redhat.rhn.domain.action.ActionChainFactory;
import com.redhat.rhn.domain.action.ActionFactory;
import com.redhat.rhn.domain.action.ActionTypeEnum;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplateFactory;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplateStep;
import com.redhat.rhn.domain.action.rhnpackage.PackageAction;
import com.redhat.rhn.domain.action.rhnpackage.PackageActionDetails;
import com.redhat.rhn.domain.action.rhnpackage.PackageRemoveAction;
import com.redhat.rhn.domain.action.rhnpackage.PackageUpdateAction;
import com.redhat.rhn.domain.action.salt.ApplyStatesAction;
import com.redhat.rhn.domain.action.salt.ApplyStatesActionDetails;
import com.redhat.rhn.domain.action.script.ScriptRunAction;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.MinionSummary;
import com.redhat.rhn.manager.action.ActionChainManager;
import com.redhat.rhn.manager.action.ActionManager;
import com.redhat.rhn.manager.action.chaintemplate.PackagesPayload.Mode;
import com.redhat.rhn.manager.action.chaintemplate.PackagesPayload.PackageItem;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.TestUtils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Tests for the action chain template step payloads.
 */
public class StepPayloadsTest extends BaseTestCaseWithUser {

    private static final PackageItem RPM = new PackageItem("mypackage", "x86_64", null, "1.0", "1");

    @BeforeEach
    public void setUpTaskomatic() {
        ActionChainManager.setTaskomaticApi(new TaskomaticApi() {
            @Override
            public void scheduleActionExecution(Action action) {
                // not used for action chains
            }
        });
    }

    @Test
    public void testRoundTripThroughDatabase() {
        Map<String, Object> pillar = Map.of("key", "value", "nested", Map.of("list", List.of("a", "b")));
        List<StepPayload> payloads = List.of(
                new ApplyStatesPayload(List.of("mystate1", "mystate2"), pillar, true),
                new HighstatePayload(),
                new ScriptPayload("my script", "#!/bin/sh\necho hello", "root", "root", 600L, false),
                new RebootPayload(),
                new PackagesPayload(Mode.INSTALLED, List.of(RPM,
                        new PackageItem("other", "amd64-deb", "2", "1.2.3", "0ubuntu1"))),
                new PackagesPayload(Mode.LATEST, List.of(new PackageItem("vim", null, null, null, null),
                        new PackageItem("curl", "x86_64", null, null, null))));
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), "my-template", user);
        template.replaceSteps(payloads.stream().map(StepPayloads::toStep).toList());
        ActionChainTemplateFactory.save(template);
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();

        ActionChainTemplate loaded = ActionChainTemplateFactory.lookupById(user.getOrg(), template.getId())
                .orElseThrow();
        assertEquals(payloads, loaded.getSteps().stream().map(StepPayloads::fromStep).toList());
    }

    @Test
    public void testNullPillarValuesAreDroppedLikeInApplyStatesActions() {
        Map<String, Object> pillar = new HashMap<>();
        pillar.put("key", "value");
        pillar.put("empty", null);

        StepPayload loaded = StepPayloads.fromStep(StepPayloads.toStep(new ApplyStatesPayload(List.of("s"), pillar,
                false)));

        assertEquals(Map.of("key", "value"), ((ApplyStatesPayload) loaded).pillar());
    }

    @Test
    public void testUnknownStepType() {
        ActionChainTemplateStep step = new ActionChainTemplateStep("unknown", Map.of());
        assertThrows(IllegalArgumentException.class, () -> StepPayloads.fromStep(step));
        assertTrue(StepPayloads.payloadClass("unknown").isEmpty());
    }

    @Test
    public void testValidation() {
        assertThrows(IllegalArgumentException.class, () -> new ApplyStatesPayload(List.of(), null, false));
        assertThrows(IllegalArgumentException.class, () -> new ApplyStatesPayload(List.of(" "), null, false));
        assertThrows(IllegalArgumentException.class,
                () -> new ScriptPayload("label", "", "root", "root", 600L, false));
        assertThrows(IllegalArgumentException.class,
                () -> new ScriptPayload("label", "#!/bin/sh", "root", "root", 0L, false));
        assertThrows(IllegalArgumentException.class, () -> new PackagesPayload(Mode.REMOVED, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new PackagesPayload(null, List.of(RPM)));
        assertThrows(IllegalArgumentException.class, () -> new PackageItem(" ", null, null, null, null));
        // the architecture, the version and the release are optional, a release and an epoch need a version
        new PackagesPayload(Mode.INSTALLED, List.of(new PackageItem("name", null, null, "1.0", "1"),
                new PackageItem("other", "x86_64", null, null, null),
                new PackageItem("third", null, "1", "1.0", null)));
        new PackagesPayload(Mode.REMOVED, List.of(new PackageItem("name", null, null, null, null)));
        assertThrows(IllegalArgumentException.class,
                () -> new PackagesPayload(Mode.REMOVED, List.of(new PackageItem("name", "x86_64", null, "", "1"))));
        assertThrows(IllegalArgumentException.class,
                () -> new PackagesPayload(Mode.INSTALLED, List.of(new PackageItem("name", null, "1", null, null))));
        assertNull(new PackageItem("name", "x86_64", "", "1.0", "1").epoch());
        assertNull(new PackageItem("name", "x86_64", null, " ", null).version());
        // an installed salt minion package stays as it is, so only a version can upgrade it
        assertThrows(IllegalArgumentException.class,
                () -> new PackagesPayload(Mode.INSTALLED, List.of(new PackageItem("salt", null, null, null, null))));
        new PackagesPayload(Mode.REMOVED, List.of(new PackageItem("salt", null, null, null, null)));
        assertNull(new PackageItem("name", " ", null, null, null).arch());
        // a latest step takes names and optional architectures only
        new PackagesPayload(Mode.LATEST, List.of(new PackageItem("name", null, null, null, null),
                new PackageItem("other", "x86_64", null, null, null)));
        assertThrows(IllegalArgumentException.class,
                () -> new PackagesPayload(Mode.LATEST, List.of(new PackageItem("name", null, null, "1.0", null))));
        assertThrows(IllegalArgumentException.class,
                () -> new PackagesPayload(Mode.LATEST, List.of(new PackageItem("name", null, "1", null, null))));
        // the salt minion needs the handling of a salt upgrade, which is not available for the latest mode
        assertThrows(IllegalArgumentException.class,
                () -> new PackagesPayload(Mode.LATEST, List.of(new PackageItem("salt", null, null, null, null)))
                        .validateReferences());
        assertThrows(IllegalArgumentException.class,
                () -> new PackagesPayload(Mode.LATEST,
                        List.of(new PackageItem("venv-salt-minion", null, null, null, null))).validateReferences());

        PackagesPayload unknownArch = new PackagesPayload(Mode.INSTALLED,
                List.of(new PackageItem("name", "no-such-arch", null, "1.0", "1")));
        assertThrows(IllegalArgumentException.class, unknownArch::validateReferences);
    }

    @Test
    public void testScheduleApplyStates() throws Exception {
        MinionServer minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        MinionServer minion2 = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChain chain = createChain();

        Collection<Action> actions = new ApplyStatesPayload(List.of("mystate"), Map.of(), false)
                .schedule(user, List.of(minion1.getId(), minion2.getId()), new Date(), chain);

        assertEquals(2, actions.size());
        assertEquals(1, chain.getEntries().stream().map(ActionChainEntry::getSortOrder).distinct().count());
        assertTrue(actions.stream().allMatch(a -> ActionTypeEnum.TYPE_APPLY_STATES.equalsType(a.getActionType())));
    }

    @Test
    public void testScheduleScript() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        SystemManager.giveCapability(minion.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);
        ActionChain chain = createChain();

        ScriptRunAction action = (ScriptRunAction) new ScriptPayload("my script", "#!/bin/sh\necho hello",
                "nobody", "users", 300L, true).schedule(user, List.of(minion.getId()), new Date(), chain)
                .iterator().next();

        assertEquals("my script", action.getName());
        assertEquals("#!/bin/sh\necho hello", action.getScriptActionDetails().getScriptContents());
        assertEquals("nobody", action.getScriptActionDetails().getUsername());
        assertEquals("users", action.getScriptActionDetails().getGroupname());
        assertEquals(300L, action.getScriptActionDetails().getTimeout());
        assertTrue(action.getScriptActionDetails().isUseTransactionalUpdate());
    }

    @Test
    public void testScheduleHighstateAndReboot() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChain chain = createChain();

        Action highstate = new HighstatePayload().schedule(user, List.of(minion.getId()), new Date(), chain)
                .iterator().next();
        Action reboot = new RebootPayload().schedule(user, List.of(minion.getId()), new Date(), chain)
                .iterator().next();

        assertEquals("Apply highstate", highstate.getName());
        assertTrue(ActionTypeEnum.TYPE_REBOOT.equalsType(reboot.getActionType()));
        assertEquals(2, chain.getEntries().stream().map(ActionChainEntry::getSortOrder).distinct().count());
    }

    @Test
    public void testSchedulePackages() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChain chain = createChain();

        Action install = new PackagesPayload(Mode.INSTALLED, List.of(RPM))
                .schedule(user, List.of(minion.getId()), new Date(), chain).iterator().next();
        Action remove = new PackagesPayload(Mode.REMOVED, List.of(RPM))
                .schedule(user, List.of(minion.getId()), new Date(), chain).iterator().next();
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();

        assertTrue(ActionTypeEnum.TYPE_PACKAGES_UPDATE.equalsType(
                ActionFactory.lookupById(install.getId()).getActionType()));
        assertTrue(ActionTypeEnum.TYPE_PACKAGES_REMOVE.equalsType(
                ActionFactory.lookupById(remove.getId()).getActionType()));
        PackageActionDetails details = ((PackageAction) ActionFactory.lookupById(install.getId()))
                .getDetails().iterator().next();
        assertEquals("mypackage", details.getPackageName().getName());
        assertEquals("x86_64", details.getArch().getLabel());
        assertNull(details.getEvr().getEpoch());
        assertEquals("1.0", details.getEvr().getVersion());
        assertEquals("1", details.getEvr().getRelease());
    }

    @Test
    public void testSchedulePackagesWithoutArchitectureAndVersion() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChain chain = createChain();

        Action install = new PackagesPayload(Mode.INSTALLED, List.of(new PackageItem("vim", null, null, null, null),
                new PackageItem("curl", "amd64", null, "8.0", null),
                new PackageItem("git", "x86_64", null, null, null)))
                .schedule(user, List.of(minion.getId()), new Date(), chain).iterator().next();
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();

        Map<String, PackageActionDetails> details = ((PackageAction) ActionFactory.lookupById(install.getId()))
                .getDetails().stream().collect(Collectors.toMap(d -> d.getPackageName().getName(), d -> d));
        assertNull(details.get("vim").getArch());
        assertNull(details.get("vim").getEvr());
        assertEquals(List.of("vim", "", ""), details.get("vim").toSaltPackage());
        // a missing release is stored as the dummy release
        assertEquals("X", details.get("curl").getEvr().getRelease());
        assertEquals(List.of("curl", "amd64", "8.0"), details.get("curl").toSaltPackage());
        assertEquals(List.of("git", "x86_64", ""), details.get("git").toSaltPackage());
        assertNull(details.get("git").getEvr());

        // the Salt calls and the history of the action cope with the missing values
        PackageUpdateAction updateAction = (PackageUpdateAction) ActionFactory.lookupById(install.getId());
        assertEquals(1, updateAction.getSaltCalls(List.of(new MinionSummary(minion))).size());
        assertTrue(updateAction.getHistoryDetails(minion, user).contains("<li>vim</li>"));
        assertEquals(List.of("vim"), ActionManager.getPackageList(install.getId(), null).stream()
                .map(row -> (String) row.get("nvre")).filter(nvre -> nvre.startsWith("vim")).toList());
        assertEquals(3, ActionManager.getPackageList(install.getId(), null).size());
    }

    @Test
    public void testScheduleRemoveWithoutArchitectureAndVersion() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);

        Action remove = new PackagesPayload(Mode.REMOVED, List.of(new PackageItem("vim", null, null, null, null)))
                .schedule(user, List.of(minion.getId()), new Date(), createChain()).iterator().next();
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();

        PackageRemoveAction removeAction = (PackageRemoveAction) ActionFactory.lookupById(remove.getId());
        assertEquals(1, removeAction.getSaltCalls(List.of(new MinionSummary(minion))).size());
    }

    @Test
    public void testScheduleLatestPackages() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        ActionChain chain = createChain();

        Action latest = new PackagesPayload(Mode.LATEST, List.of(new PackageItem("vim", null, null, null, null),
                new PackageItem("curl", "amd64-deb", null, null, null)))
                .schedule(user, List.of(minion.getId()), new Date(), chain).iterator().next();

        ApplyStatesActionDetails details = ((ApplyStatesAction) latest).getDetails();
        assertEquals(List.of("packages.pkglatest"), details.getMods());
        assertEquals(List.of(List.of("vim", ""), List.of("curl", "amd64")),
                details.getPillarsMap().orElseThrow().get("param_pkgs"));
    }

    private ActionChain createChain() {
        return ActionChainFactory.createActionChain(TestUtils.randomString(), user);
    }
}
