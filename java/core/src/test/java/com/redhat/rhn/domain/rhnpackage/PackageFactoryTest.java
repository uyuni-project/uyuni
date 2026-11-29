/*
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
package com.redhat.rhn.domain.rhnpackage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactoryTest;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.server.InstalledPackage;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.action.channel.PackageSearchAction;
import com.redhat.rhn.frontend.dto.PackageOverview;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.ErrataTestUtils;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;


/**
 * PackageFactoryTest
 */
public class PackageFactoryTest extends BaseTestCaseWithUser {

    /**
     * Test fetching a Package with the logged in User
     */
    @Test
    public void testLookupWithUser() {
        Package pkg = PackageTest.createTestPackage(user.getOrg());
        assertNotNull(pkg.getOrg().getId());

        User usr = new UserTestUtils.UserBuilder().orgId(pkg.getOrg().getId()).build();
        Package pkg2 = PackageFactory.lookupByIdAndUser(pkg.getId(), usr);
        assertNotNull(pkg2);
        // Check to make sure it returns NULL
        // if we lookup with a User who isnt part of the
        // Org that owns that Action.  Ignore for
        // Sat mode since there is only one Org.
    }

    /**
     * Test fetching more Packages than PostgreSQL accepts bind parameters in one statement
     */
    @Test
    public void testLookupByIdAndOrgWithManyIds() {
        Package pkg = PackageTest.createTestPackage(user.getOrg());
        List<Long> ids = new ArrayList<>(List.of(pkg.getId()));
        for (long id = -1; id >= -70_000; id--) {
            ids.add(id);
        }
        assertEquals(List.of(pkg), PackageFactory.lookupByIdAndOrg(ids, user.getOrg()));
    }

    @Test
    public void testLookupPackageArchByLabel() {
        assertNull(PackageFactory.lookupPackageArchByLabel("biteme-arch"));
        assertNotNull(PackageFactory.lookupPackageArchByLabel("i386"));
    }

    @Test
    public void testLookupByNameAndServer() throws Exception {
        Server testServer = ServerFactoryTest.createTestServer(user, true);

        Channel channel = ChannelFactoryTest.createBaseChannel(user);
        testServer.addChannel(channel);

        Package testPackage = PackageTest.createTestPackage(user.getOrg());

        //Test a package the satellite knows about
        InstalledPackage testInstPack = new InstalledPackage();
        testInstPack.setArch(testPackage.getPackageArch());
        testInstPack.setEvr(testPackage.getPackageEvr());
        testInstPack.setName(testPackage.getPackageName());
        testInstPack.setServer(testServer);
        Set<InstalledPackage> serverPackages = testServer.getPackages();
        serverPackages.add(testInstPack);

        ServerFactory.save(testServer);
        testServer = TestUtils.reload(testServer);

        InstalledPackage pack = PackageFactory.lookupByNameAndServer(
                testInstPack.getName().getName(), testServer);

        assertEquals(testInstPack, pack);
    }

    @Test
    public void testPackageSearch() {
        List<Long> pids = new ArrayList<>();
        pids.add(2125L);
        pids.add(2915L);
        List<String> arches = new ArrayList<>();
        arches.add("channel-ia32");
        arches.add("channel-ia64");

        List<PackageOverview> results =
                PackageFactory.packageSearch(pids, arches, user.getId(), null,
                        PackageSearchAction.ARCHITECTURE);
        assertNotNull(results);
    }

    @Test
    public void testPackageDelete() {
        Package pkg = PackageTest.createTestPackage(user.getOrg());
        Long id = pkg.getId();
        Org org = pkg.getOrg();
        TestUtils.flushAndEvict(pkg);
        pkg = PackageFactory.lookupByIdAndOrg(id, org);
        PackageFactory.deletePackage(pkg);

        TestUtils.flushSession();

    }


    @Test
   public void testPackageSourceLookup() {
       Package pack = PackageTest.createTestPackage(user.getOrg());

       List<PackageSource> list = PackageFactory.lookupPackageSources(pack);
        assertFalse(list.isEmpty());

   }

    @Test
   public void testFindMissingProductPackageOnServer() throws Exception {
       Server testServer = ServerFactoryTest.createTestServer(user, true);

       Channel channel = ChannelFactoryTest.createBaseChannel(user);
       testServer.addChannel(channel);

       // Create an installed package so the Server package list won't be empty
       ErrataTestUtils.createTestInstalledPackage(ErrataTestUtils.createTestPackage(user, channel, "x86_64"),
               testServer);

       Package testPackage = ErrataTestUtils.createTestPackage(user, channel, "x86_64");
       PackageCapability productCap = PackageCapabilityTest.createTestCapability("product()");
       PackageProvides provideProduct = new PackageProvides();
       provideProduct.setCapability(productCap);
       provideProduct.setPack(testPackage);
       provideProduct.setSense(0L);
       TestUtils.saveAndFlush(provideProduct); //reassign variable if still needed

       ServerFactory.save(testServer);
       testServer = TestUtils.reload(testServer);

       List<Package> missing = PackageFactory.
               findMissingProductPackagesOnServer(testServer.getId());

       assertEquals(1, missing.size());
       assertEquals(testPackage.getNameEvra(), missing.get(0).getNameEvra());
   }

    @Test
    public void testFindMissingProductPackageNoPackageProfile() throws Exception {
        Server testServer = ServerFactoryTest.createTestServer(user, true);

        Channel channel = ChannelFactoryTest.createBaseChannel(user);
        testServer.addChannel(channel);

        Package testPackage = ErrataTestUtils.createTestPackage(user, channel, "x86_64");
        PackageCapability productCap = PackageCapabilityTest.createTestCapability("product()");
        PackageProvides provideProduct = new PackageProvides();
        provideProduct.setCapability(productCap);
        provideProduct.setPack(testPackage);
        provideProduct.setSense(0L);
        TestUtils.saveAndFlush(provideProduct); //reassign variable if still needed

        ServerFactory.save(testServer);
        testServer = TestUtils.reload(testServer);

        List<Package> missing = PackageFactory.
                findMissingProductPackagesOnServer(testServer.getId());

        // Since there is no packages in the server (no package profile data available),
        // no missing products will be reported
        assertEquals(0, missing.size());
    }

    @Test
   public void testInstalledProductPackage() throws Exception {
       Server testServer = ServerFactoryTest.createTestServer(user, true);

       Channel channel = ChannelFactoryTest.createBaseChannel(user);
       testServer.addChannel(channel);

       Package testPackage = ErrataTestUtils.createTestPackage(user, channel, "x86_64");
       PackageCapability productCap = PackageCapabilityTest.createTestCapability("product()");
       PackageProvides provideProduct = new PackageProvides();
       provideProduct.setCapability(productCap);
       provideProduct.setPack(testPackage);
       provideProduct.setSense(0L);
       TestUtils.saveAndFlush(provideProduct); //reassign variable if still needed

       InstalledPackage testInstPack = new InstalledPackage();
       testInstPack.setArch(testPackage.getPackageArch());
       testInstPack.setEvr(testPackage.getPackageEvr());
       testInstPack.setName(testPackage.getPackageName());
       testInstPack.setServer(testServer);
       Set<InstalledPackage> serverPackages = testServer.getPackages();
       serverPackages.add(testInstPack);

       ServerFactory.save(testServer);
       testServer = TestUtils.reload(testServer);

       List<Package> missing = PackageFactory.
               findMissingProductPackagesOnServer(testServer.getId());

       assertEquals(0, missing.size());
   }

    @Test
   public void testInstalledProductPackageProvidesOtherProduct() throws Exception {
       Server testServer = ServerFactoryTest.createTestServer(user, true);

       Channel channel = ChannelFactoryTest.createBaseChannel(user);
       testServer.addChannel(channel);


       Package testPackage1 = ErrataTestUtils.createTestPackage(user, channel, "x86_64");
       PackageCapability productCap = PackageCapabilityTest.createTestCapability("product()");

       PackageProvides provideProduct = new PackageProvides();
       provideProduct.setCapability(productCap);
       provideProduct.setPack(testPackage1);
       provideProduct.setSense(0L);

       TestUtils.saveAndFlush(provideProduct); //reassign variable if still needed

       Package testPackage2 = ErrataTestUtils.createTestPackage(user, channel, "x86_64");

       PackageProvides provideProduct2 = new PackageProvides();
       provideProduct2.setCapability(productCap);
       provideProduct2.setPack(testPackage2);
       provideProduct2.setSense(0L);

       PackageCapability pkg1Cap = PackageCapabilityTest.createTestCapability(
               testPackage1.getPackageName().getName());

       PackageProvides provideProduct3 = new PackageProvides();
       provideProduct3.setCapability(pkg1Cap);
       provideProduct3.setPack(testPackage2);
       provideProduct3.setSense(0L);

       TestUtils.saveAndFlush(provideProduct3); //reassign variable if still needed

       InstalledPackage testInstPack = new InstalledPackage();
       testInstPack.setArch(testPackage2.getPackageArch());
       testInstPack.setEvr(testPackage2.getPackageEvr());
       testInstPack.setName(testPackage2.getPackageName());
       testInstPack.setServer(testServer);
       Set<InstalledPackage> serverPackages = testServer.getPackages();
       serverPackages.add(testInstPack);

       ServerFactory.save(testServer);
       testServer = TestUtils.reload(testServer);

       List<Package> missing = PackageFactory.
               findMissingProductPackagesOnServer(testServer.getId());

       assertEquals(0, missing.size());
   }

    @Test
   public void testInstalledProductPackageProvidesOtherProduct2() throws Exception {
       Server testServer = ServerFactoryTest.createTestServer(user, true);

       Channel channel = ChannelFactoryTest.createBaseChannel(user);
       testServer.addChannel(channel);


       Package testPackage1 = ErrataTestUtils.createTestPackage(user, channel, "x86_64");
       PackageCapability productCap = PackageCapabilityTest.createTestCapability("product()");

       PackageProvides provideProduct = new PackageProvides();
       provideProduct.setCapability(productCap);
       provideProduct.setPack(testPackage1);
       provideProduct.setSense(0L);
       TestUtils.saveAndFlush(provideProduct); //reassign variable if still needed

       Package testPackage2 = ErrataTestUtils.createTestPackage(user, channel, "x86_64");

       PackageProvides provideProduct2 = new PackageProvides();
       provideProduct2.setCapability(productCap);
       provideProduct2.setPack(testPackage2);
       provideProduct2.setSense(0L);
       TestUtils.saveAndFlush(provideProduct2); //reassign variable if still needed

       PackageCapability pkg1Cap = PackageCapabilityTest.createTestCapability(
               testPackage1.getPackageName().getName());

       PackageProvides provideProduct3 = new PackageProvides();
       provideProduct3.setCapability(pkg1Cap);
       provideProduct3.setPack(testPackage2);
       provideProduct3.setSense(0L);
       TestUtils.saveAndFlush(provideProduct3); //reassign variable if still needed

       InstalledPackage testInstPack = new InstalledPackage();
       testInstPack.setArch(testPackage1.getPackageArch());
       testInstPack.setEvr(testPackage1.getPackageEvr());
       testInstPack.setName(testPackage1.getPackageName());
       testInstPack.setServer(testServer);
       Set<InstalledPackage> serverPackages = testServer.getPackages();
       serverPackages.add(testInstPack);

       ServerFactory.save(testServer);
       testServer = TestUtils.reload(testServer);

       List<Package> missing = PackageFactory.
               findMissingProductPackagesOnServer(testServer.getId());

       assertEquals(1, missing.size());
       assertEquals(testPackage2.getNameEvra(), missing.get(0).getNameEvra());
   }

    @Test
   public void testCapabilities() throws Exception {
       Package pkg = PackageTest.createTestPackage(user.getOrg());

       createPackageProperties(pkg);
       TestUtils.flushAndClearSession();
       pkg = PackageFactory.lookupByIdAndUser(pkg.getId(), user);

       assertEquals(1, pkg.getProvides().size());
       assertEquals(1, pkg.getRequires().size());
       assertEquals(1, pkg.getObsoletes().size());
       assertEquals(1, pkg.getConflicts().size());
       assertEquals(1, pkg.getRecommends().size());
       assertEquals(1, pkg.getSuggests().size());
       assertEquals(1, pkg.getSupplements().size());
       assertEquals(1, pkg.getEnhances().size());
       assertEquals(1, pkg.getPreDepends().size());
       assertEquals(1, pkg.getBreaks().size());

   }
    @Test
    @DisplayName("testing lookupOrphanPackages, paginated version")
    public void testPaginatedListPackagesWithoutChannel() {
        final int numOrphans = 30;

        user.addPermanentRole(RoleFactory.ORG_ADMIN);

        for (int i = 0; i < numOrphans; i++) {
            PackageTest.createTestPackage(user.getOrg());
        }

        //regular case
        assertEquals(numOrphans, PackageFactory.lookupOrphanPackages(user.getOrg()).size());
        assertEquals(numOrphans, PackageFactory.lookupOrphanPackages(user.getOrg(), 0, numOrphans).size());
        assertEquals(numOrphans, PackageFactory.lookupOrphanPackages(user.getOrg(), 0, Integer.MAX_VALUE).size());
        for (int i = 0; i < numOrphans; i++) {
            assertEquals(numOrphans - i, PackageFactory.lookupOrphanPackages(user.getOrg(), i, 2 * numOrphans).size());
        }
        assertEquals(0, PackageFactory.lookupOrphanPackages(user.getOrg(), numOrphans, 2 * numOrphans).size());
    }

   public static void createPackageProperties(Package pkg) throws Exception {
       createPackageProperty(pkg, "depProvides", new PackageProvides());
       createPackageProperty(pkg, "depRequires", new PackageRequires());
       createPackageProperty(pkg, "depObsoletes", new PackageObsoletes());
       createPackageProperty(pkg, "depConflicts", new PackageConflicts());
       createPackageProperty(pkg, "depRecommends", new PackageRecommends());
       createPackageProperty(pkg, "depSuggests", new PackageSuggests());
       createPackageProperty(pkg, "depSupplements", new PackageSupplements());
       createPackageProperty(pkg, "depEnhances", new PackageEnhances());
       createPackageProperty(pkg, "depPreDepends", new PackagePreDepends());
       createPackageProperty(pkg, "depBreaks", new PackageBreaks());
   }

   private static void createPackageProperty(Package pkg, String name, PackageProperty prop) throws Exception {
       PackageCapability cap = PackageCapabilityTest.createTestCapability(name);
       prop.setCapability(cap);
       prop.setPack(pkg);
       prop.setSense(0L);
       TestUtils.saveAndFlush(prop); //reassign variable if still needed
   }
}

