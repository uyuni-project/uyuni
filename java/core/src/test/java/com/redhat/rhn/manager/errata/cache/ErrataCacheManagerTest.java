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
package com.redhat.rhn.manager.errata.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.db.datasource.DataResult;
import com.redhat.rhn.common.db.datasource.ModeFactory;
import com.redhat.rhn.common.db.datasource.Row;
import com.redhat.rhn.common.db.datasource.WriteMode;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactory;
import com.redhat.rhn.domain.channel.ChannelFactoryTest;
import com.redhat.rhn.domain.errata.Errata;
import com.redhat.rhn.domain.errata.ErrataFactory;
import com.redhat.rhn.domain.errata.ErrataFactoryTest;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.rhnpackage.PackageEvr;
import com.redhat.rhn.domain.rhnpackage.PackageEvrFactory;
import com.redhat.rhn.domain.rhnpackage.PackageTest;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.server.InstalledPackage;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.domain.user.UserFactory;
import com.redhat.rhn.frontend.dto.ErrataCacheDto;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.testing.BaseTestCase;
import com.redhat.rhn.testing.ChannelTestUtils;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;

import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ErrataFactoryTest
 */
public class ErrataCacheManagerTest extends BaseTestCase {

    @Test
    public void testCount() {
        // setup the test
        Org org = UserTestUtils.createOrg(this);
        insertRowIntoErrataCacheQueue(org);

        // let's see if we find the right data.
        int cnt = ErrataCacheManager.countServersInQueue(org);

        assertEquals(3, cnt);
    }

    @Test
    public void testDeleteErrataCacheQueue() {
        // setup the test
        Org org = UserTestUtils.createOrg(this);
        insertRowIntoErrataCacheQueue(org);

        // let's see if we find the right data.
        int rows = ErrataCacheManager.deleteErrataCacheQueue(org);
        assertEquals(1, rows);

        int cnt = ErrataCacheManager.countServersInQueue(org);
        assertEquals(0, cnt);
    }

    public static Long insertRowIntoErrataCacheQueue(Org orgIn) {
        Long oid = orgIn.getId();
        WriteMode m = ModeFactory.getWriteMode("test_queries", "ready_errata_cache_queue");
        Map<String, Object> params = new HashMap<>();
        params.put("org_id", oid);
        params.put("server_count", 3);
        params.put("processed", 0);
        int i = m.executeUpdate(params);
        assertEquals(1, i);
        return oid;
    }

    @Test
    public void testInsertNeededCache() throws Exception {

        // create a lot of stuff to test this simple insert.
        Org org = UserTestUtils.createOrg(this);
        Long oid = org.getId();
        User user = new UserTestUtils.UserBuilder().orgId(oid).build();
        Server server = ServerFactoryTest.createTestServer(user);
        Package pkg = PackageTest.createTestPackage(org);
        Errata e = ErrataFactoryTest.createTestErrata(oid);
        Long sid = server.getId();
        Long eid = e.getId();
        Long pid = pkg.getId();

        // insert record into table
        int rows = ErrataCacheManager.insertNeededErrataCache(
                sid, eid, pid);
        assertEquals(1, rows);

        // verify what was inserted
        HibernateFactory.getSession().doWork(connection -> {
            Statement stmt = connection.createStatement();
            ResultSet rs = stmt.executeQuery(
                "SELECT * FROM rhnServerNeededCache WHERE server_id = " +
                        sid
            );
            assertTrue(rs.next());
            assertEquals(sid.longValue(), rs.getLong("server_id"));
            assertEquals(eid.longValue(), rs.getLong("errata_id"));
            assertEquals(pid.longValue(), rs.getLong("package_id"));

            // make sure we don't have more
            assertFalse(rs.next());
        });
    }

    public static Map<String, Object> createServerNeededCache(User userIn, String errataType) throws Exception {
        Map<String, Object> retval = new HashMap<>();
        Errata e = ErrataFactoryTest.createTestErrata(userIn.getOrg().getId());
        e.setAdvisoryType(errataType);
        retval.put("errata", e);
        Server s = ServerFactoryTest.createTestServer(userIn);
        ServerFactory.save(s);
        retval.put("server", s);
        Package p = PackageTest.createTestPackage(userIn.getOrg());
        PackageEvr evr = PackageEvrFactory.lookupOrCreatePackageEvr(
                p.getPackageEvr().getEpoch(), p.getPackageEvr().getVersion(), "2", s.getPackageType());
        Package newPackage = PackageTest.createTestPackage(userIn.getOrg());
        newPackage.setPackageName(p.getPackageName());
        newPackage.setPackageEvr(evr);

        InstalledPackage ip = new InstalledPackage();
        ip.setServer(s);
        ip.setArch(p.getPackageArch());
        ip.setEvr(p.getPackageEvr());
        ip.setName(p.getPackageName());
        TestUtils.save(ip);

        retval.put("package", p);
        retval.put("newpackage", newPackage);
        userIn.addPermanentRole(RoleFactory.ORG_ADMIN);
        UserFactory.save(userIn);
        int rows = ErrataCacheManager.insertNeededErrataCache(s.getId(), e.getId(), p.getId());
        assertEquals(1, rows);
        return retval;
    }

    @Test
    public void testDeleteNeededCache() throws Exception {
        // create a lot of stuff to test this simple insert.
        Org org = UserTestUtils.createOrg(this);
        Long oid = org.getId();
        User user = new UserTestUtils.UserBuilder().orgId(oid).build();
        Server server = ServerFactoryTest.createTestServer(user);
        Package pkg = PackageTest.createTestPackage(org);
        Errata e = ErrataFactoryTest.createTestErrata(oid);
        Long sid = server.getId();
        Long eid = e.getId();
        Long pid = pkg.getId();

        // insert record into table
        HibernateFactory.getSession().doWork(connection -> {
            int rows = ErrataCacheManager.insertNeededErrataCache(sid, eid, pid);
            assertEquals(1, rows);

            // verify what was inserted
            Statement stmt = connection.createStatement();
            ResultSet rs = stmt.executeQuery(
                "SELECT * FROM rhnServerNeededCache WHERE server_id = " +
                        sid
            );
            assertTrue(rs.next());
            assertEquals(sid.longValue(), rs.getLong("server_id"));
            assertEquals(eid.longValue(), rs.getLong("errata_id"));
            assertEquals(pid.longValue(), rs.getLong("package_id"));

            // make sure we don't have more
            assertFalse(rs.next());

            // now let's delete the above record
            rows = ErrataCacheManager.deleteNeededCache(sid, eid, pid);
            assertEquals(1, rows);

            rs = stmt.executeQuery("SELECT * FROM rhnServerNeededCache WHERE server_id = " + sid);
            assertFalse(rs.next());
        });
    }

    public static Server createServerNeedintErrataCache(User userIn) throws Exception {
        // create a lot of stuff to test this simple insert.
        Long oid = userIn.getOrg().getId();
        Server server = ServerFactoryTest.createTestServer(userIn);
        Errata e = ErrataFactoryTest.createTestErrata(oid);

        e = TestUtils.reload(e);
        Long sid = server.getId();
        Long eid = e.getId();

        Package p = e.getPackages().iterator().next();
        // insert record into table
        int rows = ErrataCacheManager.insertNeededErrataCache(sid, eid, p.getId());

        assertEquals(1, rows);
        return server;
    }

    @Test
    public void testInsertNeededErrataCache() throws Exception {
        // create a lot of stuff to test this simple insert.
        User user = UserTestUtils.createUser();
        Long oid = user.getOrg().getId();
        Server server = ServerFactoryTest.createTestServer(user);
        Errata e = ErrataFactoryTest.createTestErrata(oid);
        Long sid = server.getId();

        e = TestUtils.saveAndReload(e);
        Long eid = e.getId();

        Package p = e.getPackages().iterator().next();

        // insert record into table
        int rows = ErrataCacheManager.insertNeededErrataCache(sid, eid, p.getId());
        assertEquals(1, rows);

        // verify what was inserted
        HibernateFactory.getSession().doWork(connection -> {
            Statement stmt = connection.createStatement();
            ResultSet rs = stmt.executeQuery(
                "SELECT * FROM rhnServerNeededErrataCache WHERE server_id = " +
                        sid
            );
            assertTrue(rs.next());
            assertEquals(sid.longValue(), rs.getLong("server_id"));
            assertEquals(eid.longValue(), rs.getLong("errata_id"));

            // make sure we don't have more
            assertFalse(rs.next());
        });
    }

    @Test
    public void testDeleteNeededErrataCache() throws Exception {
        // create a lot of stuff to test this simple insert.
        Long oid = UserTestUtils.createOrg(this).getId();
        User user = new UserTestUtils.UserBuilder().orgId(oid).build();
        Server server = ServerFactoryTest.createTestServer(user);
        Errata e = ErrataFactoryTest.createTestErrata(oid);
        Long sid = server.getId();
        Long eid = e.getId();

        Package p = e.getPackages().iterator().next();

        // insert record into table
        HibernateFactory.getSession().doWork(connection -> {
            int rows = ErrataCacheManager.insertNeededErrataCache(sid, eid, p.getId());
            assertEquals(1, rows);

            // verify what was inserted
            Statement statement = connection.createStatement();
            ResultSet rs = statement.executeQuery(
                "SELECT * FROM rhnServerNeededErrataCache WHERE server_id = " +
                        sid
            );
            assertTrue(rs.next());
            assertEquals(sid.longValue(), rs.getLong("server_id"));
            assertEquals(eid.longValue(), rs.getLong("errata_id"));

            // make sure we don't have more
            assertFalse(rs.next());

            // now let's delete the above record
            rows = ErrataCacheManager.deleteNeededErrataCache(sid, eid);
            assertEquals(1, rows);

            rs = statement.executeQuery(
                "SELECT * FROM rhnServerNeededErrataCache WHERE server_id = " +
                        sid
            );
            assertFalse(rs.next());
        });
    }

    @Test
    public void testPackagesNeedingUpdates() throws Exception {
        // create a lot of stuff to test this simple insert.
        Org org = UserTestUtils.createOrg(this);
        Long oid = org.getId();
        User user = new UserTestUtils.UserBuilder().orgId(oid).build();
        Server server = ServerFactoryTest.createTestServer(user);
        Package pkg = PackageTest.createTestPackage(org);
        Errata e = ErrataFactoryTest.createTestErrata(oid);
        Long sid = server.getId();
        Long eid = e.getId();
        Long pid = pkg.getId();

        // insert record into table
        int rows = ErrataCacheManager.insertNeededErrataCache(
                sid, eid, pid);
        assertEquals(1, rows);

        DataResult<ErrataCacheDto> dr = ErrataCacheManager.packagesNeedingUpdates(server.getId());

        assertFalse(dr.isEmpty());
        assertEquals(1, dr.size());

        for (Object oIn : dr) {
            ErrataCacheDto ecd = (ErrataCacheDto) oIn;
            assertNotNull(ecd);
            assertEquals(server.getId(), ecd.getServerId());
            assertEquals(pkg.getId(), ecd.getPackageId());
            assertEquals(e.getId(), ecd.getErrataId());
        }
    }

    @Test
    public void testAllServerIdsForOrg() throws Exception {
        // create a lot of stuff to test this simple insert.
        Org org = UserTestUtils.createOrg(this);
        User user = new UserTestUtils.UserBuilder().orgId(org.getId()).build();
        ServerFactoryTest.createTestServer(user);

        DataResult<Row> dr = ErrataCacheManager.allServerIdsForOrg(org);
        assertFalse(dr.isEmpty());
        assertTrue(dr.size() >= 1);
    }

    /**
     * Adding an erratum to a channel must write rhnChannelErrata by id.
     * Reason being that going through channel.addErrata()would make Hibernate load the whole Channel.erratas
     * collection (all errata of the channel) into the session.
     */
    @Test
    public void testAddErrataRefreshingDoesNotLoadChannelErrata() {
        User user = UserTestUtils.createUser(this);
        Channel channel = ChannelFactoryTest.createTestChannel(user);
        Errata errataExisting = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        Errata errataNew = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        // Add an erratum, so there is a non-empty collection that could be loaded
        ChannelFactory.addErrataToChannel(Set.of(errataExisting.getId()), channel.getId());

        // start from an empty session, as a new request would, so the channel's collection is not initialized
        HibernateFactory.getSession().flush();
        HibernateFactory.getSession().clear();
        channel = ChannelFactory.lookupById(channel.getId());
        errataNew = ErrataFactory.lookupById(errataNew.getId());

        // statistics are global to the session factory
        Statistics stats = HibernateFactory.getSession().getSessionFactory().getStatistics();
        boolean statsEnabled = stats.isStatisticsEnabled();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            ErrataCacheManager.addErrataRefreshing(Set.of(channel), errataNew);
            // adding it again must not hit the unique index rhn_ce_ce_uq (the insert uses ON CONFLICT DO NOTHING)
            ErrataCacheManager.addErrataRefreshing(Set.of(channel), errataNew);

            // assert hibernate never initializes the channel's errata collection
            assertEquals(0, stats.getCollectionStatistics(Channel.class.getName() + ".erratas").getLoadCount());
        }
        finally {
            // restore stats settings
            stats.setStatisticsEnabled(statsEnabled);
        }
        // assert both erratas are in fact in the db and are associated with the channel
        List<Long> channelErrataIds = HibernateFactory.getSession()
                .createNativeQuery("SELECT errata_id FROM rhnChannelErrata WHERE channel_id = :cid", Long.class)
                .setParameter("cid", channel.getId())
                .getResultList();
        assertEquals(Set.of(errataExisting.getId(), errataNew.getId()), new HashSet<>(channelErrataIds));
        assertEquals(2, channelErrataIds.size());

    }

    /**
     * Tests that deleting the cache entries of a channel keeps the entries of the other channels of the same
     * systems.
     */
    @Test
    public void testDeleteCacheEntriesForChannelKeepsOtherChannels() throws Exception {
        User user = UserTestUtils.createUser(this);
        Server server = ServerFactoryTest.createTestServer(user);
        Channel channelA = ChannelFactoryTest.createTestChannel(user);
        Channel channelB = ChannelTestUtils.createChildChannel(user, channelA);
        SystemManager.subscribeServerToChannel(user, server, channelA);
        SystemManager.subscribeServerToChannel(user, server, channelB);
        Errata errata = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        Package pkg = errata.getPackages().iterator().next();
        HibernateFactory.getSession().flush();
        for (Channel channel : List.of(channelA, channelB)) {
            HibernateFactory.getSession()
                    .createNativeQuery("INSERT INTO rhnServerNeededCache (server_id, errata_id, package_id, " +
                            "channel_id) VALUES (:sid, :eid, :pid, :cid)")
                    .setParameter("sid", server.getId())
                    .setParameter("eid", errata.getId())
                    .setParameter("pid", pkg.getId())
                    .setParameter("cid", channel.getId())
                    .executeUpdate();
        }

        ErrataCacheManager.deleteCacheEntriesForChannelPackages(channelA.getId(), List.of(pkg.getId()));
        assertEquals(List.of(channelB.getId()), listCacheChannelIds(server));

        // the same for the errata
        ErrataCacheManager.deleteCacheEntriesForChannelErrata(channelB.getId(), List.of(errata.getId()));
        assertEquals(List.of(), listCacheChannelIds(server));
    }

    /**
     * Tests that the packages can be deleted from the cache of all the channels of the systems of a channel, as
     * needed when a patch is retracted.
     */
    @Test
    public void testDeleteCacheEntriesForSystemsOfChannelPackages() throws Exception {
        User user = UserTestUtils.createUser(this);
        Server server = ServerFactoryTest.createTestServer(user);
        Channel channelA = ChannelFactoryTest.createTestChannel(user);
        Channel channelB = ChannelTestUtils.createChildChannel(user, channelA);
        SystemManager.subscribeServerToChannel(user, server, channelA);
        SystemManager.subscribeServerToChannel(user, server, channelB);
        Errata errata = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        Package pkg = errata.getPackages().iterator().next();
        HibernateFactory.getSession().flush();
        for (Channel channel : List.of(channelA, channelB)) {
            HibernateFactory.getSession()
                    .createNativeQuery("INSERT INTO rhnServerNeededCache (server_id, errata_id, package_id, " +
                            "channel_id) VALUES (:sid, :eid, :pid, :cid)")
                    .setParameter("sid", server.getId())
                    .setParameter("eid", errata.getId())
                    .setParameter("pid", pkg.getId())
                    .setParameter("cid", channel.getId())
                    .executeUpdate();
        }

        // the entries of channel B are deleted as well
        ErrataCacheManager.deleteCacheEntriesForSystemsOfChannelPackages(channelA.getId(), List.of(pkg.getId()));
        assertEquals(List.of(), listCacheChannelIds(server));
    }

    /**
     * Tests moving a package from one channel to another, with the cache of the target channel calculated before
     * the cache of the source channel is cleaned up. The cache of the target channel must stay complete.
     */
    @Test
    public void testMovePackageBetweenChannelsKeepsCache() throws Exception {
        User user = UserTestUtils.createUser(this);
        Server server = ServerFactoryTest.createTestServer(user);
        Channel channelA = ChannelFactoryTest.createTestChannel(user);
        Channel channelB = ChannelTestUtils.createChildChannel(user, channelA);
        SystemManager.subscribeServerToChannel(user, server, channelA);
        SystemManager.subscribeServerToChannel(user, server, channelB);

        // the system has an older version of the package installed
        Package installed = PackageTest.createTestPackage(user.getOrg());
        Package newer = PackageTest.createTestPackage(user.getOrg());
        newer.setPackageName(installed.getPackageName());
        newer.setPackageArch(installed.getPackageArch());
        newer.setPackageEvr(PackageEvrFactory.lookupOrCreatePackageEvr(installed.getPackageEvr().getEpoch(),
                installed.getPackageEvr().getVersion(), "2", server.getPackageType()));
        InstalledPackage ip = new InstalledPackage();
        ip.setServer(server);
        ip.setArch(installed.getPackageArch());
        ip.setEvr(installed.getPackageEvr());
        ip.setName(installed.getPackageName());
        TestUtils.save(ip);
        channelA.addPackage(newer);
        channelB.addPackage(newer);
        HibernateFactory.getSession().flush();

        List<Long> pids = List.of(newer.getId());
        ErrataCacheManager.insertCacheForChannelPackages(channelA.getId(), null, pids);
        assertEquals(List.of(channelA.getId()), listCacheChannelIds(server));

        // the package is added to B first, and removed from A afterwards
        ErrataCacheManager.insertCacheForChannelPackages(channelB.getId(), null, pids);
        ErrataCacheManager.deleteCacheEntriesForChannelPackages(channelA.getId(), pids);

        assertEquals(List.of(channelB.getId()), listCacheChannelIds(server));
    }

    /**
     * Tests that no cache entries are inserted for packages which are not in the channel anymore, like when they were
     * removed from the channel after the cache calculation was scheduled.
     */
    @Test
    public void testInsertCacheSkipsPackagesRemovedFromChannel() throws Exception {
        User user = UserTestUtils.createUser(this);
        Server server = ServerFactoryTest.createTestServer(user);
        Channel channel = ChannelFactoryTest.createTestChannel(user);
        SystemManager.subscribeServerToChannel(user, server, channel);

        Package installed = PackageTest.createTestPackage(user.getOrg());
        Package newer = PackageTest.createTestPackage(user.getOrg());
        Package removed = PackageTest.createTestPackage(user.getOrg());
        for (Package pkg : List.of(newer, removed)) {
            pkg.setPackageName(installed.getPackageName());
            pkg.setPackageArch(installed.getPackageArch());
        }
        newer.setPackageEvr(PackageEvrFactory.lookupOrCreatePackageEvr(installed.getPackageEvr().getEpoch(),
                installed.getPackageEvr().getVersion(), "2", server.getPackageType()));
        removed.setPackageEvr(PackageEvrFactory.lookupOrCreatePackageEvr(installed.getPackageEvr().getEpoch(),
                installed.getPackageEvr().getVersion(), "3", server.getPackageType()));
        InstalledPackage ip = new InstalledPackage();
        ip.setServer(server);
        ip.setArch(installed.getPackageArch());
        ip.setEvr(installed.getPackageEvr());
        ip.setName(installed.getPackageName());
        TestUtils.save(ip);
        // both packages were added to the channel, but one was removed again before its cache was calculated
        channel.addPackage(newer);
        HibernateFactory.getSession().flush();

        ErrataCacheManager.insertCacheForChannelPackages(channel.getId(), null,
                List.of(newer.getId(), removed.getId()));

        List<Long> cachedPackageIds = HibernateFactory.getSession()
                .createNativeQuery("SELECT package_id FROM rhnServerNeededCache WHERE server_id = :sid", Long.class)
                .setParameter("sid", server.getId())
                .getResultList();
        assertEquals(List.of(newer.getId()), cachedPackageIds);
    }

    private static List<Long> listCacheChannelIds(Server server) {
        return HibernateFactory.getSession()
                .createNativeQuery("SELECT channel_id FROM rhnServerNeededCache WHERE server_id = :sid", Long.class)
                .setParameter("sid", server.getId())
                .getResultList();
    }
}
