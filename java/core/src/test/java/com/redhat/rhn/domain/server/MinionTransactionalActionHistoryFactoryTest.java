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
package com.redhat.rhn.domain.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.server.MinionTransactionalActionHistory.ProgressStatus;
import com.redhat.rhn.manager.action.ActionManager;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.TestUtils;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tests for {@link MinionTransactionalActionHistoryFactory}.
 */
public class MinionTransactionalActionHistoryFactoryTest extends BaseTestCaseWithUser {

    private final MinionTransactionalActionHistoryFactory factory = new MinionTransactionalActionHistoryFactory();

    @Test
    public void testSaveWhenNewHistoryExpectLookupByIdFindsIt() {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        Long actionId = scheduleAction(minion);
        assertTrue(factory.lookupById(minion.getId(), actionId).isEmpty());

        factory.save(MinionTransactionalActionHistory.create(minion.getId(), actionId));
        TestUtils.flushAndClearSession();

        MinionTransactionalActionHistory found = factory.lookupById(minion.getId(), actionId).orElseThrow();
        assertEquals(minion.getId(), found.getMinionServerId());
        assertEquals(actionId, found.getActionId());
        assertEquals(ProgressStatus.PENDING, found.getPrerequisiteStatus());
    }

    @Test
    public void testLookupBySnapshotRefreshActionWhenAssociatedExpectHistory() {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        MinionTransactionalActionHistory history = MinionTransactionalActionHistory.create(minion.getId(),
                scheduleAction(minion));
        Long refreshActionId = scheduleAction(minion);
        history.recordSnapshotRefreshAction(refreshActionId);
        persist(history);

        Optional<MinionTransactionalActionHistory> found =
                factory.lookupBySnapshotRefreshAction(minion.getId(), refreshActionId);

        assertEquals(history.getActionId(), found.orElseThrow().getActionId());
        assertTrue(factory.lookupBySnapshotRefreshAction(minion.getId(), history.getActionId()).isEmpty());
    }

    @Test
    public void testListByActionAndMinionsWhenSomeMinionsTrackedExpectOnlyRequestedTrackedMinions() {
        MinionServer tracked = MinionServerFactoryTest.createTestMinionServer(user);
        MinionServer untracked = MinionServerFactoryTest.createTestMinionServer(user);
        MinionServer notRequested = MinionServerFactoryTest.createTestMinionServer(user);
        Long actionId = ActionManager.scheduleApplyStates(user,
                List.of(tracked.getId(), untracked.getId(), notRequested.getId()),
                List.of("formulas"), new Date()).getId();
        persist(MinionTransactionalActionHistory.create(tracked.getId(), actionId));
        persist(MinionTransactionalActionHistory.create(notRequested.getId(), actionId));

        List<MinionTransactionalActionHistory> found =
                factory.listByActionAndMinions(actionId, List.of(tracked.getId(), untracked.getId()));

        assertEquals(Set.of(tracked.getId()), minionIds(found));
    }

    @Test
    public void testListPendingRebootWhenOnlyOneActionWaitsExpectOnlyThatAction() {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        MinionTransactionalActionHistory waiting = createWaitingForReboot(minion);
        MinionTransactionalActionHistory completed = MinionTransactionalActionHistory.create(minion.getId(),
                scheduleAction(minion));
        completed.recordTransactionalStateApplied();
        completed.recordSnapshotReconciliation(false, false);
        persist(completed);

        List<MinionTransactionalActionHistory> found = factory.listPendingReboot(minion.getId());

        assertEquals(List.of(waiting.getActionId()), actionIds(found));
    }

    @Test
    public void testListPendingRebootBeforeWhenBootAfterPrerequisiteExpectHistory() {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        MinionTransactionalActionHistory waiting = createWaitingForReboot(minion);
        Date bootTime = Date.from(Instant.now().plus(1, ChronoUnit.HOURS));

        List<MinionTransactionalActionHistory> found = factory.listPendingRebootBefore(minion.getId(), bootTime);

        assertEquals(List.of(waiting.getActionId()), actionIds(found));
    }

    @Test
    public void testListPendingRebootBeforeWhenBootBeforePrerequisiteExpectEmpty() {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        createWaitingForReboot(minion);
        Date bootTime = Date.from(Instant.now().minus(1, ChronoUnit.HOURS));

        List<MinionTransactionalActionHistory> found = factory.listPendingRebootBefore(minion.getId(), bootTime);

        assertTrue(found.isEmpty());
    }

    private Long scheduleAction(MinionServer minion) {
        return ActionManager.scheduleApplyStates(user, List.of(minion.getId()), List.of("formulas"), new Date())
                .getId();
    }

    private MinionTransactionalActionHistory createWaitingForReboot(MinionServer minion) {
        MinionTransactionalActionHistory history = MinionTransactionalActionHistory.create(minion.getId(),
                scheduleAction(minion));
        history.recordTransactionalStateApplied();
        history.recordSnapshotReconciliation(true, true);
        persist(history);
        return history;
    }

    private void persist(MinionTransactionalActionHistory history) {
        factory.save(history);
        TestUtils.flushAndClearSession();
    }

    private static Set<Long> minionIds(List<MinionTransactionalActionHistory> histories) {
        return histories.stream().map(MinionTransactionalActionHistory::getMinionServerId).collect(Collectors.toSet());
    }

    private static List<Long> actionIds(List<MinionTransactionalActionHistory> histories) {
        return histories.stream().map(MinionTransactionalActionHistory::getActionId).toList();
    }
}
