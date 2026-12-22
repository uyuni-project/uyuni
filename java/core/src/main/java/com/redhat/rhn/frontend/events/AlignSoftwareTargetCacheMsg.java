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
 * Message bearing data for {@link AlignSoftwareTargetCacheAction}: the errata and packages removed from an aligned
 * target for which the errata cache entries need to be deleted, and the errata and packages added to it for which
 * they need to be calculated after the alignment transaction has finished.
 * <p>
 * The work is done in steps, each in its own transaction: a chunk of removed errata and a chunk of removed packages,
 * then one added erratum at a time, then a chunk of added packages at a time. The message describes the next
 * step, and the action publishes the message for the following step when it is done. So there is only one message
 * per target at a time, and the order of the steps (the cache of the errata has to be inserted before the one of the
 * packages) does not depend on the number of message dispatchers. If a step fails, the chain ends.
 */
public class AlignSoftwareTargetCacheMsg implements EventDatabaseMessage {

    private static final int PACKAGE_CHUNK_SIZE = 500;

    private final Long targetId;
    private final Long userId;
    private final List<Long> removedErrataIds;
    private final List<Long> removedPackageIds;
    private final List<Long> addedErrataIds;
    private final List<Long> addedPackageIds;
    private final int removedErrataAndPackagesDone;
    private final int addedErrataDone;
    private final int addedPackagesDone;
    private final Transaction txn;

    /**
     * Constructor for the first step
     * @param targetIdIn the id of the aligned {@link com.redhat.rhn.domain.contentmgmt.SoftwareEnvironmentTarget}
     * @param userIdIn the id of the user who started the alignment
     * @param removedErrataIdsIn the ids of the errata removed from the target channel
     * @param removedPackageIdsIn the ids of the packages removed from the target channel
     * @param addedErrataIdsIn the ids of the errata added to the target channel
     * @param addedPackageIdsIn the ids of the packages added to the target channel
     */
    public AlignSoftwareTargetCacheMsg(Long targetIdIn, Long userIdIn, List<Long> removedErrataIdsIn,
            List<Long> removedPackageIdsIn, List<Long> addedErrataIdsIn, List<Long> addedPackageIdsIn) {
        this(targetIdIn, userIdIn, List.copyOf(removedErrataIdsIn), List.copyOf(removedPackageIdsIn),
                List.copyOf(addedErrataIdsIn), List.copyOf(addedPackageIdsIn), 0, 0, 0);
    }

    private AlignSoftwareTargetCacheMsg(Long targetIdIn, Long userIdIn,
            List<Long> removedErrataIdsIn, List<Long> removedPackageIdsIn, List<Long> addedErrataIdsIn,
            List<Long> addedPackageIdsIn, int removedErrataAndPackagesDoneIn, int addedErrataDoneIn,
            int addedPackagesDoneIn) {
        this.targetId = targetIdIn;
        this.userId = userIdIn;
        this.removedErrataIds = removedErrataIdsIn;
        this.removedPackageIds = removedPackageIdsIn;
        this.addedErrataIds = addedErrataIdsIn;
        this.addedPackageIds = addedPackageIdsIn;
        this.removedErrataAndPackagesDone = removedErrataAndPackagesDoneIn;
        this.addedErrataDone = addedErrataDoneIn;
        this.addedPackagesDone = addedPackagesDoneIn;
        this.txn = HibernateFactory.getSession().getTransaction();
    }

    /**
     * @return the id of the aligned target
     */
    public Long getTargetId() {
        return targetId;
    }

    /**
     * @return the ids of the errata to delete the cache entries for in this step
     */
    public List<Long> getRemovedErrataIds() {
        return chunk(removedErrataIds, removedErrataAndPackagesDone);
    }

    /**
     * @return the ids of the packages to delete the cache entries for in this step
     */
    public List<Long> getRemovedPackageIds() {
        return chunk(removedPackageIds, removedErrataAndPackagesDone);
    }

    private static List<Long> chunk(List<Long> ids, int from) {
        int start = Math.min(from, ids.size());
        return ids.subList(start, Math.min(start + PACKAGE_CHUNK_SIZE, ids.size()));
    }

    /**
     * The removed errata and the removed packages are handled in parallel, a chunk of each per step, so the number
     * of items to process is the size of the longer list.
     */
    private int removedErrataAndPackagesTotal() {
        return Math.max(removedErrataIds.size(), removedPackageIds.size());
    }

    private boolean allRemovedErrataAndPackagesDone() {
        return removedErrataAndPackagesDone >= removedErrataAndPackagesTotal();
    }

    private int removedErrataAndPackagesInThisStep() {
        return allRemovedErrataAndPackagesDone() ? 0 : PACKAGE_CHUNK_SIZE;
    }

    /**
     * Every added erratum is handled in a step of its own, because calculating its cache entries and releasing its
     * notification can already be a big operation.
     *
     * @return a list with the id of the next added erratum to calculate the cache entries for in this step, or an
     * empty list if this step does not handle an added erratum
     */
    public List<Long> getAddedErrataIds() {
        if (!allRemovedErrataAndPackagesDone()) {
            return Collections.emptyList();
        }
        if (addedErrataDone < addedErrataIds.size()) {
            return addedErrataIds.subList(addedErrataDone, addedErrataDone + 1);
        }
        return Collections.emptyList();
    }

    /**
     * @return the ids of the packages to calculate the cache entries for in this step
     */
    public List<Long> getAddedPackageIds() {
        if (!allRemovedErrataAndPackagesDone() || addedErrataDone < addedErrataIds.size()) {
            return Collections.emptyList();
        }
        return chunk(addedPackageIds, addedPackagesDone);
    }

    /**
     * @return true if this is the last step for the target, so the alignment can be finished with it
     */
    public boolean isLast() {
        return removedErrataAndPackagesDone + removedErrataAndPackagesInThisStep() >= removedErrataAndPackagesTotal() &&
                addedErrataDone + getAddedErrataIds().size() >= addedErrataIds.size() &&
                addedPackagesDone + getAddedPackageIds().size() >= addedPackageIds.size();
    }

    /**
     * Creates the message for the step after this one
     * @return the message for the next step
     */
    public AlignSoftwareTargetCacheMsg next() {
        return new AlignSoftwareTargetCacheMsg(targetId, userId, removedErrataIds, removedPackageIds, addedErrataIds,
                addedPackageIds, removedErrataAndPackagesDone + removedErrataAndPackagesInThisStep(),
                addedErrataDone + getAddedErrataIds().size(),
                addedPackagesDone + getAddedPackageIds().size());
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
        return "AlignSoftwareTargetCacheMsg[target=" + targetId + ", removed " + removedErrataAndPackagesDone + "/" +
                removedErrataAndPackagesTotal() +
                ", errata " + addedErrataDone + "/" + addedErrataIds.size() +
                ", packages " + addedPackagesDone + "/" + addedPackageIds.size() + "]";
    }
}
