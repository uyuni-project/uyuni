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
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */
package com.redhat.rhn.taskomatic.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactory;
import com.redhat.rhn.domain.channel.ChannelFactoryTest;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.rhnpackage.PackageTest;
import com.redhat.rhn.testing.BaseTestCaseWithUser;

import org.junit.jupiter.api.Test;

import java.sql.PreparedStatement;
import java.sql.ResultSet;

/**
 * Tests for {@link OrphanPackageCleanup}.
 */
public class OrphanPackageCleanupTest extends BaseTestCaseWithUser {

    @Test
    public void testGetConfigNamespace() {
        assertEquals("orphan_package_cleanup", new OrphanPackageCleanup().getConfigNamespace());
    }

    @Test
    public void testRemovesOnlyOldOrphanPackages() throws Exception {
        Package oldOrphan = PackageTest.createTestPackage(user.getOrg());
        oldOrphan.setPath("redhat/1/old-orphan.rpm");
        Package recentOrphan = PackageTest.createTestPackage(user.getOrg());
        recentOrphan.setPath("redhat/1/recent-orphan.rpm");
        Package inChannelPkg = PackageTest.createTestPackage(user.getOrg());
        inChannelPkg.setPath("redhat/1/in-channel.rpm");

        Channel channel = ChannelFactoryTest.createTestChannel(user);
        channel.addPackage(inChannelPkg);
        ChannelFactory.save(channel);
        HibernateFactory.getSession().flush();

        HibernateFactory.getSession().doWork(connection -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "UPDATE rhnPackage SET modified = current_timestamp - interval '72' hour " +
                    "WHERE id IN (?, ?)")) {
                ps.setLong(1, oldOrphan.getId());
                ps.setLong(2, inChannelPkg.getId());
                ps.executeUpdate();
            }
        });
        HibernateFactory.getSession().clear();

        new OrphanPackageCleanup().execute(null);

        assertNull(HibernateFactory.getSession().get(Package.class, oldOrphan.getId()));
        assertNotNull(HibernateFactory.getSession().get(Package.class, recentOrphan.getId()));
        assertNotNull(HibernateFactory.getSession().get(Package.class, inChannelPkg.getId()));

        HibernateFactory.getSession().doWork(connection -> {
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT COUNT(*) FROM rhnPackageFileDeleteQueue WHERE path = ?")) {
                ps.setString(1, "redhat/1/old-orphan.rpm");
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertTrue(rs.getInt(1) >= 1);
                }
            }
        });
    }
}
