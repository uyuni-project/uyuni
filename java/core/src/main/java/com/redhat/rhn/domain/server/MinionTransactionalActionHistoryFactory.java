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

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.server.MinionTransactionalActionHistory.ProgressStatus;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Optional;

/**
 * Persistence for {@link MinionTransactionalActionHistory}.
 */
public class MinionTransactionalActionHistoryFactory extends HibernateFactory {

    private static final Logger LOG = LogManager.getLogger(MinionTransactionalActionHistoryFactory.class);

    @Override
    protected Logger getLogger() {
        return LOG;
    }

    /**
     * Lookup the history of an action on a minion.
     *
     * @param minionServerId minion server id
     * @param actionId action id
     * @return the history, if tracked
     */
    public Optional<MinionTransactionalActionHistory> lookupById(Long minionServerId, Long actionId) {
        return Optional.ofNullable(getSession().find(MinionTransactionalActionHistory.class,
                new MinionTransactionalActionHistoryId(minionServerId, actionId)));
    }

    /**
     * Lookup the history associated with a snapshot refresh action.
     *
     * @param minionServerId minion server id
     * @param snapshotRefreshActionId snapshot refresh action id
     * @return the history, if one is associated
     */
    public Optional<MinionTransactionalActionHistory> lookupBySnapshotRefreshAction(
            Long minionServerId, Long snapshotRefreshActionId) {
        return getSession().createQuery("""
                FROM MinionTransactionalActionHistory history
                 WHERE history.minionServerId = :minionServerId
                   AND history.snapshotRefreshActionId = :snapshotRefreshActionId
                """, MinionTransactionalActionHistory.class)
                .setParameter("minionServerId", minionServerId)
                .setParameter("snapshotRefreshActionId", snapshotRefreshActionId)
                .uniqueResultOptional();
    }

    /**
     * List the histories of an action on the given minions.
     *
     * @param actionId action id
     * @param minionServerIds minion server ids
     * @return the histories found
     */
    public List<MinionTransactionalActionHistory> listByActionAndMinions(
            Long actionId, Collection<Long> minionServerIds) {
        return getSession().createQuery("""
                FROM MinionTransactionalActionHistory history
                 WHERE history.actionId = :actionId
                   AND history.minionServerId in (:minionServerIds)
                """, MinionTransactionalActionHistory.class)
                .setParameter("actionId", actionId)
                .setParameterList("minionServerIds", minionServerIds)
                .getResultList();
    }

    /**
     * List the histories of a minion that are still waiting for a reboot.
     *
     * @param minionServerId minion server id
     * @return the pending histories
     */
    public List<MinionTransactionalActionHistory> listPendingReboot(Long minionServerId) {
        return getSession().createQuery("""
                FROM MinionTransactionalActionHistory history
                 WHERE history.minionServerId = :minionServerId
                   AND history.rebootRequired = true
                   AND history.rebootStatus = :pendingStatus
                   AND history.afterRebootStatus = :pendingStatus
                """, MinionTransactionalActionHistory.class)
                .setParameter("minionServerId", minionServerId)
                .setParameter("pendingStatus", ProgressStatus.PENDING)
                .getResultList();
    }

    /**
     * List the histories of a minion that are still waiting for a reboot and
     * whose prerequisite ran before the given boot time.
     *
     * @param minionServerId minion server id
     * @param bootTime boot time of the minion
     * @return the pending histories
     */
    public List<MinionTransactionalActionHistory> listPendingRebootBefore(Long minionServerId,
                                                                                 Date bootTime) {
        return getSession().createQuery("""
                FROM MinionTransactionalActionHistory history
                 WHERE history.minionServerId = :minionServerId
                   AND history.rebootRequired = true
                   AND history.rebootStatus = :pendingStatus
                   AND history.afterRebootStatus = :pendingStatus
                   AND history.prerequisiteAt < :bootTime
                """, MinionTransactionalActionHistory.class)
                .setParameter("minionServerId", minionServerId)
                .setParameter("pendingStatus", ProgressStatus.PENDING)
                .setParameter("bootTime", bootTime)
                .getResultList();
    }

    /**
     * Persist a new history.
     *
     * @param history the history to persist
     */
    public void save(MinionTransactionalActionHistory history) {
        getSession().persist(history);
    }
}
