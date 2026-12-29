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
package com.redhat.rhn.testing;

import com.redhat.rhn.GlobalInstanceHolder;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.errata.Errata;
import com.redhat.rhn.domain.errata.ErrataFactoryTest;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.rhnpackage.PackageArch;
import com.redhat.rhn.domain.rhnpackage.PackageEvr;
import com.redhat.rhn.domain.rhnpackage.PackageEvrFactory;
import com.redhat.rhn.domain.rhnpackage.PackageFactory;
import com.redhat.rhn.domain.rhnpackage.PackageName;
import com.redhat.rhn.domain.rhnpackage.PackageTest;
import com.redhat.rhn.domain.rhnset.RhnSet;
import com.redhat.rhn.domain.rhnset.SetCleanup;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.server.InstalledPackage;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerArch;
import com.redhat.rhn.domain.server.ServerConstants;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.domain.server.ServerGroupType;
import com.redhat.rhn.domain.server.VirtualInstance;
import com.redhat.rhn.domain.server.VirtualInstanceManufacturer;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.domain.user.UserFactory;
import com.redhat.rhn.manager.entitlement.EntitlementManager;
import com.redhat.rhn.manager.errata.cache.ErrataCacheManager;
import com.redhat.rhn.manager.rhnpackage.PackageManager;
import com.redhat.rhn.manager.rhnset.RhnSetDecl;
import com.redhat.rhn.manager.rhnset.RhnSetManager;
import com.redhat.rhn.manager.system.entitling.SystemEntitlementManager;
import com.redhat.rhn.manager.system.entitling.SystemEntitler;
import com.redhat.rhn.manager.system.entitling.SystemUnentitler;

import com.suse.manager.webui.services.iface.SaltApi;
import com.suse.salt.netapi.datatypes.target.MinionList;

import org.hibernate.Session;
import org.jmock.Expectations;
import org.jmock.junit5.JUnit5Mockery;

import java.util.HashSet;
import java.util.Set;


/**
 * SystemTestUtils
 */
public class ServerTestUtils {

    private static final String REDHAT_RELEASE = "redhat-release";

    private ServerTestUtils() {
    }

    /**
     * Create a test system that has a base channel
     *
     * @param creator who owns the server
     * @return Server created
     * @throws Exception if error
     */
    public static Server createTestSystem(User creator) throws Exception {
        return createTestSystem(creator, ServerConstants.getServerGroupTypeSaltEntitled());
    }

    /**
     * Create a test system that has a base channel in a certain server group
     * type.
     * @param creator who owns the server
     * @param serverGroupType the server group type
     * @return Server created
     * @throws Exception if error
     */
    public static Server createTestSystem(User creator, ServerGroupType serverGroupType)
        throws Exception {
        Server retval = ServerFactoryTest.createTestServer(creator, true, serverGroupType);
        Channel baseChannel = ChannelTestUtils.createBaseChannel(creator);
        retval.addChannel(baseChannel);
        retval = ServerFactory.save(retval);
        return TestUtils.reload(retval);
    }

    /**
     * Adds a simulated redhat-release rpm to the given server.
     * @param addTo Server to add to.
     * @param version redhat-release version. (i.e. 5Server)
     * @param release redhat-release release. (i.e. 5.1.0)
     * @return Reloaded server object.
     */
    public static Server addRedhatReleasePackageToServer(Server addTo, String version, String release) {

        InstalledPackage testInstPack = new InstalledPackage();
        String epoch = null;
        PackageEvr evr = PackageEvrFactory.lookupOrCreatePackageEvr(epoch, version,
                release, addTo.getPackageType());
        testInstPack.setEvr(evr);

        PackageArch parch = PackageFactory.lookupPackageArchByLabel("i386");

        testInstPack.setArch(parch);

        PackageName redhatRelease = PackageManager.lookupPackageName(REDHAT_RELEASE);
        if (redhatRelease == null) {
            redhatRelease = new PackageName();
            redhatRelease.setName(REDHAT_RELEASE);
            redhatRelease = TestUtils.saveAndFlush(redhatRelease);
        }

        testInstPack.setName(redhatRelease);
        testInstPack.setServer(addTo);
        Set<InstalledPackage> serverPackages = addTo.getPackages();
        serverPackages.add(testInstPack);

        ServerFactory.save(addTo);
        return TestUtils.reload(addTo);
    }

    /**
     * Create a test System with a new user/org as well.
     * @return Server created
     * @throws Exception if error
     */
    public static Server createTestSystem() throws Exception {
        return createTestSystem(UserTestUtils.createUser());
    }

    /**
     * Create a system with associated guest systems associated with it.
     *
     * @param user to own system
     * @param numberOfGuests number of guests to create
     * @param systemEntitlementManager to manage entitlements
     * @return Server with guest.
     * @throws Exception if error
     */
    public static Server createVirtHostWithGuests(User user, int numberOfGuests,
                                                  SystemEntitlementManager systemEntitlementManager)
        throws Exception {
        return createVirtHostWithGuests(user, numberOfGuests, true, systemEntitlementManager);
    }

    /**
     * Create a system with associated guest systems associated with it.
     *
     * @param user to own system
     * @param numberOfGuests number of guests to create
     * @param salt true to create a salt-managed systems
     * @param systemEntitlementManager to manage entitlements
     * @return Server with guest.
     * @throws Exception if error
     */
    public static Server createVirtHostWithGuests(User user, int numberOfGuests, boolean salt,
                                                  SystemEntitlementManager systemEntitlementManager)
        throws Exception {
        user.addPermanentRole(RoleFactory.ORG_ADMIN);
        Server host = null;
        if (salt) {
            host = MinionServerFactoryTest.createTestMinionServer(user);
            Channel baseChannel = ChannelTestUtils.createBaseChannel(user);
            host.addChannel(baseChannel);
        }
        else {
            host = createTestSystem(user, ServerConstants.getServerGroupTypeEnterpriseEntitled());
        }

        // Lets give the org/server virt.
        UserTestUtils.addVirtualization(user.getOrg());
        ServerTestUtils.addVirtualization(user, host);
        systemEntitlementManager.addEntitlementToServer(host, EntitlementManager.VIRTUALIZATION);

        for (int i = 0; i < numberOfGuests; i++) {
            VirtualInstance vi = new VirtualInstanceManufacturer(user).newRegisteredGuestWithoutHost(salt);
            vi.setConfirmed((long) 0);
            host.addGuest(vi);
        }
        UserFactory.getInstance().syncServerGroupPerms(user);

        return host;
    }

    /**
     * Add a new Server as a guest of the passed in Server.
     * @param user adding
     * @param server to add too
     * @throws Exception if err
     */
    public static void addGuestToServer(User user, Server server) throws Exception {
        VirtualInstance vi = new VirtualInstanceManufacturer(user).
            newRegisteredGuestWithoutHost();

        server.addGuest(vi);
    }


    /**
     * Add virtualization to the server passed in.  Will setup the base channel and child
     * channels with the right packages.
     * @param user user
     * @param s server
     * @throws Exception fi error
     */
    public static void addVirtualization(User user, Server s) throws Exception {
        ChannelTestUtils.setupBaseChannelForVirtualization(user, s.getBaseChannel());
    }

    /**
     * Create virthostwithguest
     * @param systemEntitlementManager to manage entitlements
     * @return Server with a guest
     * @throws Exception if error
     */
    public static Server createVirtHostWithGuest(SystemEntitlementManager systemEntitlementManager) throws Exception {
        return createVirtHostWithGuests(UserTestUtils.createUser(), 1, systemEntitlementManager);
    }

    /**
     * Create virt host with guests.
     * @param numberOfGuests Number of guests to create on this host.
     * @param systemEntitlementManager to manage entitlements
     * @return Server with a guest
     * @throws Exception if error
     */
    public static Server createVirtHostWithGuests(int numberOfGuests, SystemEntitlementManager systemEntitlementManager)
            throws Exception {
        return createVirtHostWithGuests(UserTestUtils.createUser(), numberOfGuests, systemEntitlementManager);
    }

    /**
     * Creates two packages and errata agains the specified server. An installed package
     * with the default EVR is created and installed to the server. The newer package
     * is created with the given EVR and is the package associated with the errata.
     *
     * @param org user's organization
     * @param server wher the packages will be installed
     * @param upgradedPackageEvr used as the EVR for the errata package
     * @param errataType type of errata to create
     * @return the original installed package (i.e. not the upgraded version)
     * @throws Exception if anything goes wrong writing to the DB
     */
    public static Package populateServerErrataPackages(Org org, Server server,
                                                       PackageEvr upgradedPackageEvr,
                                                       String errataType)
        throws Exception {

        Errata errata = ErrataFactoryTest.createTestErrata(org.getId());
        errata.setAdvisoryType(errataType);
        errata = TestUtils.saveAndFlush(errata);

        Package installedPackage = PackageTest.createTestPackage(org);
        installedPackage = TestUtils.saveAndFlush(installedPackage);

        Session session = HibernateFactory.getSession();
        session.flush();

        Package upgradedPackage = PackageTest.createTestPackage(org);
        upgradedPackage.setPackageName(installedPackage.getPackageName());
        upgradedPackage.setPackageEvr(upgradedPackageEvr);
        TestUtils.saveAndFlush(upgradedPackage); //reassign variable if still needed

        ErrataCacheManager.insertNeededErrataCache(
                server.getId(), errata.getId(), installedPackage.getId());

        return installedPackage;
    }

    /**
     * Adds the servers identified by the given server IDs to the SSM.
     *
     * @param user      represents the logged in user
     * @param serverIds list of servers to add to the SSM
     */
    public static void addServersToSsm(User user, Long... serverIds) {
        RhnSet ssmSet = RhnSetManager.findByLabel(user.getId(),
        RhnSetDecl.SYSTEMS.getLabel(), SetCleanup.NOOP);

        if (ssmSet == null) {
            ssmSet = RhnSetManager.createSet(user.getId(),
                RhnSetDecl.SYSTEMS.getLabel(), SetCleanup.NOOP);
        }

        assert ssmSet != null;

        for (Long serverId : serverIds) {
            ssmSet.addElement(serverId);
        }

        RhnSetManager.store(ssmSet);

        ssmSet = RhnSetManager.findByLabel(user.getId(),
            RhnSetDecl.SYSTEMS.getLabel(), SetCleanup.NOOP);
        assert ssmSet != null;
    }

    /**
     * Reads the ids of the channels a server is subscribed to straight from the database, bypassing whatever the
     * Hibernate session believes. Useful to verify changes done by the stored procedures.
     *
     * @param server the server
     * @return the set of the ids of the subscribed channels
     */
    public static Set<Long> subscribedChannelIds(Server server) {
        TestUtils.flushSession();
        return new HashSet<>(HibernateFactory.getSession()
                .createNativeQuery("SELECT CAST(channel_id AS bigint) FROM rhnServerChannel WHERE server_id = :sid",
                        Long.class)
                .setParameter("sid", server.getId())
                .getResultList());
    }

    /**
     * Creates a new foreign system.
     *
     * @param user the user
     * @param digitalServerId the system digital server id
     * @return the newly created foreign system
     * @throws Exception if server creation goes wrong
     */
    public static Server createForeignSystem(User user, String digitalServerId)
            throws Exception {
        Server existingHost = ServerTestUtils.createTestSystem(user,
                ServerConstants.getServerGroupTypeForeignEntitled());
        existingHost.setName(TestUtils.randomString());
        existingHost.setDigitalServerId(digitalServerId);
        GlobalInstanceHolder.SYSTEM_ENTITLEMENT_MANAGER.setBaseEntitlement(existingHost,
                EntitlementManager.getByName("foreign_entitled"));
        ServerFactory.save(existingHost);
        return existingHost;
    }

    /**
     * Create an ansible control node server
     * @param user the user to own the server
     * @param saltApi the salt api mock to use for the entitlement manager
     * @param context the jmock context to set expectations on the salt api mock
     * @return an ansible control node server
     */
    public static MinionServer createAnsibleControlNode(User user, SaltApi saltApi, JUnit5Mockery context) {
        SystemEntitlementManager entitlementManager = new SystemEntitlementManager(
                new SystemUnentitler(saltApi), new SystemEntitler(saltApi)
        );

        context.checking(new Expectations() {{
            allowing(saltApi).refreshPillar(with(any(MinionList.class)));
        }});

        MinionServer server = MinionServerFactoryTest.createTestMinionServer(user);
        ServerArch arch = ServerFactory.lookupServerArchByName("x86_64");
        server.setServerArch(arch);
        server = TestUtils.saveAndFlush(server);
        entitlementManager.addEntitlementToServer(server, EntitlementManager.ANSIBLE_CONTROL_NODE);
        return server;
    }
}
