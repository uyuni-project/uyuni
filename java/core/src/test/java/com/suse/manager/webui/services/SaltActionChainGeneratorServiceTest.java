/*
 * Copyright (c) 2018 SUSE LLC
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

package com.suse.manager.webui.services;

import static com.suse.manager.webui.services.SaltActionChainGeneratorService.ACTIONCHAIN_SLS_FOLDER;
import static com.suse.manager.webui.services.SaltActionChainGeneratorService.ACTION_STATE_ID_PREFIX;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.action.ActionChainFactory;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.MinionSummary;
import com.redhat.rhn.domain.server.ServerConstants;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.IsolatedSaltPath;
import com.redhat.rhn.testing.SaltDirectoryType;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UseIsolatedSaltDirectories;

import com.suse.manager.webui.utils.SaltModuleRun;
import com.suse.manager.webui.utils.SaltState;
import com.suse.manager.webui.utils.SaltSystemReboot;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

@UseIsolatedSaltDirectories
public class SaltActionChainGeneratorServiceTest extends BaseTestCaseWithUser {

    @IsolatedSaltPath(directory = SaltDirectoryType.STATE_FILES)
    private Path stateFilesPath;

    @Test
    public void testCreateActionChainSLSFilesOneChunk() throws Exception {
        String label = TestUtils.randomString();

        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);

        MinionServer minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        SystemManager.giveCapability(minion1.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);

        MinionSummary minionSummary1 = new MinionSummary(minion1);

        List<SaltState> states = new ArrayList<>();
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 1,
                "state.apply",
                1,
                singletonMap("mods", "remotecommands"),
                singletonMap("pillar",
                        // Use a TreeMap to keep the keys order or they may break the assert
                        new TreeMap<String, String>() {{
                                put("mgr_remote_cmd_script", "salt://scripts/script_1.sh");
                                put("mgr_remote_cmd_runas", "foobar");
                        }}
                )
        ));
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 2,
                "state.apply",
                2,
                null,
                null
        ));

        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();
        service.createActionChainSLSFiles(actionChain, minionSummary1, states, Optional.empty());

        String fileContent = FileUtils.readFileToString(stateFilesPath.resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 1))
            .toFile(),
            StandardCharsets.UTF_8
        );
        assertEquals(("""
                        mgr_actionchain_131_action_1_chunk_1:
                            module.run:
                            -   name: state.apply
                            -   mods: remotecommands
                            -   kwargs:
                                    pillar:
                                        mgr_remote_cmd_runas: foobar
                                        mgr_remote_cmd_script: salt://scripts/script_1.sh
                        mgr_actionchain_131_action_2_chunk_1:
                            module.run:
                            -   name: state.apply
                            -   require:
                                -   module: mgr_actionchain_131_action_1_chunk_1
                        """
                        ).replaceAll("131", actionChain.getId() + ""),
                fileContent);

        assertFalse(Files.exists(stateFilesPath.resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 2))
        ));
    }

    @Test
    public void testCreateActionChainSLSFilesTwoChunks() throws Exception {
        String label = TestUtils.randomString();

        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);

        MinionServer minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        MinionSummary minionSummary1 = new MinionSummary(minion1);

        SystemManager.giveCapability(minion1.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);

        List<SaltState> states = new ArrayList<>();
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 1,
                "state.apply",
                1,
                singletonMap("mods", "remotecommands"),
                singletonMap("pillar",
                        // Use a TreeMap to keep the keys order or they may break the assert
                        new TreeMap<String, String>() {{
                                put("mgr_remote_cmd_script", "salt://scripts/script_1.sh");
                                put("mgr_remote_cmd_runas", "foobar");
                        }}
                )
        ));
        states.add(new SaltSystemReboot(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 2,
                2,
                1
        ));
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 3,
                "state.apply",
                3,
                null,
                null
        ));

        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();
        service.createActionChainSLSFiles(actionChain, minionSummary1, states, Optional.empty());

        String fileContent = FileUtils
                .readFileToString(stateFilesPath
                        .resolve(ACTIONCHAIN_SLS_FOLDER)
                        .resolve(service
                                .getActionChainSLSFileName(actionChain.getId(), minionSummary1, 1))
                        .toFile());
        assertEquals(("""
                        mgr_actionchain_131_action_1_chunk_1:
                            module.run:
                            -   name: state.apply
                            -   mods: remotecommands
                            -   kwargs:
                                    pillar:
                                        mgr_remote_cmd_runas: foobar
                                        mgr_remote_cmd_script: salt://scripts/script_1.sh
                        mgr_actionchain_131_action_2_chunk_1:
                            module.run:
                            -   name: system.reboot
                            -   at_time: 1
                            -   require:
                                -   module: mgr_actionchain_131_action_1_chunk_1
                        schedule_next_chunk:
                            module.run:
                            -   name: mgractionchains.next
                            -   actionchain_id: 131
                            -   chunk: 2
                            -   next_action_id: 3
                            -   require:
                                -   module: mgr_actionchain_131_action_2_chunk_1
                        """
                        ).replaceAll("131", actionChain.getId() + ""),
                fileContent);
        fileContent = FileUtils.readFileToString(stateFilesPath.resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 2))
            .toFile(),
            StandardCharsets.UTF_8
        );
        assertEquals(("""
                        mgr_actionchain_131_action_3_chunk_2:
                            module.run:
                            -   name: state.apply
                        """).replaceAll("131", actionChain.getId() + ""), fileContent);
    }

    @Test
    public void testCreateActionChainSLSFilesOneChunksTransactionalUpdate() throws Exception {
        String label = TestUtils.randomString();

        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);

        MinionServer minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        minion1.setOs(ServerConstants.SLEMICRO);
        minion1.setRelease("5.5");
        MinionSummary minionSummary1 = new MinionSummary(minion1);

        SystemManager.giveCapability(minion1.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);

        List<SaltState> states = new ArrayList<>();
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 1,
                "state.apply",
                1,
                singletonMap("mods", "remotecommands"),
                singletonMap("pillar",
                        // Use a TreeMap to keep the keys order or they may break the assert
                        new TreeMap<String, String>() {{
                                put("mgr_remote_cmd_script", "salt://scripts/script_1.sh");
                                put("mgr_remote_cmd_runas", "foobar");
                        }}
                )
        ));
        states.add(new SaltSystemReboot(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 2,
                2,
                1
        ));

        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();
        service.createActionChainSLSFiles(actionChain, minionSummary1, states, Optional.empty());

        String fileContent = FileUtils.readFileToString(stateFilesPath.resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 1))
            .toFile(),
            StandardCharsets.UTF_8
        );
        assertEquals(("""
                        mgr_actionchain_131_action_1_chunk_1:
                            module.run:
                            -   name: state.apply
                            -   mods: remotecommands
                            -   kwargs:
                                    pillar:
                                        mgr_remote_cmd_runas: foobar
                                        mgr_remote_cmd_script: salt://scripts/script_1.sh
                        schedule_next_chunk:
                            module.run:
                            -   name: mgractionchains.clean
                            -   actionchain_id: 131
                            -   current_action_id: 2
                            -   reboot_required: true
                        """
                ).replaceAll("131", actionChain.getId() + ""),
                fileContent);
    }

    @Test
    public void testCreateActionChainSLSFilesTwoChunksTransactionalUpdate() throws Exception {
        String label = TestUtils.randomString();

        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);

        MinionServer minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        minion1.setOs(ServerConstants.SLEMICRO);
        minion1.setRelease("6.0");
        MinionSummary minionSummary1 = new MinionSummary(minion1);

        SystemManager.giveCapability(minion1.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);

        List<SaltState> states = new ArrayList<>();
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 1,
                "state.apply",
                1,
                singletonMap("mods", "remotecommands"),
                singletonMap("pillar",
                        // Use a TreeMap to keep the keys order or they may break the assert
                        new TreeMap<String, String>() {{
                                put("mgr_remote_cmd_script", "salt://scripts/script_1.sh");
                                put("mgr_remote_cmd_runas", "foobar");
                        }}
                )
        ));
        states.add(new SaltSystemReboot(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 2,
                2,
                1
        ));
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 3,
                "state.apply",
                3,
                null,
                null
        ));

        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();
        service.createActionChainSLSFiles(actionChain, minionSummary1, states, Optional.empty());

        String fileContent = FileUtils.readFileToString(stateFilesPath.resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 1))
            .toFile(),
            StandardCharsets.UTF_8
        );
        assertEquals(("""
                        mgr_actionchain_131_action_1_chunk_1:
                            module.run:
                            -   name: state.apply
                            -   mods: remotecommands
                            -   kwargs:
                                    pillar:
                                        mgr_remote_cmd_runas: foobar
                                        mgr_remote_cmd_script: salt://scripts/script_1.sh
                        schedule_next_chunk:
                            module.run:
                            -   name: mgractionchains.next
                            -   actionchain_id: 131
                            -   chunk: 2
                            -   next_action_id: 3
                            -   current_action_id: 2
                            -   reboot_required: true
                            -   require:
                                -   module: mgr_actionchain_131_action_1_chunk_1
                        """
                ).replaceAll("131", actionChain.getId() + ""),
                fileContent);
        fileContent = FileUtils.readFileToString(stateFilesPath
            .resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 2))
            .toFile(),
            StandardCharsets.UTF_8
        );
        assertEquals(("""
                        mgr_actionchain_131_action_3_chunk_2:
                            module.run:
                            -   name: state.apply
                        """
                ).replaceAll("131", actionChain.getId() + ""), fileContent);
    }


    @Test
    public void testCreateActionChainSLSFilesSaltUpgrade() throws Exception {
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);

        MinionServer minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        MinionSummary minionSummary1 = new MinionSummary(minion1);
        SystemManager.giveCapability(minion1.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);

        List<SaltState> states = new ArrayList<>();
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 1,
                "state.apply",
                1,
                singletonMap("mods", Arrays.asList("packages.pkginstall")),
                singletonMap("pillar",
                        singletonMap("param_pkgs",
                            Arrays.asList(
                                    Arrays.asList("salt", "x86_64", "2018.3.0-4.1"),
                                    Arrays.asList("salt-minion", "x86_64", "2018.3.0-4.1")
                            )
                        )
                )
        ));

        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();
        service.createActionChainSLSFiles(actionChain, minionSummary1, states, Optional.empty());

        String fileContent = FileUtils.readFileToString(stateFilesPath.resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 1))
            .toFile(),
            StandardCharsets.UTF_8
        );

        assertEquals(("""
                        schedule_next_chunk:
                            module.run:
                            -   name: mgractionchains.next
                            -   actionchain_id: 142
                            -   chunk: 2
                        mgr_actionchain_142_action_1_chunk_1:
                            module.run:
                            -   name: state.apply
                            -   mods:
                                - packages.pkginstall
                            -   kwargs:
                                    pillar:
                                        param_pkgs:
                                        -   - salt
                                            - x86_64
                                            - 2018.3.0-4.1
                                        -   - salt-minion
                                            - x86_64
                                            - 2018.3.0-4.1
                        clean_action_chain_if_previous_failed:
                            module.run:
                            -   name: mgractionchains.clean
                            -   onfail:
                                -   module: mgr_actionchain_142_action_1_chunk_1
                        force_restart_if_needed:
                            cmd.script:
                            -   source: salt://actionchains/force_restart_minion.sh
                            -   require:
                                -   module: mgr_actionchain_142_action_1_chunk_1
                        """
                        ).replaceAll("142", actionChain.getId() + ""),
                fileContent);

        fileContent = FileUtils.readFileToString(stateFilesPath.resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 2))
            .toFile(),
            StandardCharsets.UTF_8
        );

        assertEquals(("""
                        pkg_installed:
                            pkg.installed:
                            -   refresh: true
                            -   pkgs:
                                -   salt.x86_64: 2018.3.0-4.1
                                -   salt-minion.x86_64: 2018.3.0-4.1
                        """
                        ), fileContent);
    }

    @Test
    public void testCreateActionChainSLSFilesVenvSaltMinionUpgrade() throws Exception {
        ActionChain actionChain = ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        MinionSummary minionSummary = new MinionSummary(MinionServerFactoryTest.createTestMinionServer(user));
        List<SaltState> states = new ArrayList<>();
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 1,
                "state.apply",
                1,
                singletonMap("mods", Arrays.asList("packages.pkginstall")),
                singletonMap("pillar", singletonMap("param_pkgs",
                        Arrays.asList(Arrays.asList("venv-salt-minion", "x86_64", "3006.0-1.1"))))));

        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();
        service.createActionChainSLSFiles(actionChain, minionSummary, states, Optional.empty());

        // like for salt: the upgrade ends its chunk with a restart of the minion, and a chunk checks the result
        String firstChunk = FileUtils.readFileToString(stateFilesPath.resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary, 1))
            .toFile(),
            StandardCharsets.UTF_8
        );
        assertTrue(firstChunk.contains("force_restart_if_needed"));
        assertTrue(stateFilesPath.resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary, 2))
            .toFile()
            .exists()
        );
    }

    @Test
    public void testSaltUpgradeDoesNotSplitSaltSshMinion() throws Exception {
        assertEquals(1, chunksOfSaltUpgrade("ssh-push", false));
    }

    @Test
    public void testSaltUpgradeDoesNotSplitTransactionalMinion() throws Exception {
        assertEquals(1, chunksOfSaltUpgrade("default", true));
    }

    @Test
    public void testSaltUpgradeSplitsRegularMinion() throws Exception {
        assertEquals(2, chunksOfSaltUpgrade("default", false));
    }

    private int chunksOfSaltUpgrade(String contactMethod, boolean transactional) throws Exception {
        ActionChain actionChain = ActionChainFactory.createActionChain(TestUtils.randomString(), user);
        MinionSummary minionSummary = new MinionSummary(1L, "minion", "1000010000", "machine", contactMethod,
                "os", transactional);
        List<SaltState> states = new ArrayList<>();
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 1,
                "state.apply",
                1,
                singletonMap("mods", Arrays.asList("packages.pkginstall")),
                singletonMap("pillar", singletonMap("param_pkgs",
                        Arrays.asList(Arrays.asList("salt", "x86_64", "3006.0-1.1"))))));

        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();
        int chunks = service.createActionChainSLSFiles(actionChain, minionSummary, states, Optional.empty())
                .get(minionSummary);
        assertEquals(chunks, service.getChunksPerMinion(singletonMap(minionSummary, states)).get(minionSummary));
        return chunks;
    }

    @Test
    public void testRemoveAllActionChainSLSFilesForMinion() throws Exception {
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);
        MinionServer minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        MinionSummary minionSummary1 = new MinionSummary(minion1);

        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();

        List<SaltState> states = new ArrayList<>();
        states.add(new SaltModuleRun(
            ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 1,
            "state.apply",
            1,
            Map.of("mods", "remotecommands"),
            Map.of("pillar", Map.of(
                "mgr_remote_cmd_script", "salt://scripts/script_1.sh",
                "mgr_remote_cmd_runas", "foobar"
            ))
        ));
        states.add(new SaltSystemReboot(
            ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 2,
            2,
            1
        ));
        states.add(new SaltModuleRun(
            "schedule_next_chunk",
            "mgractionchains.next",
            0,
            Map.of(),
            Map.of("pillar", Map.of(
                "actionchain_id:", "35",
                "chunk", "2",
                "next_action_id", "397",
                "ssh_extra_filerefs", "salt://scripts/script_1.sh,salt://scripts/script_3.sh,salt://channels," +
                    SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 2)
            ))
        ));
        states.add(new SaltModuleRun(
            ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 3,
            "state.apply",
            3,
            Map.of("mods", "remotecommands"),
            Map.of("pillar", Map.of(
                "mgr_remote_cmd_script", "salt://scripts/script_3.sh",
                "mgr_remote_cmd_runas", "foobar"
            ))
        ));

        File channels = stateFilesPath.resolve("channels").toFile();
        Path scriptsDir = stateFilesPath.resolve("scripts");
        File script1 = scriptsDir.resolve("script_1.sh").toFile();
        File script2 = scriptsDir.resolve("script_3.sh").toFile();

        FileUtils.touch(script1);
        FileUtils.touch(script2);
        FileUtils.touch(channels);

        service.createActionChainSLSFiles(actionChain, minionSummary1, states, Optional.empty());

        service.removeActionChainSLSFilesForMinion(minion1.getMachineId(), Optional.empty());

        Path sls1Path = stateFilesPath
            .resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 1));
        File sls1 = sls1Path.toFile();

        Path sls2Path = stateFilesPath
            .resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 2));
        File sls2 = sls2Path.toFile();

        assertFalse(sls1.exists());
        assertFalse(script1.exists());
        assertFalse(script2.exists());
        assertFalse(sls2.exists());
        assertTrue(channels.exists());
    }

    @Test
    public void testPkgInstallationSLSFiles() throws Exception {
        String label = TestUtils.randomString();
        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);

        MinionServer minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        MinionSummary minionSummary1 = new MinionSummary(minion1);
        SystemManager.giveCapability(minion1.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);

        List<SaltState> states = new ArrayList<>();
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 1,
                "state.apply",
                1,
                singletonMap("mods", Arrays.asList("packages.pkginstall")),
                singletonMap("pillar",
                        singletonMap("param_pkgs",
                            Arrays.asList(
                                    Arrays.asList("dummy-package", "0.1.2-3"),
                                    Arrays.asList("another-package", "4.3.2-1")
                            )
                        )
                )
        ));

        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();
        service.createActionChainSLSFiles(actionChain, minionSummary1, states, Optional.empty());

        String fileContent = FileUtils.readFileToString(stateFilesPath
            .resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 1))
            .toFile(),
            StandardCharsets.UTF_8
        );

        assertEquals(("""
                        mgr_actionchain_142_action_1_chunk_1:
                            module.run:
                            -   name: state.apply
                            -   mods:
                                - packages.pkginstall
                            -   kwargs:
                                    pillar:
                                        param_pkgs:
                                        -   - dummy-package
                                            - 0.1.2-3
                                        -   - another-package
                                            - 4.3.2-1
                        """
                ).replaceAll("142", actionChain.getId() + ""),
                fileContent);
    }

    @Test
    public void testParseActionChainStateId() {
        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();
        Optional<SaltActionChainGeneratorService.ActionChainStateId> result = service.parseActionChainStateId(
                "module_|-mgr_actionchain_144_action_854_chunk_1_|-state.apply_|-run");
        assertTrue(result.isPresent());
        assertEquals(result.get().getActionChainId(), 144);
        assertEquals(result.get().getActionId(), 854);
        assertEquals(result.get().getChunk(), 1);

        result = service.parseActionChainStateId(
                "module_|-mgr_actioncin_144_action_854_chunk_1_|-state.apply_|-run");
        assertFalse(result.isPresent());

        result = service.parseActionChainStateId(
                "module_|-mgr_actionchain_144_action_chunk_1_|-state.apply_|-run");
        assertFalse(result.isPresent());
    }

    @Test
    public void testRemoveActionChainSLSFiles() throws Exception {
        String label = TestUtils.randomString();

        ActionChain actionChain = ActionChainFactory.createActionChain(label, user);

        MinionServer minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        MinionSummary minionSummary1 = new MinionSummary(minion1);
        SystemManager.giveCapability(minion1.getId(), SystemManager.CAP_SCRIPT_RUN, 1L);

        Path scriptsDir = stateFilesPath.resolve("scripts");
        Files.createDirectory(scriptsDir);

        SaltActionChainGeneratorService service = new SaltActionChainGeneratorService();

        List<SaltState> states = new ArrayList<>();
        states.add(new SaltModuleRun(
                ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 1,
                "state.apply",
                1,
                singletonMap("mods", "remotecommands"),
                singletonMap("pillar",
                        new HashMap<String, String>() {{
                                put("mgr_remote_cmd_script", "salt://scripts/script_1.sh");
                                put("mgr_remote_cmd_runas", "foobar");
                        }}
                )
        ));
        states.add(new SaltModuleRun(ACTION_STATE_ID_PREFIX + actionChain.getId() + "_action_" + 2,
                "state.top",
                2,
                singletonMap("topfn",
                        service.getActionChainTopPath(actionChain.getId(), 2)),
                emptyMap()));
        String sls2Name = "salt://" + ACTIONCHAIN_SLS_FOLDER + "/" +
                service.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 2);
        states.add(new SaltModuleRun(
                "schedule_next_chunk",
                "mgractionchains.next",
                0,
                emptyMap(),
                singletonMap("pillar",
                        new HashMap<String, String>() {{
                                put("actionchain_id:", "35");
                                put("chunk", "2");
                                put("next_action_id", "397");
                                put("ssh_extra_filerefs", "salt://scripts/script_2.sh,salt://channels," + sls2Name);
                        }}
                )
        ));

        service.createActionChainSLSFiles(actionChain, minionSummary1, states, Optional.empty());

        File script1 = scriptsDir.resolve("script_1.sh").toFile();
        File script2 = scriptsDir.resolve("script_2.sh").toFile();
        String topFilename = service.getActionChainTopPath(actionChain.getId(), 2);
        File top = stateFilesPath.resolve(topFilename).toFile();
        File channels = scriptsDir.resolve("channels").toFile();
        File sls2 = stateFilesPath
            .resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 2))
            .toFile();
        FileUtils.touch(script1);
        FileUtils.touch(script2);
        FileUtils.touch(top);
        FileUtils.touch(channels);
        FileUtils.touch(sls2);

        Path sls1Path = stateFilesPath
            .resolve(ACTIONCHAIN_SLS_FOLDER)
            .resolve(SaltActionChainGeneratorService.getActionChainSLSFileName(actionChain.getId(), minionSummary1, 1));
        File sls1 = sls1Path.toFile();

        List<String> slsFileRefs = service.findFileRefsToDelete(sls1Path);
        assertEquals(2, slsFileRefs.size());
        assertTrue(slsFileRefs.contains("scripts/script_1.sh"));
        assertTrue(slsFileRefs.contains(topFilename));

        service.removeActionChainSLSFiles(actionChain.getId(), minion1.getMinionId(), 1, false);

        assertFalse(sls1.exists());
        assertFalse(script1.exists());
        assertFalse(top.exists());
        assertTrue(script2.exists());
        assertTrue(sls2.exists());
        assertTrue(channels.exists());
    }


}
