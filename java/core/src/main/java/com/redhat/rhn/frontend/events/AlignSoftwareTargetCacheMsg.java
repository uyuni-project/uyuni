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

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.common.messaging.EventDatabaseMessage;

import org.hibernate.Transaction;

import java.util.Collections;
import java.util.List;

/**
 * Message bearing data for {@link AlignSoftwareTargetCacheAction}: the packages removed from an aligned target for
 * which the errata cache entries need to be deleted, and the errata and packages added to it for which they need to
 * be calculated after the alignment transaction has finished.
 * <p>
 * The work is done in steps, each in its own transaction: a chunk of removed packages, then one erratum at a time,
 * then a chunk of added packages at a time. The message describes the next step, and the action publishes the
 * message for the following step when it is done. So there is only one message per target at a time, and the order
 * of the steps (the cache of the errata has to be inserted before the one of the packages) does not depend on the
 * number of message dispatchers. If a step fails, the chain ends.
 */
public class AlignSoftwareTargetCacheMsg implements EventDatabaseMessage {

    private static final int PACKAGE_CHUNK_SIZE = 500;

    private final Long targetId;
    private final Long userId;
    private final List<Long> removedPackageIds;
    private final List<Long> errataIds;
    private final List<Long> packageIds;
    private final int removedDone;
    private final int errataDone;
    private final int packagesDone;
    private final Transaction txn;

    /**
     * Constructor for the first step
     * @param targetIdIn the id of the aligned {@link com.redhat.rhn.domain.contentmgmt.SoftwareEnvironmentTarget}
     * @param userIdIn the id of the user who started the alignment
     * @param removedPackageIdsIn the ids of the packages removed from the target channel
     * @param errataIdsIn the ids of the errata added to the target channel
     * @param packageIdsIn the ids of the packages added to the target channel
     */
    public AlignSoftwareTargetCacheMsg(Long targetIdIn, Long userIdIn, List<Long> removedPackageIdsIn,
            List<Long> errataIdsIn, List<Long> packageIdsIn) {
        this(targetIdIn, userIdIn, List.copyOf(removedPackageIdsIn), List.copyOf(errataIdsIn),
                List.copyOf(packageIdsIn), 0, 0, 0);
    }

    private AlignSoftwareTargetCacheMsg(Long targetIdIn, Long userIdIn,
            List<Long> removedPackageIdsIn, List<Long> errataIdsIn, List<Long> packageIdsIn, int removedDoneIn,
            int errataDoneIn, int packagesDoneIn) {
        this.targetId = targetIdIn;
        this.userId = userIdIn;
        this.removedPackageIds = removedPackageIdsIn;
        this.errataIds = errataIdsIn;
        this.packageIds = packageIdsIn;
        this.removedDone = removedDoneIn;
        this.errataDone = errataDoneIn;
        this.packagesDone = packagesDoneIn;
        this.txn = HibernateFactory.getSession().getTransaction();
    }

    /**
     * @return the id of the aligned target
     */
    public Long getTargetId() {
        return targetId;
    }

    /**
     * @return the ids of the packages to delete the cache entries for in this step
     */
    public List<Long> getRemovedPackageIds() {
        return removedPackageIds.subList(removedDone,
                Math.min(removedDone + PACKAGE_CHUNK_SIZE, removedPackageIds.size()));
    }

    /**
     * @return the ids of the errata to calculate the cache entries for in this step
     */
    public List<Long> getErrataIds() {
        if (removedDone < removedPackageIds.size()) {
            return Collections.emptyList();
        }
        if (errataDone < errataIds.size()) {
            return errataIds.subList(errataDone, errataDone + 1);
        }
        return Collections.emptyList();
    }

    /**
     * @return the ids of the packages to calculate the cache entries for in this step
     */
    public List<Long> getPackageIds() {
        if (removedDone < removedPackageIds.size() || errataDone < errataIds.size()) {
            return Collections.emptyList();
        }
        return packageIds.subList(packagesDone, Math.min(packagesDone + PACKAGE_CHUNK_SIZE, packageIds.size()));
    }

    /**
     * @return true if this is the last step for the target, so the alignment can be finished with it
     */
    public boolean isLast() {
        return removedDone + getRemovedPackageIds().size() >= removedPackageIds.size() &&
                errataDone + getErrataIds().size() >= errataIds.size() &&
                packagesDone + getPackageIds().size() >= packageIds.size();
    }

    /**
     * Creates the message for the step after this one
     * @return the message for the next step
     */
    public AlignSoftwareTargetCacheMsg next() {
        return new AlignSoftwareTargetCacheMsg(targetId, userId, removedPackageIds, errataIds, packageIds,
                removedDone + getRemovedPackageIds().size(), errataDone + getErrataIds().size(),
                packagesDone + getPackageIds().size());
    }

    @Override
    public Transaction getTransaction() {
        return txn;
    }

    @Override
    public String toText() {
        return toString();
    }

    @Override
    public Long getUserId() {
        return userId;
    }

    @Override
    public String toString() {
        return "AlignSoftwareTargetCacheMsg[target=" + targetId + ", removed packages " + removedDone + "/" +
                removedPackageIds.size() + ", errata " + errataDone + "/" + errataIds.size() +
                ", packages " + packagesDone + "/" + packageIds.size() + "]";
    }
}
