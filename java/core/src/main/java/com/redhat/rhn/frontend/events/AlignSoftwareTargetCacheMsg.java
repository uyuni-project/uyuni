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

import java.util.List;

/**
 * Message bearing data for {@link AlignSoftwareTargetCacheAction}: the packages of an aligned target for which the
 * errata cache entries need to be calculated after the alignment transaction has finished.
 */
public class AlignSoftwareTargetCacheMsg implements EventDatabaseMessage {

    private final Long targetId;
    private final Long userId;
    private final List<Long> packageIds;
    private final boolean last;
    private final Transaction txn;

    /**
     * Standard constructor
     * @param targetIdIn the id of the aligned {@link com.redhat.rhn.domain.contentmgmt.SoftwareEnvironmentTarget}
     * @param userIdIn the id of the user who started the alignment
     * @param packageIdsIn the ids of the packages added to the target channel which are handled by this message
     * @param lastIn true if this is the last message for the target, so the alignment can be finished
     */
    public AlignSoftwareTargetCacheMsg(Long targetIdIn, Long userIdIn, List<Long> packageIdsIn, boolean lastIn) {
        this.targetId = targetIdIn;
        this.userId = userIdIn;
        this.packageIds = packageIdsIn;
        this.last = lastIn;
        this.txn = HibernateFactory.getSession().getTransaction();
    }

    /**
     * @return the id of the aligned target
     */
    public Long getTargetId() {
        return targetId;
    }

    /**
     * @return the ids of the packages to calculate the cache entries for
     */
    public List<Long> getPackageIds() {
        return packageIds;
    }

    /**
     * @return true if this is the last message for the target
     */
    public boolean isLast() {
        return last;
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
        return "AlignSoftwareTargetCacheMsg[target=" + targetId + ", packages=" + packageIds.size() +
                ", last=" + last + "]";
    }
}
