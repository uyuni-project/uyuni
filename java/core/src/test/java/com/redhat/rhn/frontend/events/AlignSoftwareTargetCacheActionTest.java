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
package com.redhat.rhn.frontend.events;

import static com.redhat.rhn.domain.role.RoleFactory.ORG_ADMIN;
import static java.util.Collections.emptyList;
import static java.util.Optional.empty;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactory;
import com.redhat.rhn.domain.contentmgmt.ContentEnvironment;
import com.redhat.rhn.domain.contentmgmt.ContentProject;
import com.redhat.rhn.domain.contentmgmt.ContentProjectFactory;
import com.redhat.rhn.domain.contentmgmt.EnvironmentTarget.Status;
import com.redhat.rhn.domain.contentmgmt.SoftwareEnvironmentTarget;
import com.redhat.rhn.domain.errata.Errata;
import com.redhat.rhn.domain.errata.ErrataFactoryTest;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.manager.contentmgmt.ContentManager;
import com.redhat.rhn.manager.errata.ErrataManager;
import com.redhat.rhn.manager.errata.cache.ErrataCacheManager;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.taskomatic.task.errata.ErrataCacheWorker;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.ChannelTestUtils;
import com.redhat.rhn.testing.PackageTestUtils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

/**
 * Tests for {@link AlignSoftwareTargetCacheAction}
 */
public class AlignSoftwareTargetCacheActionTest extends BaseTestCaseWithUser {

    private Server server;
    private Channel channel;
    private Package newerPkg;
    private SoftwareEnvironmentTarget target;
    private final List<AlignSoftwareTargetCacheMsg> published = new ArrayList<>();
    private final AlignSoftwareTargetCacheAction action = new AlignSoftwareTargetCacheAction() {
        @Override
        protected void publish(AlignSoftwareTargetCacheMsg msg) {
            published.add(msg);
        }
    };

    @BeforeEach
    public void setUp() throws Exception {
        user.addPermanentRole(ORG_ADMIN);

        // the system has an old package installed, the channel has a newer one
        List<Package> packages = PackageTestUtils.createSubsequentPackages(user.getOrg());
        newerPkg = packages.get(1);

        channel = ChannelTestUtils.createBaseChannel(user);
        channel.setChecksumType(ChannelFactory.findChecksumTypeByLabel("sha256"));
        channel.addPackages(List.of(packages.get(0), newerPkg));

        server = ServerFactoryTest.createTestServer(user);
        SystemManager.subscribeServerToChannel(user, server, channel);
        PackageTestUtils.installPackageOnServer(packages.get(0), server);

        ContentManager contentManager = new ContentManager();
        ContentProject project = contentManager.createProject("cplabel", "cpname", "description", user);
        ContentEnvironment env = contentManager.createEnvironment(
                project.getLabel(), empty(), "fst", "first env", "desc", false, user);
        target = new SoftwareEnvironmentTarget(env, channel);
        target.setStatus(Status.BUILDING);
        ContentProjectFactory.save(target);
    }

    /**
     * The cache is calculated for the packages of the message and the target is finished by the last step
     */
    @Test
    public void testCalculatesCacheAndFinishesWithLastStep() {
        action.execute(new AlignSoftwareTargetCacheMsg(target.getId(), user.getId(), emptyList(), emptyList(),
                emptyList(),
                List.of(newerPkg.getId())));

        assertEquals(1, ErrataCacheManager.packagesNeedingUpdates(server.getId()).size());
        assertEquals(Status.GENERATING_REPODATA, target.getStatus());
        assertTrue(published.isEmpty());
    }

    /**
     * A step which is not the last one publishes the message for the next step and leaves the target building
     */
    @Test
    public void testPublishesNextStep() {
        // fill up with ids of packages which do not exist, so they cannot match the ids of other test packages
        List<Long> packageIds = LongStream.rangeClosed(Long.MAX_VALUE - 599, Long.MAX_VALUE).boxed()
                .collect(Collectors.toList());
        packageIds.set(0, newerPkg.getId());

        action.execute(new AlignSoftwareTargetCacheMsg(target.getId(), user.getId(), emptyList(), emptyList(),
                emptyList(),
                packageIds));

        assertEquals(1, ErrataCacheManager.packagesNeedingUpdates(server.getId()).size());
        assertEquals(Status.BUILDING, target.getStatus());
        assertEquals(1, published.size());
        assertEquals(100, published.get(0).getAddedPackageIds().size());
        assertTrue(published.get(0).isLast());
    }

    /**
     * The steps handle the removed errata and packages, then the errata one by one, and then the
     * packages in chunks. Only the last one is the last.
     */
    @Test
    public void testStepsOrder() {
        List<Long> packageIds = LongStream.rangeClosed(1, 1200).boxed().collect(Collectors.toList());
        List<Long> removedErrataIds = LongStream.rangeClosed(1, 600).boxed().collect(Collectors.toList());
        AlignSoftwareTargetCacheMsg step = new AlignSoftwareTargetCacheMsg(target.getId(), user.getId(),
                removedErrataIds, List.of(5L, 6L, 7L), List.of(10L, 20L), packageIds);

        List<String> steps = new ArrayList<>();
        while (true) {
            steps.add(step.getRemovedErrataIds().size() + "re" + step.getRemovedPackageIds().size() + "rp" +
                    step.getAddedErrataIds().size() + "e" + step.getAddedPackageIds().size() + "p");
            if (step.isLast()) {
                break;
            }
            step = step.next();
        }

        assertEquals(List.of("500re3rp0e0p", "100re0rp0e0p", "0re0rp1e0p", "0re0rp1e0p", "0re0rp0e500p",
                "0re0rp0e500p", "0re0rp0e200p"), steps);
    }

    /**
     * The cache entries of the removed packages are deleted by the first step
     */
    @Test
    public void testDeletesCacheOfRemovedPackages() {
        ErrataCacheManager.insertCacheForChannelPackages(channel.getId(), null, List.of(newerPkg.getId()));
        assertEquals(1, ErrataCacheManager.packagesNeedingUpdates(server.getId()).size());

        action.execute(new AlignSoftwareTargetCacheMsg(target.getId(), user.getId(), emptyList(),
                List.of(newerPkg.getId()), emptyList(), emptyList()));

        assertTrue(ErrataCacheManager.packagesNeedingUpdates(server.getId()).isEmpty());
        assertEquals(Status.GENERATING_REPODATA, target.getStatus());
    }

    /**
     * A message without anything to calculate finishes the target
     */
    @Test
    public void testNothingToCalculate() {
        var msg = new AlignSoftwareTargetCacheMsg(target.getId(), user.getId(), emptyList(), emptyList(), emptyList(),
                emptyList());
        assertTrue(msg.isLast());

        action.execute(msg);

        assertEquals(Status.GENERATING_REPODATA, target.getStatus());
    }

    /**
     * Nothing happens for a target which is not building anymore, e.g. because the alignment failed
     */
    @Test
    public void testSkipsTargetNotBuilding() {
        target.setStatus(Status.FAILED);

        action.execute(new AlignSoftwareTargetCacheMsg(target.getId(), user.getId(), emptyList(), emptyList(),
                emptyList(),
                List.of(newerPkg.getId())));

        assertTrue(ErrataCacheManager.packagesNeedingUpdates(server.getId()).isEmpty());
        assertEquals(Status.FAILED, target.getStatus());
        assertTrue(published.isEmpty());
    }

    /**
     * The notifications of the added errata stay pending while the cache is calculated. The last step requests the
     * repodata and releases them, so they are held back until the repodata are regenerated.
     */
    @Test
    public void testNotificationsReleasedWithRepodataRequestInLastStep() {
        Errata errata1 = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        Errata errata2 = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        ErrataManager.addPendingErrataNotification(errata1.getId(), channel.getId());
        ErrataManager.addPendingErrataNotification(errata2.getId(), channel.getId());

        action.execute(new AlignSoftwareTargetCacheMsg(target.getId(), user.getId(), emptyList(), emptyList(),
                List.of(errata1.getId(), errata2.getId()), emptyList()));

        // first step
        assertEquals(1, published.size());
        assertNull(ErrataManager.listErrataNotifications(errata1).get(0).get("next_action"));
        assertEquals(0, countRepodataRequests());

        action.execute(published.get(0));

        assertEquals(Status.GENERATING_REPODATA, target.getStatus());
        assertEquals(1, countRepodataRequests());
        assertNotNull(ErrataManager.listErrataNotifications(errata1).get(0).get("next_action"));
        assertNotNull(ErrataManager.listErrataNotifications(errata2).get(0).get("next_action"));
    }

    private int countRepodataRequests() {
        Long requests = HibernateFactory.getSession()
                .createNativeQuery("SELECT count(*) FROM rhnRepoRegenQueue WHERE channel_label = :label", Long.class)
                .setParameter("label", channel.getLabel())
                .getSingleResult();
        return requests.intValue();
    }

    /**
     * A failure marks the target as failed and schedules the recalculation of the cache of the channel
     */
    @Test
    public void testFailureMarksTargetFailedAndSchedulesCacheTask() throws Exception {
        var msg = new AlignSoftwareTargetCacheMsg(target.getId(), user.getId(), emptyList(), emptyList(), emptyList(),
                emptyList()) {
            @Override
            public List<Long> getAddedPackageIds() {
                throw new IllegalStateException("simulated failure");
            }
        };
        Errata errata = ErrataFactoryTest.createTestErrata(user.getOrg().getId());
        ErrataManager.addPendingErrataNotification(errata.getId(), channel.getId());
        RuntimeException e = assertThrows(RuntimeException.class, () -> action.execute(msg));
        // the chain ends
        assertTrue(published.isEmpty());

        action.getExceptionHandler().accept(e);

        assertEquals(Status.FAILED, target.getStatus());
        Long tasks = HibernateFactory.getSession()
                .createNativeQuery("SELECT count(*) FROM rhnTaskQueue WHERE task_name = :name AND task_data = :cid",
                        Long.class)
                .setParameter("name", ErrataCacheWorker.BY_CHANNEL)
                .setParameter("cid", channel.getId())
                .getSingleResult();
        assertEquals(1, tasks.intValue());
        // the repodata are requested before the notification is released
        assertEquals(1, countRepodataRequests());
        assertEquals(1, ErrataManager.listErrataNotifications(errata).size());
        assertNotNull(ErrataManager.listErrataNotifications(errata).get(0).get("next_action"));
    }
}
