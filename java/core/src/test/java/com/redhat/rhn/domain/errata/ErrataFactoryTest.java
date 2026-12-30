/*
 * Copyright (c) 2026 SUSE LLC
 * Copyright (c) 2009--2014 Red Hat, Inc.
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
package com.redhat.rhn.domain.errata;

import static java.util.Optional.empty;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.redhat.rhn.common.db.datasource.DataResult;
import com.redhat.rhn.common.db.datasource.ModeFactory;
import com.redhat.rhn.common.db.datasource.WriteMode;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactory;
import com.redhat.rhn.domain.channel.ChannelFactoryTest;
import com.redhat.rhn.domain.channel.ChannelTestUtility;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.product.Tuple2;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.rhnpackage.PackageEvr;
import com.redhat.rhn.domain.rhnpackage.PackageEvrFactory;
import com.redhat.rhn.domain.rhnpackage.PackageEvrFactoryTest;
import com.redhat.rhn.domain.rhnpackage.PackageFactory;
import com.redhat.rhn.domain.rhnpackage.PackageTest;
import com.redhat.rhn.domain.rhnpackage.PackageType;
import com.redhat.rhn.domain.server.InstalledPackage;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.frontend.action.channel.manage.ErrataHelper;
import com.redhat.rhn.frontend.dto.ErrataCacheDto;
import com.redhat.rhn.manager.errata.ErrataManagerTest;
import com.redhat.rhn.manager.errata.cache.ErrataCacheManager;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.ChannelTestUtils;
import com.redhat.rhn.testing.ErrataTestUtils;
import com.redhat.rhn.testing.PackageTestUtils;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * ErrataFactoryTest
 */
public class ErrataFactoryTest extends BaseTestCaseWithUser {

    @Test
    public void testAddToChannel() {
        Errata e = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        //add bugs, keywords, and packages so we have something to work with...
        e.addBug(ErrataManagerTest.createTestBug(42L, "test bug 1"));
        e.addBug(ErrataManagerTest.createTestBug(43L, "test bug 2"));
        Package initPack = PackageTest.createTestPackage(user.getOrg(), "init-package-name");
        e.addPackage(initPack);
        e.addKeyword("foo");
        e.addKeyword("bar");
        //save changes
        ErrataFactory.save(e);

        Channel channel = ChannelFactoryTest.createTestChannel(user);
        channel.setOrg(user.getOrg());

        Package errataPack = PackageTest.createTestPackage(user.getOrg(), "errata-package-name");
        Package chanPack = PackageTest.createTestPackage(user.getOrg(), "channel-package-name");
        //we have to set the 2nd package to a different EVR to not violate a
        //      unique constraint
        PackageEvr evr = PackageEvrFactory.lookupOrCreatePackageEvr("45", "99", "983",
                errataPack.getPackageEvr().getPackageType());
        chanPack.setPackageName(errataPack.getPackageName());
        chanPack.setPackageEvr(evr);

        ChannelTestUtility.testAddPackage(channel, chanPack);
        e.addPackage(errataPack);

        TestUtils.flushSession();

        List<Errata> errataList = new ArrayList<>();
        errataList.add(e);
        List<Errata> addedList = ErrataFactory.addToChannel(errataList, channel, user, false);
        Errata added = addedList.get(0);
        assertTrue(channel.getPackages().contains(errataPack));

        List<ErrataFile> errataFile = ErrataFactory.lookupErrataFilesByErrataAndFileType(added.getId(), "RPM");
        // Sort the list to have the latest entry created at index 0
        errataFile.sort(Comparator.comparing(ErrataFile::getId).reversed());

        if (errataFile.stream()
                .flatMap(ef -> ef.getPackages().stream())
                .noneMatch(p -> p.equals(errataPack))) {
            fail("Package not found");
        }
    }

    /**
     * Both addToChannel variants must write rhnChannelErrata by id. Going through channel.addErrata()
     * would make Hibernate load the whole Channel.erratas collection (all errata of the channel) into the session.
     */
    @Test
    public void testAddToChannelDoesNotLoadChannelErrata() {
        Channel channel = ChannelFactoryTest.createTestChannel(user);
        Errata inChannel = createTestErrata(user.getOrg().getId());
        Errata addedAsList = createTestErrata(user.getOrg().getId());
        Errata addedAlone = createTestErrata(user.getOrg().getId());
        // the channel already has one erratum, so there is a non-empty collection that could be loaded
        ChannelFactory.addErrataToChannel(Set.of(inChannel.getId()), channel.getId());
        // start from an empty session, as a new request would, so the channel's collection is not initialized
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();
        channel = ChannelFactory.lookupById(channel.getId());
        addedAsList = ErrataFactory.lookupById(addedAsList.getId());
        addedAlone = ErrataFactory.lookupById(addedAlone.getId());

        // statistics are global to the session factory: restore the previous setting afterwards
        Statistics stats = HibernateFactory.getSession().getSessionFactory().getStatistics();
        boolean statsEnabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            ErrataFactory.addToChannel(List.of(addedAsList), channel, user, false);
            ErrataFactory.addToChannel(addedAlone, channel, user, Set.of());

            // the key check: Hibernate never initialized the channel's errata collection
            assertEquals(0, stats.getCollectionStatistics(Channel.class.getName() + ".erratas").getLoadCount());
        }
        finally {
            stats.setStatisticsEnabled(statsEnabled);
        }
        // the rows are in the database: the pre-existing erratum plus the two new ones
        List<Long> channelErrataIds = HibernateFactory.getSession()
                .createNativeQuery("SELECT errata_id FROM rhnChannelErrata WHERE channel_id = :cid", Long.class)
                .setParameter("cid", channel.getId())
                .getResultList();
        assertEquals(Set.of(inChannel.getId(), addedAsList.getId(), addedAlone.getId()),
                new HashSet<>(channelErrataIds));
    }

    @Test
    public void testCreateAndLookupVendorAndUserErrata() {
        Errata userErrata = createTestErrata(user.getOrg().getId());
        assertInstanceOf(Errata.class, userErrata);
        assertNotNull(userErrata.getId());
        assertNotNull(userErrata.getAdvisory());

        //Lookup the user errata
        Errata errata = ErrataFactory.lookupById(userErrata.getId());
        assertInstanceOf(Errata.class, errata);
        assertEquals(userErrata.getId(), errata.getId());
        assertEquals(userErrata.getAdvisory(), errata.getAdvisory());

        List<Errata> erratas = ErrataFactory.lookupVendorAndUserErrataByAdvisoryAndOrg(
                userErrata.getAdvisory(), user.getOrg());

        assertEquals(erratas.size(), 1);
        assertTrue(erratas.stream().allMatch(e -> e.getId().equals(userErrata.getId())));
        assertTrue(erratas.stream().allMatch(e -> e.getAdvisoryName().equals(userErrata.getAdvisoryName())));
        assertTrue(erratas.stream().allMatch(e -> e != null));

        //create vendor errata with same name as user errata
        Errata vendorErrata = createTestErrata(null, Optional.of(userErrata.getAdvisory()));
        assertInstanceOf(Errata.class, vendorErrata);
        assertNotNull(vendorErrata.getId());
        assertNotNull(vendorErrata.getAdvisory());

        //Lookup the vendor errata
        errata = ErrataFactory.lookupById(vendorErrata.getId());
        assertInstanceOf(Errata.class, errata);
        assertEquals(vendorErrata.getId(), errata.getId());
        assertEquals(vendorErrata.getAdvisory(), errata.getAdvisory());
        assertEquals(vendorErrata.getAdvisory(), userErrata.getAdvisory());

        //Lookup vendor and user errata with the same name
        erratas = ErrataFactory.lookupVendorAndUserErrataByAdvisoryAndOrg(userErrata.getAdvisory(),
                user.getOrg());

        assertEquals(erratas.size(), 2);
        assertTrue(erratas.stream().allMatch(e -> e.getId().equals(vendorErrata.getId()) ||
                e.getId().equals(userErrata.getId())));
        assertTrue(erratas.stream().allMatch(e -> e.getAdvisoryName().equals(userErrata.getAdvisory())));
        assertTrue(erratas.stream().allMatch(e -> e != null));
    }

    @Test
    public void testCreateAndLookupErrata() {
        Errata testErrata = createTestErrata(user.getOrg().getId());
        assertInstanceOf(Errata.class, testErrata);
        assertNotNull(testErrata.getId());
        Long pubid = testErrata.getId();
        String pubname = testErrata.getAdvisoryName();

        //Lookup the errata
        Errata errata = ErrataFactory.lookupById(pubid);
        assertInstanceOf(Errata.class, errata);
        assertEquals(pubid, errata.getId());
        errata = ErrataFactory.lookupByAdvisoryAndOrg(pubname, user.getOrg());
        assertInstanceOf(Errata.class, errata);
        assertEquals(pubname, errata.getAdvisoryName());
    }

    @Test
    public void testCreateAndLookupErrataNullOrg() {
        //create an errata with null Org
        Errata testErrata = createTestErrata(null);
        assertInstanceOf(Errata.class, testErrata);
        assertNotNull(testErrata.getId());
        Long pubid = testErrata.getId();
        String pubname = testErrata.getAdvisoryName();

        //Lookup the errata by null Org
        Errata errata = ErrataFactory.lookupById(pubid);
        assertInstanceOf(Errata.class, errata);
        assertEquals(pubid, errata.getId());
        errata = ErrataFactory.lookupByAdvisoryAndOrg(pubname, null);
        assertInstanceOf(Errata.class, errata);
        assertEquals(pubname, errata.getAdvisoryName());

        //Lookup the errata by user's Org
        errata = ErrataFactory.lookupByAdvisoryAndOrg(pubname, user.getOrg());
        assertNull(errata);
    }

    @Test
    public void testLastModified() {
        Errata testErrata = createTestErrata(user.getOrg().getId());
        testErrata = TestUtils.reload(testErrata);
        assertNotNull(testErrata.getLastModified());
    }

    @Test
    public void testBugs() {
        var e = createTestErrata(user.getOrg().getId());
        assertTrue(e.getBugs() == null || e.getBugs().isEmpty());
        e.addBug(ErrataFactory.createBug(123L, "test bug",
                "https://bugzilla.redhat.com/show_bug.cgi?id=" + (Long) 123L));
        assertEquals(1, e.getBugs().size());
    }

    /**
     * Create an Errata for testing and commit it to the DB.
     * @param orgId the Org who owns this Errata
     * @return Errata created
     */
    public static Errata createTestErrata(Long orgId) {
        return createTestErrata(orgId, empty());
    }

    /**
     * Create an Errata for testing and commit it to the DB.
     * @param orgId the Org who owns this Errata
     * @param advisory if specified, the advisory name
     * @return the managed {@link Errata} instance
     */
    public static Errata createTestErrata(Long orgId, Optional<String> advisory) {
        ErrataTestBuilder builder = new ErrataTestBuilder().orgId(orgId).addDummyPackage(true);
        advisory.ifPresent(builder::advisory);
        return builder.buildAndSave();
    }

    public static void updateNeedsErrataCache(Long packageId, Long serverId,
            Long errataId) {
        WriteMode m =
            ModeFactory.
                getWriteMode("test_queries", "insert_into_rhnServerNeededCache");
        Map<String, Object> params = new HashMap<>();
        params.put("package_id", packageId);
        params.put("server_id", serverId);
        params.put("errata_id", errataId);
        m.executeUpdate(params);
    }

    @Test
    public void testLookupByOriginal() {
        Org org = UserTestUtils.createOrg("testOrgLookupByOriginal");
        Errata testErrata = createTestErrata(org.getId());

        ErrataHelper.cloneErrataFaster(testErrata.getId(), org);

        List list = ErrataFactory.lookupByOriginal(org, testErrata);

        assertEquals(1, list.size());
        var clone = (ClonedErrata) list.get(0);
        assertEquals(clone.getOriginal(), testErrata);
    }

    @Test
    public void testListErrataChannelPackages() {
        try {
            Channel chan = ChannelTestUtils.createBaseChannel(user);
            Errata e = ErrataFactoryTest.createTestErrata(user.getId());
            Package p = PackageTest.createTestPackage(user.getOrg());
            chan.addErrata(e);
            chan.addPackage(p);
            e.addPackage(p);
            ChannelFactory.save(chan);

            List<Long> list = ErrataFactory.listErrataChannelPackages(chan.getId(),
                    e.getId());
            TestUtils.assertContains(list, p.getId());

        }
        catch (Exception e) {
            fail();
        }
    }

    /**
     * Test listing errata by channel
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testListErrataByChannel() throws Exception {
        Channel chan = ChannelTestUtils.createBaseChannel(user);
        Errata e = ErrataFactoryTest.createTestErrata(user.getId());
        chan.addErrata(e);

        List<Errata> errata = ErrataFactory.listByChannel(user.getOrg(), chan);
        assertEquals(1, errata.size());
        assertEquals(e, errata.iterator().next());
    }

    /**
     * Tests that syncing errata details syncs advisoryStatus attribute.
     */
    @Test
    public void testSyncErrataAdvisoryStatus() {
        Errata oe = ErrataFactoryTest.createTestErrata(null);

        Long ceid = ErrataHelper.cloneErrataFaster(oe.getId(), user.getOrg());
        ClonedErrata ce = (ClonedErrata) ErrataFactory.lookupById(ceid);

        oe.setAdvisoryStatus(AdvisoryStatus.RETRACTED);

        ErrataFactory.syncErrataDetails(ce);
        assertEquals(AdvisoryStatus.RETRACTED, ce.getAdvisoryStatus());
    }

    /**
     * Tests cache consistency when vendor retracts a patch.
     * See updatePatchAndCheckUpdateCacheConsistency.
     * @throws Exception when anything goes wrong
     */
    @Test
    public void testUpdateCacheConsistencyOnRetractingPatch() throws Exception {
        updatePatchAndCheckUpdateCacheConsistency(AdvisoryStatus.FINAL, AdvisoryStatus.RETRACTED);
    }

    /**
     * Tests cache consistency when vendor turns a 'retracted' patch to 'final'.
     * See updatePatchAndCheckUpdateCacheConsistency.
     * @throws Exception when anything goes wrong
     */
    @Test
    public void testUpdateCacheConsistencyOnUnretractingPatch() throws Exception {
        updatePatchAndCheckUpdateCacheConsistency(AdvisoryStatus.RETRACTED, AdvisoryStatus.FINAL);
    }

    /**
     * Tests cache consistency when vendor turns a 'stable' patch to 'final'.
     * See updatePatchAndCheckUpdateCacheConsistency.
     * @throws Exception when anything goes wrong
     */
    @Test
    public void testUpdateCacheConsistencyForNonRetractedPatches() throws Exception {
        updatePatchAndCheckUpdateCacheConsistency(AdvisoryStatus.STABLE, AdvisoryStatus.FINAL);
    }

    /**
     * Helper method for testing cache consistency when syncing vendor patch
     * into cloned patch when the vendor patch changes advisoryStatus over time.
     */
    private void updatePatchAndCheckUpdateCacheConsistency(AdvisoryStatus oldStatus, AdvisoryStatus newStatus) {
        Server server = ServerFactoryTest.createTestServer(user, true);

        Errata originalErratum = ErrataFactoryTest.createTestErrata(null);
        originalErratum.setAdvisoryStatus(oldStatus);
        Long clonedErratumId = ErrataHelper.cloneErrataFaster(originalErratum.getId(), user.getOrg());
        ClonedErrata clonedErratum = (ClonedErrata) ErrataFactory.lookupById(clonedErratumId);

        Channel originalChannel = ChannelFactoryTest.createBaseChannel(user);
        Channel cloneChannel = ChannelFactoryTest.createTestClonedChannel(originalChannel, user);
        originalChannel.addErrata(originalErratum);
        originalChannel.addPackages(originalErratum.getPackages());
        cloneChannel.addErrata(clonedErratum);
        cloneChannel.addPackages(clonedErratum.getPackages());

        // install an older pkg on server
        Package pkg = clonedErratum.getPackages().iterator().next();
        InstalledPackage installedPackage = PackageTestUtils.createInstalledPackage(pkg);
        PackageEvr evr = pkg.getPackageEvr();
        installedPackage.setEvr((PackageEvrFactory.lookupOrCreatePackageEvr(
                evr.getEpoch(), "0.1.0", evr.getRelease(), pkg.getPackageType()))); // older version
        // assumption
        assertTrue(pkg.getPackageEvr().compareTo(installedPackage.getEvr()) > 0);
        installedPackage.setServer(server);
        server.getPackages().add(installedPackage);
        SystemManager.subscribeServerToChannel(user, server, cloneChannel);
        ServerFactory.updateServerNeededCache(server.getId());

        // test itself
        originalErratum.setAdvisoryStatus(newStatus);
        ErrataFactory.syncErrataDetails(clonedErratum);
        Set<ErrataCacheDto> needingUpdates = intoSet(ErrataCacheManager.packagesNeedingUpdates(server.getId()));
        regenerateNeededUpdatesCache(server);
        Set<ErrataCacheDto> regeneratedNeedingUpdates =
                intoSet(ErrataCacheManager.packagesNeedingUpdates(server.getId()));
        assertEquals(regeneratedNeedingUpdates, needingUpdates);
    }

    private Set<ErrataCacheDto> intoSet(DataResult<ErrataCacheDto> packagesNeedingUpdates) {
        return packagesNeedingUpdates.stream().collect(Collectors.toSet());
    }

    /**
     * Tests that syncing the details of a cloned patch can leave refreshing the channels to the caller and
     * reports the channels to refresh only if the patch was retracted or un-retracted.
     *
     * @throws Exception when anything goes wrong
     */
    @Test
    public void testSyncErrataDetailsDeferringChannelRefresh() throws Exception {
        Errata originalErratum = ErrataFactoryTest.createTestErrata(null);
        originalErratum.setAdvisoryStatus(AdvisoryStatus.FINAL);
        Long clonedErratumId = ErrataHelper.cloneErrataFaster(originalErratum.getId(), user.getOrg());
        ClonedErrata clonedErratum = (ClonedErrata) ErrataFactory.lookupById(clonedErratumId);

        Channel originalChannel = ChannelFactoryTest.createBaseChannel(user);
        Channel cloneChannel = ChannelFactoryTest.createTestClonedChannel(originalChannel, user);
        originalChannel.addErrata(originalErratum);
        cloneChannel.addErrata(clonedErratum);

        // nothing changed
        assertTrue(ErrataFactory.syncErrataDetailsDeferringChannelRefresh(clonedErratum).isEmpty());

        // the patch gets retracted
        originalErratum.setAdvisoryStatus(AdvisoryStatus.RETRACTED);
        assertEquals(Set.of(cloneChannel), ErrataFactory.syncErrataDetailsDeferringChannelRefresh(clonedErratum));

        // another change of the details only
        originalErratum.setSynopsis("another synopsis");
        assertTrue(ErrataFactory.syncErrataDetailsDeferringChannelRefresh(clonedErratum).isEmpty());
    }


    // flush the needed updates cache for a server and re-generate it from scratch.
    private void regenerateNeededUpdatesCache(Server server) {
        HibernateFactory.getSession()
                .createNativeMutationQuery("DELETE FROM rhnServerNeededCache WHERE server_id = :sid")
                .setParameter("sid", server.getId())
                .executeUpdate();
        ServerFactory.updateServerNeededCache(server.getId());
    }

    /**
     * Tests that listErrata honors the subclass mapping
     * (e.g. returns ClonedErrata instance in case the erratum is cloned)
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testListErrataSubclassMapping() throws Exception {
        Cve cveOriginal = ErrataTestUtils.createTestCve("testcveorig-1");
        Errata original = ErrataTestUtils.createTestErrata(user, new HashSet<>(Collections.singletonList(cveOriginal)));

        Cve cveClone = ErrataTestUtils.createTestCve("testcveclone-1");
        Errata clone = ErrataTestUtils.createTestClonedErrata(
                user, original, new HashSet<>(Collections.singletonList(cveClone)),
                original.getPackages().iterator().next());

        // let's evict from the cache, otherwise hibernate does not refresh the class
        TestUtils.evict(original);
        TestUtils.evict(clone);

        assertFalse(ErrataFactory.listErrata(
                Set.of(original.getId()), user.getOrg().getId()).iterator().next().isCloned());
        assertTrue(ErrataFactory.listErrata(Set.of(clone.getId()), user.getOrg().getId()).iterator().next().isCloned());
    }

    /**
     * Tests that retrieving reatracted packages for systems by nevra works correctly
     *
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testRetractedPackagesByNevra() throws Exception {
        MinionServer testMinionServer = MinionServerFactoryTest.createTestMinionServer(user);
        Channel channel = ChannelFactoryTest.createTestChannel(user);
        SystemManager.subscribeServerToChannel(user, testMinionServer, channel);

        Errata retracted = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        Errata notRetracted = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        retracted.setAdvisoryStatus(AdvisoryStatus.RETRACTED);
        channel.addErrata(retracted);
        channel.addErrata(notRetracted);

        List<Package> packages = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            Package retractedPack = ErrataTestUtils.createTestPackage(user, retracted, channel, "x86_64");
            Package notRetractedPack = ErrataTestUtils.createTestPackage(user, notRetracted, channel, "x86_64");
            if (i % 2 == 0) {
                // Set EVR without epoch
                PackageEvr evr = PackageEvrFactoryTest.createTestPackageEvr(
                        null,
                        i + "." + (i + 1) + "." + (i + 2),
                        String.valueOf(i * 10),
                        PackageType.RPM
                );
                retractedPack.setPackageEvr(evr);
                notRetractedPack.setPackageEvr(evr);
            }
            packages.add(retractedPack);
            packages.add(notRetractedPack);
        }

        List<Tuple2<Long, Long>> retractedPackages = ErrataFactory.retractedPackagesByNevra(
                packages.stream().map(p ->
                        p.getPackageName().getName() + "-" +
                                p.getPackageEvr().toUniversalEvrString() + "." +
                                p.getPackageArch().getLabel()
                ).collect(Collectors.toList()),
                List.of(testMinionServer.getId())
        );

        assertNotNull(retractedPackages);
        assertEquals(10, retractedPackages.size());
        assertEquals(
                retractedPackages.stream().map(t -> PackageFactory.lookupByIdAndUser(t.getA(), user))
                        .collect(Collectors.toSet()),
                packages.stream().filter(Package::isPartOfRetractedPatch).collect(Collectors.toSet())
        );
    }
}

