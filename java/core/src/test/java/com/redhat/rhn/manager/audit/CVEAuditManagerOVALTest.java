/*
 * Copyright (c) 2023 SUSE LLC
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

package com.redhat.rhn.manager.audit;

import static com.redhat.rhn.domain.rhnpackage.PackageNameTest.createTestPackageName;
import static com.redhat.rhn.testing.ErrataTestUtils.createLaterTestPackage;
import static com.redhat.rhn.testing.ErrataTestUtils.createTestChannel;
import static com.redhat.rhn.testing.ErrataTestUtils.createTestCve;
import static com.redhat.rhn.testing.ErrataTestUtils.createTestErrata;
import static com.redhat.rhn.testing.ErrataTestUtils.createTestInstalledPackage;
import static com.redhat.rhn.testing.ErrataTestUtils.createTestPackage;
import static com.redhat.rhn.testing.ErrataTestUtils.createTestServer;
import static com.redhat.rhn.testing.ErrataTestUtils.createTestUser;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.conf.Config;
import com.redhat.rhn.common.conf.ConfigDefaults;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.errata.Cve;
import com.redhat.rhn.domain.errata.Errata;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.rhnpackage.PackageEvrFactory;
import com.redhat.rhn.domain.rhnpackage.PackageExtraTagsKeys;
import com.redhat.rhn.domain.rhnpackage.PackageType;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.rhnpackage.PackageManagerTest;
import com.redhat.rhn.testing.BaseTestCase;
import com.redhat.rhn.testing.SaltTestCaseExtension;
import com.redhat.rhn.testing.TestUtils;

import com.suse.oval.OVALCachingFactory;
import com.suse.oval.OVALCleaner;
import com.suse.oval.OsFamily;
import com.suse.oval.ovaltypes.OvalRootType;
import com.suse.oval.parser.OvalTestUtils;
import com.suse.oval.vulnerablepkgextractor.VulnerablePackage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.IOException;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

// TODO: Test for when patch status is unknown
@ExtendWith(SaltTestCaseExtension.class)
public class CVEAuditManagerOVALTest extends BaseTestCase {
    public static final String CPE_OPENSUSE_LEAP_15_4 = "cpe:/o:opensuse:leap:15.4";
    public static final String CPE_DEBIAN_13 = "cpe:/o:debian:debian_linux:13";

    @Test
    void testDoAuditSystemNotAffected() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        Cve cve = createTestCve("CVE-2022-2991");

        extractAndSaveVulnerablePackages(ovalRoot);

        Set<Cve> cves = Set.of(cve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, cves);
        Channel channel = createTestChannel(user, errata);
        Set<Channel> channels = Set.of(channel);

        Server server = createTestServer(user, channels);
        server.setCpe("cpe:/o:opensuse:leap:15.5"); // Not Leap 15.4

        CVEAuditManager.populateCVEChannels();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.NOT_AFFECTED, systemAuditResult.getPatchStatus());
    }

    @Test
    @DisplayName("CVE audit correctly reports for a system with an applicable patch when OVAL has no CVE definition")
    void testCveAuditCorrectlyReportsForApplicablePatchWhenOvalHasNoCveDefinition() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        extractAndSaveVulnerablePackages(ovalRoot);

        //create a CVE known ONLY to a channel erratum
        String channelOnlyCveName = "CVE-1999-9999";
        Cve channelOnlyCve = createTestCve(channelOnlyCveName);
        assertFalse(OVALCachingFactory.canAuditCVE(channelOnlyCve.getName())); //unknown to OVAL
        assertTrue(CVEAuditManager.isCVEIdentifierUnknown(channelOnlyCve.getName())); // known to the channel

        Set<Cve> channelOnlyCves = Set.of(channelOnlyCve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, channelOnlyCves);
        Channel channel = createTestChannel(user, errata);
        Set<Channel> channels = Set.of(channel);

        // Server CPE matches the synced OVAL platform (Leap 15.4), and has an older vulnerable
        // package installed while the assigned channel + erratum provide the newer fixed package
        Server server = createTestServer(user, channels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);
        // create a server where to install a patched package
        Server patchedServer = createTestServer(user, channels);
        patchedServer.setCpe(CPE_OPENSUSE_LEAP_15_4);

        Package unpatchedPackage = createTestPackage(user, channel, "noarch",
                "milkyway-dummy", "0", "1.0", "1");
        Package patchedPackage = createTestPackage(user, errata, channel, "noarch",
                "milkyway-dummy", "0", "2.0", "1");

        createTestInstalledPackage(unpatchedPackage, server);
        createTestInstalledPackage(patchedPackage, patchedServer);

        CVEAuditManager.populateCVEChannels();

        List<CVEAuditManager.CVEPatchStatus> results =
                CVEAuditManager.listSystemsByPatchStatus(user, channelOnlyCve.getName()).toList();

        Map<Long, List<CVEAuditManager.CVEPatchStatus>> resultsBySystem =
                results.stream().collect(Collectors.groupingBy(CVEAuditManager.CVEPatchStatus::getSystemId));

        // oval audit outputs NOT_AFFECTED for server
        CVEAuditSystemBuilder auditWithOVALResultForServer =
                CVEAuditManagerOVAL.doAuditSystem(channelOnlyCve.getName(), results, server);
        assertEquals(PatchStatus.NOT_AFFECTED, auditWithOVALResultForServer.getPatchStatus());
        // oval audit outputs NOT_AFFECTED for patchedServer
        CVEAuditSystemBuilder auditWithOVALResultForPatchedServer =
                CVEAuditManagerOVAL.doAuditSystem(channelOnlyCve.getName(), results, patchedServer);
        assertEquals(PatchStatus.NOT_AFFECTED, auditWithOVALResultForPatchedServer.getPatchStatus());


        // channel audit outputs AFFECTED_FULL_PATCH_APPLICABLE for server
        CVEAuditSystemBuilder auditWithChannelsResultForServer =
                CVEAuditManager.doAuditSystem(server.getId(), resultsBySystem.get(server.getId()));
        assertEquals(PatchStatus.AFFECTED_FULL_PATCH_APPLICABLE, auditWithChannelsResultForServer.getPatchStatus());
        // channel audit outputs PATCHED for patchedServer
        CVEAuditSystemBuilder auditWithChannelsResultForPatchedServer =
                CVEAuditManager.doAuditSystem(patchedServer.getId(), resultsBySystem.get(patchedServer.getId()));
        assertEquals(PatchStatus.PATCHED, auditWithChannelsResultForPatchedServer.getPatchStatus());


        // Run the full CVE audit with OVAL enabled
        Config.get().setString(ConfigDefaults.CVE_AUDIT_ENABLE_OVAL_METADATA, "true");
        List<CVEAuditServer> auditServers = CVEAuditManagerOVAL.listSystemsByPatchStatus(
                user, channelOnlyCve.getName(), EnumSet.allOf(PatchStatus.class));

        // check the unpatched server for an applicable patch
        CVEAuditServer auditServer = auditServers.stream()
                .filter(result -> result.getId() == server.getId())
                .findFirst()
                .orElseThrow();

        // channel audit found and attached the fix channel and erratum
        TestUtils.assertNotEmpty(auditServer.getChannels());
        TestUtils.assertNotEmpty(auditServer.getErratas());

        // an applicable patch should be found for the server
        assertEquals(Set.of(ScanDataSource.CHANNELS), auditServer.getScanDataSources());
        assertEquals(PatchStatus.AFFECTED_FULL_PATCH_APPLICABLE, auditServer.getPatchStatus());


        // check the patched server for the channel patched package
        CVEAuditServer patchedAuditServer = auditServers.stream()
                .filter(result -> result.getId() == patchedServer.getId())
                .findFirst()
                .orElseThrow();

        // the patched server has already a patched package
        assertEquals(Set.of(ScanDataSource.CHANNELS), patchedAuditServer.getScanDataSources());
        assertEquals(PatchStatus.PATCHED, patchedAuditServer.getPatchStatus());
    }

    /**
     * If the system's OS is flagged as vulnerable based on OVAL, it doesn't necessarily mean that the system
     * is vulnerable. For example, if none of the vulnerable packages are installed on the system,
     * it means that the system is by definition NOT_AFFECTED.
     * This test verifies this scenario.
     */
    @Test
    void testDoAuditSystemNotAffectedWhenOSIsAffected() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        Cve cve = createTestCve("CVE-2022-2991");

        extractAndSaveVulnerablePackages(ovalRoot);

        Set<Cve> cves = Set.of(cve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, cves);
        Channel channel = createTestChannel(user, errata);
        Set<Channel> channels = Set.of(channel);

        Server server = createTestServer(user, channels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4); // openSUSE Leap 15.4, same as the affected OS in OVAL

        CVEAuditManager.populateCVEChannels();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.NOT_AFFECTED, systemAuditResult.getPatchStatus());
    }

    @Test
    void testDoAuditSystemPatched() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        Cve cve = createTestCve("CVE-2022-2991");

        extractAndSaveVulnerablePackages(ovalRoot);

        User user = createTestUser();

        Channel channel = createTestChannel(user);
        Set<Channel> channels = Set.of(channel);

        Server server = createTestServer(user, channels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);

        Package unpatched = createTestPackage(user, channel, "noarch");
        unpatched.setPackageName(createTestPackageName("kernel-debug-base"));
        Package patched = createLaterTestPackage(user, null, channel, unpatched,
                "0", "4.12.14", "150100.197.137.2");

        createTestInstalledPackage(patched, server);

        CVEAuditManager.populateCVEChannels();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.PATCHED, systemAuditResult.getPatchStatus());
    }

    @Test
    void testDoAuditSystemAffectedFullPatchAvailable() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        Cve cve = createTestCve("CVE-2022-2991");

        extractAndSaveVulnerablePackages(ovalRoot);

        Set<Cve> cves = Set.of(cve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, cves);
        Channel channel = createTestChannel(user, errata);
        Set<Channel> channels = Set.of(channel);

        Server server = createTestServer(user, channels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);

        Package unpatched = createTestPackage(user, channel, "noarch",
                "kernel-debug-base", "0", "4.12.13", "150100.197.137.2");

        // Add patched package to assigned channel
        createTestPackage(user, errata, channel, "noarch",
                "kernel-debug-base", "0", "4.12.14", "150100.197.137.2");

        createTestInstalledPackage(unpatched, server);

        CVEAuditManager.populateCVEChannels();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.AFFECTED_FULL_PATCH_APPLICABLE, systemAuditResult.getPatchStatus());
    }


    @Test
    void testDoAuditSystemAffectedPatchUnavailable() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-2.xml"));

        Cve cve = createTestCve("CVE-2008-2934");

        extractAndSaveVulnerablePackages(ovalRoot);

        Set<Cve> cves = Set.of(cve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, cves);
        Channel channel = createTestChannel(user, errata);
        Set<Channel> channels = Set.of(channel);

        Server server = createTestServer(user, channels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);

        Package affected = createTestPackage(user, channel, "noarch", "MozillaFirefox");
        createTestPackage(user, channel, "noarch", "MozillaFirefox-devel");

        createTestInstalledPackage(affected, server);

        CVEAuditManager.populateCVEChannels();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.AFFECTED_PATCH_UNAVAILABLE, systemAuditResult.getPatchStatus());
    }

    @Test
    void testDoAuditSystemAffectedPartialPatchAvailable() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-3.xml"));

        Cve cve = createTestCve("CVE-2008-2934");

        extractAndSaveVulnerablePackages(ovalRoot);

        Set<Cve> cves = Set.of(cve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, cves);
        Channel channel = createTestChannel(user, errata);
        Set<Channel> channels = Set.of(channel);

        Server server = createTestServer(user, channels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);

        // Only package 'MozillaFirefox' has a patch in the assigned channels
        createTestPackage(user, errata, channel, "noarch", "MozillaFirefox", "0", "2.4.0",
                "150400.1.12");

        Package unpatched1 =
                createTestPackage(user, channel, "noarch", "MozillaFirefox", "0", "2.3.0",
                        "150400.1.12");
        Package unpatched2 =
                createTestPackage(user, channel, "noarch", "MozillaFirefox-devel", "0",
                        "2.3.0", "150400.1.12");

        createTestInstalledPackage(unpatched1, server);
        createTestInstalledPackage(unpatched2, server);

        CVEAuditManager.populateCVEChannels();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.AFFECTED_PARTIAL_PATCH_APPLICABLE, systemAuditResult.getPatchStatus());
    }

    @Test
    void testDoAuditSystemAffectedPartialPatchAvailableFalsePositive() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-3.xml"));

        Cve cve = createTestCve("CVE-2008-2934");

        extractAndSaveVulnerablePackages(ovalRoot);

        Set<Cve> cves = Set.of(cve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, cves);
        Channel channel = createTestChannel(user, errata);
        Set<Channel> channels = Set.of(channel);

        Server server = createTestServer(user, channels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);

        createTestPackage(user, errata, channel, "noarch", "MozillaFirefox", "0", "2.4.0", "150400.1.12");
        Package unpatched =  createTestPackage(user, channel, "noarch", "MozillaFirefox", "0", "2.3.0", "150400.1.12");

        // The 'MozillaFirefox-devel' package is identified as vulnerable based on the OVAL data,
        // but it is not currently installed on the system.
        // Although 'MozillaFirefox-devel' does not have a patch available in the assigned channels,
        // the algorithm should return AFFECTED_FULL_PATCH_APPLICABLE instead of AFFECTED_PARTIAL_PATCH_APPLICABLE.
        // This decision is made because the 'MozillaFirefox' package,
        // which is installed, has a patch that can be applied.
        createTestPackage(user, channel, "noarch", "MozillaFirefox-devel");

        createTestInstalledPackage(unpatched, server);

        CVEAuditManager.populateCVEChannels();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.AFFECTED_FULL_PATCH_APPLICABLE, systemAuditResult.getPatchStatus());
    }

    @Test
    void testDoAuditSystemAffectedPatchInapplicable() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        Cve cve = createTestCve("CVE-2022-2991");

        extractAndSaveVulnerablePackages(ovalRoot);

        Set<Cve> cves = Set.of(cve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, cves);
        Channel channel = createTestChannel(user);

        // This channel is not assigned to server
        Channel otherChannel = createTestChannel(user, errata);
        Set<Channel> assignedChannels = Set.of(channel);
        Server server = createTestServer(user, assignedChannels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);

        Package unpatched = createTestPackage(user, channel, "noarch",
                "kernel-debug-base", "0", "4.12.13", "150100.197.137.2");

        // Patch exists in an unassigned channel
        createTestPackage(user, errata, otherChannel, "noarch",
                "kernel-debug-base", "0", "4.12.14", "150100.197.137.2");

        createTestInstalledPackage(unpatched, server);

        CVEAuditManager.populateCVEChannels();
        // We don't have to care about the internals of populateCVEChannels and weather it will assign otherChannel as
        // a relevant channel to server; we add it ourselves.
        RankedChannel otherChannelRanked = new RankedChannel(otherChannel.getId(), 0);
        Map<Server, List<RankedChannel>> relevantChannels = new HashMap<>();
        relevantChannels.put(server, List.of(otherChannelRanked));
        CVEAuditManager.insertRelevantServerChannels(relevantChannels);
        TestUtils.flushSession();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.AFFECTED_PATCH_INAPPLICABLE, systemAuditResult.getPatchStatus());
    }

    @Test
    void testDoAuditSystemAffectedPatchInapplicableSuccessorProduct() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        Cve cve = createTestCve("CVE-2022-2991");

        extractAndSaveVulnerablePackages(ovalRoot);

        Set<Cve> cves = Set.of(cve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, cves);
        Channel channel = createTestChannel(user);

        // This channel is not assigned to server
        Channel otherChannel = createTestChannel(user, errata);
        Set<Channel> assignedChannels = Set.of(channel);
        Server server = createTestServer(user, assignedChannels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);

        Package unpatched = createTestPackage(user, channel, "noarch",
                "kernel-debug-base", "0", "4.12.13", "150100.197.137.2");

        // Patch exists in an unassigned channel
        createTestPackage(user, errata, otherChannel, "noarch",
                "kernel-debug-base", "0", "4.12.14", "150100.197.137.2");

        createTestInstalledPackage(unpatched, server);

        CVEAuditManager.populateCVEChannels();
        // We set the rank to SUCCESSOR_PRODUCT_RANK_BOUNDARY in order to imply that it's a successor product
        // migration channel
        RankedChannel otherChannelRanked = new RankedChannel(otherChannel.getId(),
                CVEAuditManager.SUCCESSOR_PRODUCT_RANK_BOUNDARY);
        // We don't have to care about the internals of populateCVEChannels and weather it will assign otherChannel as
        // a relevant channel to server; we add it ourselves.
        Map<Server, List<RankedChannel>> relevantChannels = new HashMap<>();
        relevantChannels.put(server, List.of(otherChannelRanked));
        CVEAuditManager.insertRelevantServerChannels(relevantChannels);
        TestUtils.flushSession();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.AFFECTED_PATCH_INAPPLICABLE_SUCCESSOR_PRODUCT, systemAuditResult.getPatchStatus());
    }

    /**
     * Verify that bnc#833783 is fixed:
     * Test that irrelevant packages do not alter a system's PATCHED status
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testDoAuditSystemPatchedWithIrrelevantErrata() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        Cve cve = createTestCve("CVE-2022-2991");

        extractAndSaveVulnerablePackages(ovalRoot);

        Set<Cve> cves = Set.of(cve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, cves);
        Channel channel = createTestChannel(user, errata);
        Set<Channel> channels = Set.of(channel);

        Server server = createTestServer(user, channels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);

        Package unpatched = createTestPackage(user, channel, "noarch");
        unpatched.setPackageName(createTestPackageName("kernel-debug-base"));
        Package patched = createLaterTestPackage(user, errata, channel, unpatched,
                "0", "4.12.14", "150100.197.137.2");

        createTestInstalledPackage(patched, server);

        CVEAuditManager.populateCVEChannels();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.PATCHED, systemAuditResult.getPatchStatus());
    }

    @Test
    void testDoAuditSystemAffectedPatchUnavailableInUyuni() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        Cve cve = createTestCve("CVE-2022-2991");

        extractAndSaveVulnerablePackages(ovalRoot);

        User user = createTestUser();

        Channel channel = createTestChannel(user);

        Set<Channel> assignedChannels = Set.of(channel);
        Server server = createTestServer(user, assignedChannels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);

        // assigned channel contains an unpatched package
        Package unpatched = createTestPackage(user, channel, "noarch",
                "kernel-debug-base", "0", "4.12.13", "150100.197.137.2");

        createTestInstalledPackage(unpatched, server);

        CVEAuditManager.populateCVEChannels();

        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());

        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.AFFECTED_PATCH_UNAVAILABLE_IN_UYUNI, systemAuditResult.getPatchStatus());
    }

    @Test
    public void testListSystemsByPatchStatusUnknownCVE() {
        String unknownCVE = TestUtils.randomString().substring(0, 13);
        // Although we add the CVE to rhnCve, the exception should be still thrown because the CVE is not linked to any
        // OVAL vulnerability in the database .i.e. not present in suseOVALPlatformVulnerablePackage
        createTestCve(unknownCVE);

        User user = createTestUser();

        assertThrows(UnknownCVEIdentifierException.class,
                () -> CVEAuditManagerOVAL.listSystemsByPatchStatus(user, unknownCVE,
                        EnumSet.allOf(PatchStatus.class)));
    }

    @Test
    public void testListSystemsByPatchStatusKnownCVE() throws IOException, ClassNotFoundException {
        User user = createTestUser();

        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        Cve knownCve = createTestCve("CVE-2022-2991");

        extractAndSaveVulnerablePackages(ovalRoot);

        assertDoesNotThrow(() -> CVEAuditManagerOVAL.listSystemsByPatchStatus(user, knownCve.getName(),
                EnumSet.allOf(PatchStatus.class)));
    }

    @Test
    void testBatchAvailabilityMatchesIndividualChecks() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));
        extractAndSaveVulnerablePackages(ovalRoot);

        User user = createTestUser();
        Cve cve = createTestCve("CVE-2099-" + TestUtils.randomNumeric(7));
        Errata errata = createTestErrata(user, Set.of(cve));
        Channel channel = createTestChannel(user, errata);

        Server serverWithErrata = createTestServer(user, Set.of(channel));
        serverWithErrata.setCpe(CPE_OPENSUSE_LEAP_15_4);
        Server serverWithoutErrata = createTestServer(user);
        serverWithoutErrata.setCpe("cpe:/o:opensuse:leap:15.5");

        CVEAuditManager.populateCVEChannels();

        Set<Long> expectedServersWithErrata = user.getServers().stream()
                .filter(server -> OVALCachingFactory.checkChannelsErrataAvailability(server.getId()))
                .map(Server::getId)
                .collect(Collectors.toSet());

        assertEquals(Set.of(serverWithErrata.getId()), expectedServersWithErrata);
        assertEquals(expectedServersWithErrata, OVALCachingFactory.getServersWithErrata(user.getId()));
        assertTrue(OVALCachingFactory.getOVALPlatformCpes().contains(CPE_OPENSUSE_LEAP_15_4));
    }

    @Test
    void testBatchVulnerablePackagesAreGroupedByServer() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));
        extractAndSaveVulnerablePackages(ovalRoot);

        User user = createTestUser();
        Server firstServer = createTestServer(user);
        firstServer.setCpe(CPE_OPENSUSE_LEAP_15_4);
        Server secondServer = createTestServer(user);
        secondServer.setCpe(CPE_OPENSUSE_LEAP_15_4);

        Channel channel = createTestChannel(user);
        Package unpatched = createTestPackage(user, channel, "noarch");
        unpatched.setPackageName(createTestPackageName("kernel-debug-base"));
        Package installedPackage = createLaterTestPackage(user, null, channel, unpatched,
                "0", "4.12.14", "150100.197.137.2");
        createTestInstalledPackage(installedPackage, firstServer);
        Package unrelatedPackage = createTestPackage(user, channel, "noarch");
        unrelatedPackage.setPackageName(createTestPackageName("unrelated-package"));
        createTestInstalledPackage(unrelatedPackage, secondServer);
        TestUtils.flushSession();

        Map<Long, List<VulnerablePackage>> packagesByServer =
                OVALCachingFactory.getVulnerablePackagesByProductAndCve(
                        Set.of(firstServer.getId(), secondServer.getId()), "CVE-2022-2991");

        assertEquals(1, packagesByServer.size());
        assertTrue(packagesByServer.containsKey(firstServer.getId()));
        assertFalse(packagesByServer.containsKey(secondServer.getId()));
        assertEquals(List.of("kernel-debug-base"), packagesByServer.get(firstServer.getId()).stream()
                .map(VulnerablePackage::getName).toList());
    }

    @Test
    void testListSystemsByPatchStatusMatchesCpeInEitherDirection() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));
        String cveName = setTestCveName(ovalRoot);
        Config.get().setString(ConfigDefaults.CVE_AUDIT_ENABLE_OVAL_METADATA, "true");
        Cve cve = createTestCve(cveName);
        extractAndSaveVulnerablePackages(ovalRoot);

        User user = createTestUser();
        Server longerCpeServer = createTestServer(user);
        longerCpeServer.setCpe(CPE_OPENSUSE_LEAP_15_4 + ":server");
        Server shorterCpeServer = createTestServer(user);
        shorterCpeServer.setCpe("cpe:/o:opensuse:leap");

        List<CVEAuditServer> auditServers = CVEAuditManagerOVAL.listSystemsByPatchStatus(
                user, cve.getName(), EnumSet.allOf(PatchStatus.class));

        for (Server server : List.of(longerCpeServer, shorterCpeServer)) {
            CVEAuditServer auditServer = auditServers.stream()
                    .filter(result -> result.getId() == server.getId())
                    .findFirst()
                    .orElseThrow();
            assertEquals(Set.of(ScanDataSource.OVAL), auditServer.getScanDataSources());
        }
    }

    @Test
    void testListSystemsByPatchStatusReturnsUnknownWithoutAvailableDataSource() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));
        String cveName = setTestCveName(ovalRoot);
        Config.get().setString(ConfigDefaults.CVE_AUDIT_ENABLE_OVAL_METADATA, "false");
        Cve cve = createTestCve(cveName);
        extractAndSaveVulnerablePackages(ovalRoot);

        User user = createTestUser();
        Server server = createTestServer(user);
        server.setCpe("cpe:/o:opensuse:leap:15.5");

        List<CVEAuditServer> auditServers = CVEAuditManagerOVAL.listSystemsByPatchStatus(
                user, cve.getName(), EnumSet.allOf(PatchStatus.class));

        CVEAuditServer auditServer = auditServers.stream()
                .filter(result -> result.getId() == server.getId())
                .findFirst()
                .orElseThrow();

        assertEquals(PatchStatus.UNKNOWN, auditServer.getPatchStatus());
        assertTrue(auditServer.getScanDataSources().isEmpty());
    }

    @Test
    public void testListSystemsByPatchStatusAffectedPatchInapplicable() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));
        String cveName = setTestCveName(ovalRoot);

        Cve cve = createTestCve(cveName);

        extractAndSaveVulnerablePackages(ovalRoot);

        Set<Cve> cves = Set.of(cve);
        User user = createTestUser();

        Errata errata = createTestErrata(user, cves);
        Channel channel = createTestChannel(user);

        // This channel is not assigned to server
        Channel otherChannel = createTestChannel(user, errata);
        Set<Channel> assignedChannels = Set.of(channel);
        Server server = createTestServer(user, assignedChannels);
        server.setCpe(CPE_OPENSUSE_LEAP_15_4);

        Package unpatched = createTestPackage(user, channel, "noarch",
                "kernel-debug-base", "0", "4.12.13", "150100.197.137.2");

        // Patch exists in an unassigned channel
        createTestPackage(user, errata, otherChannel, "noarch",
                "kernel-debug-base", "0", "4.12.14", "150100.197.137.2");

        createTestInstalledPackage(unpatched, server);

        CVEAuditManager.populateCVEChannels();
        // We don't have to care about the internals of populateCVEChannels and weather it will assign otherChannel as
        // a relevant channel to server; we add it ourselves.
        RankedChannel otherChannelRanked = new RankedChannel(otherChannel.getId(), 0);
        Map<Server, List<RankedChannel>> relevantChannels = new HashMap<>();
        relevantChannels.put(server, List.of(otherChannelRanked));
        CVEAuditManager.insertRelevantServerChannels(relevantChannels);
        TestUtils.flushSession();

        Config.get().setString(ConfigDefaults.CVE_AUDIT_ENABLE_OVAL_METADATA, "true");
        List<CVEAuditServer> auditServers = CVEAuditManagerOVAL.listSystemsByPatchStatus(user, cve.getName(),
                EnumSet.allOf(PatchStatus.class));
        CVEAuditServer auditServer = auditServers.stream().findAny().get();

        TestUtils.assertNotEmpty(auditServer.getChannels());
        TestUtils.assertNotEmpty(auditServer.getErratas());
        assertEquals(PatchStatus.AFFECTED_PATCH_INAPPLICABLE, auditServer.getPatchStatus());
        assertEquals(Set.of(ScanDataSource.OVAL, ScanDataSource.CHANNELS),
                auditServer.getScanDataSources());
    }

    @Test
    void testDeleteOldOVALMetadata() throws Exception {
        OvalRootType ovalRoot = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-1.xml"));

        // Use a date 2 seconds in the past to ensure it is older than any newly inserted records
        Date beforeSync = new Date(System.currentTimeMillis() - 2000);

        extractAndSaveVulnerablePackages(ovalRoot);

        // If we call deleteOldOVALMetadata with a date in the past, nothing should be deleted.
        OVALCachingFactory.deleteOldOVALMetadata(beforeSync);
        assertTrue(OVALCachingFactory.canAuditCVE("CVE-2022-2991"));

        // If we call deleteOldOVALMetadata with a date in the future, it should delete the records.
        Date afterSync = new Date(System.currentTimeMillis() + 10000); // 10 seconds in the future
        OVALCachingFactory.deleteOldOVALMetadata(afterSync);
        assertFalse(OVALCachingFactory.canAuditCVE("CVE-2022-2991"));
    }

    @Test
    void testDebianVulnerablePackageMatchedBySourcePackage() throws Exception {
        extractAndSaveDebianVulnerablePackages();

        User user = createTestUser();
        Channel channel = createTestChannel(user);

        // Debian OVAL data reference the 'openssl' source package, which builds the 'libssl3t64' binary package
        Server affectedServer = createTestServer(user);
        affectedServer.setCpe(CPE_DEBIAN_13);
        createTestInstalledPackage(createDebianTestPackage(user, channel, "libssl3t64", "3.5.4", "1~deb13u1",
                Map.of("Source", "openssl")), affectedServer);

        Server patchedServer = createTestServer(user);
        patchedServer.setCpe(CPE_DEBIAN_13);
        createTestInstalledPackage(createDebianTestPackage(user, channel, "libssl3t64", "3.5.4", "1~deb13u2",
                Map.of("Source", "openssl")), patchedServer);

        Server unrelatedServer = createTestServer(user);
        unrelatedServer.setCpe(CPE_DEBIAN_13);
        createTestInstalledPackage(createDebianTestPackage(user, channel, "libssl-unrelated", "1.0", "1",
                Map.of("Source", "openssl-unrelated")), unrelatedServer);
        TestUtils.flushSession();

        Map<Long, List<VulnerablePackage>> packagesByServer = OVALCachingFactory.getVulnerablePackagesByProductAndCve(
                Set.of(affectedServer.getId(), patchedServer.getId(), unrelatedServer.getId()), "CVE-2099-1002");

        assertEquals(Set.of(affectedServer.getId(), patchedServer.getId()), packagesByServer.keySet());

        List<VulnerablePackage> affectedPackages = packagesByServer.get(affectedServer.getId());
        assertEquals(1, affectedPackages.size());
        assertEquals("openssl", affectedPackages.get(0).getName());
        assertTrue(affectedPackages.get(0).getAffected());

        List<VulnerablePackage> patchedPackages = packagesByServer.get(patchedServer.getId());
        assertEquals(1, patchedPackages.size());
        assertFalse(patchedPackages.get(0).getAffected());
    }

    @Test
    void testDebianVulnerablePackageMatchedByBuiltUsing() throws Exception {
        Cve cve = createTestCve("CVE-2099-1001");
        extractAndSaveDebianVulnerablePackages();

        User user = createTestUser();
        Channel channel = createTestChannel(user);
        Server server = createTestServer(user);
        server.setCpe(CPE_DEBIAN_13);

        // Signed kernel images are built from the 'linux-signed-amd64' source package, and reference the 'linux'
        // source package in their 'Built-Using' field
        createTestInstalledPackage(createDebianTestPackage(user, channel, "linux-image-6.12.57+deb13-amd64",
                "6.12.57", "1", Map.of(
                        "Source", "linux-signed-amd64 (6.12.57+1)",
                        "Built-Using", "linux (= 6.12.57-1)")), server);
        TestUtils.flushSession();

        List<VulnerablePackage> vulnerablePackages =
                OVALCachingFactory.getVulnerablePackagesByProductAndCve(server.getId(), cve.getName());
        assertEquals(1, vulnerablePackages.size());
        assertEquals("linux", vulnerablePackages.get(0).getName());
        assertTrue(vulnerablePackages.get(0).getAffected());

        CVEAuditManager.populateCVEChannels();
        List<CVEAuditManager.CVEPatchStatus> results = CVEAuditManager.listSystemsByPatchStatus(user, cve.getName())
                .collect(Collectors.toList());
        CVEAuditSystemBuilder systemAuditResult = CVEAuditManagerOVAL.doAuditSystem(cve.getName(), results, server);

        assertEquals(PatchStatus.AFFECTED_PATCH_UNAVAILABLE, systemAuditResult.getPatchStatus());
    }

    @Test
    void testDebianVulnerablePackageComparesSourceVersion() throws Exception {
        extractAndSaveDebianVulnerablePackages();

        User user = createTestUser();
        Channel channel = createTestChannel(user);
        Server server = createTestServer(user);
        server.setCpe(CPE_DEBIAN_13);

        // The binary package version is greater than the fixed version, but it embeds a vulnerable version of the
        // 'openssl' source package
        createTestInstalledPackage(createDebianTestPackage(user, channel, "static-tool", "9.0", "1",
                Map.of("Built-Using", "glibc (= 2.41-12), openssl (= 3.5.4-1~deb13u1)")), server);
        TestUtils.flushSession();

        List<VulnerablePackage> vulnerablePackages =
                OVALCachingFactory.getVulnerablePackagesByProductAndCve(server.getId(), "CVE-2099-1002");
        assertEquals(1, vulnerablePackages.size());
        assertEquals("openssl", vulnerablePackages.get(0).getName());
        assertTrue(vulnerablePackages.get(0).getAffected());
    }

    private static void extractAndSaveDebianVulnerablePackages() throws Exception {
        OvalRootType rootType = OvalTestUtils.parse(TestUtils
                .findTestData("/com/redhat/rhn/manager/audit/oval/oval-def-debian.xml"));
        rootType.setOsFamily(OsFamily.DEBIAN);
        rootType.setOsVersion("13");
        OVALCleaner.cleanup(rootType);
        OVALCachingFactory.savePlatformsVulnerablePackages(rootType);

        TestUtils.flushSession();
    }

    private static Package createDebianTestPackage(User user, Channel channel, String name, String version,
                                                   String release, Map<String, String> extraTags) {
        Package pkg = createTestPackage(user, channel, "amd64-deb", name, null, version, release);
        pkg.setPackageEvr(PackageEvrFactory.lookupOrCreatePackageEvr(null, version, release, PackageType.DEB));
        extraTags.forEach((key, value) -> pkg.getExtraTags()
                .add(PackageManagerTest.createExtraTag(lookupOrCreateExtraTagKey(key), value, pkg)));
        return TestUtils.saveAndFlush(pkg);
    }

    private static PackageExtraTagsKeys lookupOrCreateExtraTagKey(String name) {
        return HibernateFactory.getSession()
                .createQuery("FROM PackageExtraTagsKeys WHERE name = :name", PackageExtraTagsKeys.class)
                .setParameter("name", name)
                .uniqueResultOptional()
                .orElseGet(() -> PackageManagerTest.createExtraTagKey(name));
    }

    private static void extractAndSaveVulnerablePackages(OvalRootType rootType) {
        rootType.setOsFamily(OsFamily.LEAP);
        rootType.setOsVersion("15.4");
        OVALCleaner.cleanup(rootType);
        OVALCachingFactory.savePlatformsVulnerablePackages(rootType);

        TestUtils.flushSession();
    }

    private static String setTestCveName(OvalRootType rootType) {
        String cveName = "CVE-2099-" + TestUtils.randomNumeric(7);
        rootType.getDefinitions().forEach(definition -> definition.getMetadata().getAdvisory()
                .ifPresent(advisory -> advisory.getCveList()
                        .forEach(cve -> cve.setCve(cveName))));
        return cveName;
    }
}
