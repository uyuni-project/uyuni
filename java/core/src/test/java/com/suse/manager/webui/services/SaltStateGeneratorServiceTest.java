/*
 * Copyright (c) 2016 SUSE LLC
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

import static com.suse.manager.webui.services.SaltConstants.SALT_CONFIG_STATES_DIR;
import static com.suse.manager.webui.services.SaltConstants.SALT_PACKAGES_STATES_DIR;
import static com.suse.manager.webui.services.SaltConstants.SALT_SERVER_STATE_FILE_PREFIX;
import static com.suse.manager.webui.utils.SaltFileUtils.defaultExtension;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.conf.Config;
import com.redhat.rhn.domain.config.ConfigChannel;
import com.redhat.rhn.domain.image.ImageInfo;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.rhnpackage.PackageTest;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerConstants;
import com.redhat.rhn.domain.server.ServerGroup;
import com.redhat.rhn.domain.server.ServerGroupTest;
import com.redhat.rhn.domain.state.PackageState;
import com.redhat.rhn.domain.state.PackageStates;
import com.redhat.rhn.domain.state.ServerStateRevision;
import com.redhat.rhn.domain.state.StateFactory;
import com.redhat.rhn.domain.state.VersionConstraints;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.ConfigTestUtils;
import com.redhat.rhn.testing.ImageTestUtils;
import com.redhat.rhn.testing.TestUtils;

import com.suse.manager.reactor.messaging.ApplyStatesEventMessage;

import org.apache.commons.codec.digest.DigestUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.FileInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Tests for {@link SaltStateGeneratorService}
 */
public class SaltStateGeneratorServiceTest extends BaseTestCaseWithUser {

    @BeforeEach
    public void setUp() throws Exception {
        Config.get().setString("server.secret_key",
                DigestUtils.sha256Hex(TestUtils.randomString()));
    }

    @Test
    public void testGenerateServerConfigState() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);

        ServerStateRevision serverRev = new ServerStateRevision();
        serverRev.setServer(minion);

        ConfigChannel channel1 = ConfigTestUtils.createConfigChannel(user.getOrg(),
                "Channel 1", "cfg-channel-1");
        ConfigChannel channel2 = ConfigTestUtils.createConfigChannel(user.getOrg(),
                "Channel 2", "cfg-channel-2");

        serverRev.getConfigChannels().add(channel1);
        serverRev.getConfigChannels().add(channel2);

        SaltStateGeneratorService.INSTANCE.generateConfigState(serverRev);

        Path filePath = tmpSaltRoot.resolve(SALT_CONFIG_STATES_DIR)
                .resolve(defaultExtension(SALT_SERVER_STATE_FILE_PREFIX +
                        minion.getMachineId()));

        assertTrue(Files.exists(filePath));

        Map<String, Object> map;
        try (FileInputStream fi = new FileInputStream(filePath.toFile())) {
            map = new Yaml().loadAs(fi, Map.class);
        }
        assertTrue(map.containsKey("include"));
        List<String> includes = (List<String>)map.get("include");
        assertTrue(includes.contains(
                ConfigChannelSaltManager.getInstance().getChannelStateName(channel1)));
        assertTrue(includes.contains(
                ConfigChannelSaltManager.getInstance().getChannelStateName(channel2)));
    }

    @Test
    public void testRegenerateConfigStates() throws Exception {
        Server minion1 = MinionServerFactoryTest.createTestMinionServer(user);
        Server minion2 = MinionServerFactoryTest.createTestMinionServer(user);

        // Prepare input
        ConfigChannel channel1 = ConfigTestUtils.createConfigChannel(user.getOrg(),
                "Channel 1", "cfg-channel-1");
        ConfigChannel channel2 = ConfigTestUtils.createConfigChannel(user.getOrg(),
                "Channel 2", "cfg-channel-2");

        ServerStateRevision minion1Revision = new ServerStateRevision(minion1);
        minion1Revision.getConfigChannels().add(channel1);
        minion1Revision.getConfigChannels().add(channel2);

        ServerStateRevision minion2Revision = new ServerStateRevision(minion2);
        minion2Revision.getConfigChannels().add(channel1);

        StateFactory.save(minion1Revision);
        StateFactory.save(minion2Revision);
        StateFactory.getSession().flush();

        SaltStateGeneratorService.INSTANCE.generateConfigState(minion1Revision);
        SaltStateGeneratorService.INSTANCE.generateConfigState(minion2Revision);

        Path minion1StateFile = tmpSaltRoot.resolve(SALT_CONFIG_STATES_DIR).resolve(
                defaultExtension(SALT_SERVER_STATE_FILE_PREFIX + minion1.getMachineId()));
        Path minion2StateFile = tmpSaltRoot.resolve(SALT_CONFIG_STATES_DIR).resolve(
                defaultExtension(SALT_SERVER_STATE_FILE_PREFIX + minion2.getMachineId()));

        byte[] min1InitialContent = Files.readAllBytes(minion1StateFile);
        byte[] min2InitialContent = Files.readAllBytes(minion2StateFile);

        channel1.setLabel("cfg-channel-1-upd");
        channel2.setLabel("cfg-channel-2-upd");

        // Execute
        SaltStateGeneratorService.INSTANCE.regenerateConfigStates(channel2);
        byte[] min1FinalContent = Files.readAllBytes(minion1StateFile);
        byte[] min2FinalContent = Files.readAllBytes(minion2StateFile);

        // Assert file modification times
        // State file for minion 1 should be regenerated
        assertFalse(Arrays.equals(min1InitialContent, min1FinalContent));
        // State file for minion 1 should NOT be regenerated
        assertArrayEquals(min2InitialContent, min2FinalContent);

        // Assert file contents
        Map<String, Object> map;
        try (FileInputStream fi = new FileInputStream(minion1StateFile.toFile())) {
            map = new Yaml().loadAs(fi, Map.class);
        }
        assertTrue(map.containsKey("include"));
        List<String> includes = (List<String>)map.get("include");
        assertEquals(2, includes.size());
        assertTrue(includes.contains(
                ConfigChannelSaltManager.getInstance().getChannelStateName(channel1)));
        assertTrue(includes.contains(
                ConfigChannelSaltManager.getInstance().getChannelStateName(channel2)));
    }

    @Test
    public void testImageSyncedPillar() {
        ServerGroup group = ServerGroupTest.createTestServerGroup(user.getOrg(), null);
        ImageInfo img1 = ImageTestUtils.createImageInfo("ImageTest", "8.0.0", user);
        img1.setRevisionNumber(1);

        String category = "SyncedImage" + img1.getId();
        SaltStateGeneratorService.INSTANCE.createImageSyncedPillar(group, "ImageTest", "8.0.0-1");

        Map<String, Object> map = group.getPillarByCategory(category).get().getPillar();

        assertTrue(map.containsKey("images"));
        Map<String, Object> images = (Map<String, Object>)map.get("images");
        assertTrue(images.containsKey("ImageTest"));
        Map<String, Object> image = (Map<String, Object>)images.get("ImageTest");
        assertTrue(image.containsKey("8.0.0-1"));
        Map<String, Object> version = (Map<String, Object>)image.get("8.0.0-1");
        assertTrue(version.containsKey("synced"));

        SaltStateGeneratorService.INSTANCE.removeImageSyncedPillar(group, "ImageTest", "8.0.0-1");
        assertFalse(group.getPillarByCategory(category).isPresent());
    }
    @Test
    public void testLegacyImageSyncedPillar() {
        ServerGroup group = ServerGroupTest.createTestServerGroup(user.getOrg(), null);

        SaltStateGeneratorService.INSTANCE.createImageSyncedPillar(group, "ImageName", "1.0.0");

        Map<String, Object> map = group.getPillarByCategory("LegacySyncedImage-ImageName-1.0.0").get().getPillar();

        assertTrue(map.containsKey("images"));
        Map<String, Object> images = (Map<String, Object>)map.get("images");
        assertTrue(images.containsKey("ImageName"));
        Map<String, Object> image = (Map<String, Object>)images.get("ImageName");
        assertTrue(image.containsKey("1.0.0"));
        Map<String, Object> version = (Map<String, Object>)image.get("1.0.0");
        assertTrue(version.containsKey("synced"));

        SaltStateGeneratorService.INSTANCE.removeImageSyncedPillar(group, "ImageName", "1.0.0");
        assertFalse(group.getPillarByCategory("LegacySyncedImage-ImageName-1.0.0").isPresent());
    }

    @Test
    public void testGenerateServerPackageStateWhenSuseMinionExpectPackagesByStateWithZypperRequire()
            throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        minion.setOsFamily(ServerConstants.OS_FAMILY_SUSE);
        Package installed = PackageTest.createTestPackage(user.getOrg());
        Package latest = PackageTest.createTestPackage(user.getOrg());
        Package removed = PackageTest.createTestPackage(user.getOrg());
        savePackageStates(minion,
                packageState(installed, PackageStates.INSTALLED, VersionConstraints.ANY),
                packageState(latest, PackageStates.INSTALLED, VersionConstraints.LATEST),
                packageState(removed, PackageStates.REMOVED, VersionConstraints.ANY));

        SaltStateGeneratorService.INSTANCE.generateServerPackageState(minion);

        Map<String, Object> sls = loadPackageSls(minion);
        assertEquals(List.of(ApplyStatesEventMessage.CHANNELS), sls.get("include"));
        List<Map<String, String>> require =
                List.of(Map.of("file", "/etc/zypp/repos.d/susemanager:channels.repo"));

        Map<String, Object> pkgInstalled = packageArgs(sls, "pkg_installed", "pkg.installed");
        assertEquals(List.of(installed.getPackageName().getName()), pkgInstalled.get("pkgs"));
        assertEquals(require, pkgInstalled.get("require"));

        Map<String, Object> pkgLatest = packageArgs(sls, "pkg_latest", "pkg.latest");
        assertEquals(List.of(latest.getPackageName().getName()), pkgLatest.get("pkgs"));
        assertEquals(require, pkgLatest.get("require"));

        Map<String, Object> pkgRemoved = packageArgs(sls, "pkg_removed", "pkg.removed");
        assertEquals(List.of(removed.getPackageName().getName()), pkgRemoved.get("pkgs"));
        assertEquals(require, pkgRemoved.get("require"));
    }

    @Test
    public void testGenerateServerPackageStateWhenRedHatMinionExpectYumRequire() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        minion.setOsFamily(ServerConstants.OS_FAMILY_REDHAT);
        Package installed = PackageTest.createTestPackage(user.getOrg());
        savePackageStates(minion, packageState(installed, PackageStates.INSTALLED, VersionConstraints.ANY));

        SaltStateGeneratorService.INSTANCE.generateServerPackageState(minion);

        Map<String, Object> sls = loadPackageSls(minion);
        List<Map<String, String>> require =
                List.of(Map.of("file", "/etc/yum.repos.d/susemanager:channels.repo"));
        assertEquals(require, packageArgs(sls, "pkg_installed", "pkg.installed").get("require"));
        assertEquals(require, packageArgs(sls, "pkg_latest", "pkg.latest").get("require"));
        assertEquals(require, packageArgs(sls, "pkg_removed", "pkg.removed").get("require"));
    }

    @Test
    public void testGenerateServerPackageStateWhenNoPackageStatesExpectEmptyPackageLists() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        minion.setOsFamily(ServerConstants.OS_FAMILY_SUSE);

        SaltStateGeneratorService.INSTANCE.generateServerPackageState(minion);

        Map<String, Object> sls = loadPackageSls(minion);
        assertEquals(List.of(ApplyStatesEventMessage.CHANNELS), sls.get("include"));
        assertEquals(List.of(), packageArgs(sls, "pkg_installed", "pkg.installed").get("pkgs"));
        assertEquals(List.of(), packageArgs(sls, "pkg_latest", "pkg.latest").get("pkgs"));
        assertEquals(List.of(), packageArgs(sls, "pkg_removed", "pkg.removed").get("pkgs"));
    }

    private static PackageState packageState(Package pkg, PackageStates state, VersionConstraints constraint) {
        PackageState packageState = new PackageState();
        packageState.setName(pkg.getPackageName());
        packageState.setPackageState(state);
        packageState.setVersionConstraint(constraint);
        return packageState;
    }

    private void savePackageStates(MinionServer minion, PackageState... packageStates) {
        ServerStateRevision revision = new ServerStateRevision(minion);
        revision.setCreator(user);
        for (PackageState packageState : packageStates) {
            packageState.setStateRevision(revision);
            revision.addPackageState(packageState);
        }
        StateFactory.save(revision);
    }

    private Map<String, Object> loadPackageSls(MinionServer minion) throws Exception {
        Path filePath = tmpSaltRoot.resolve(SALT_PACKAGES_STATES_DIR)
                .resolve(SaltStateGeneratorService.INSTANCE.getPackagesSlsName(minion.getMachineId()));
        try (FileInputStream fi = new FileInputStream(filePath.toFile())) {
            return new Yaml().loadAs(fi, Map.class);
        }
    }

    // returns the state argument entry holding "pkgs" (and "require", when present)
    private static Map<String, Object> packageArgs(Map<String, Object> sls, String stateId, String function) {
        Map<String, Object> state = (Map<String, Object>) sls.get(stateId);
        List<Map<String, Object>> args = (List<Map<String, Object>>) state.get(function);
        return args.stream().filter(arg -> arg.containsKey("pkgs")).findFirst().orElseThrow();
    }

}
