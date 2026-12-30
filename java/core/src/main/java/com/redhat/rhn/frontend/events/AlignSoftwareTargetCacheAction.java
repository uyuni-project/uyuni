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

import com.redhat.rhn.common.messaging.EventMessage;
import com.redhat.rhn.common.messaging.MessageAction;
import com.redhat.rhn.common.messaging.MessageQueue;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.contentmgmt.ContentProjectFactory;
import com.redhat.rhn.domain.contentmgmt.EnvironmentTarget.Status;
import com.redhat.rhn.domain.contentmgmt.SoftwareEnvironmentTarget;
import com.redhat.rhn.domain.user.UserFactory;
import com.redhat.rhn.manager.channel.ChannelManager;
import com.redhat.rhn.manager.contentmgmt.ContentManager;
import com.redhat.rhn.manager.errata.ErrataManager;
import com.redhat.rhn.manager.errata.cache.ErrataCacheManager;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.function.Consumer;

/**
 * Calculate the errata cache of the errata and packages added to a target by {@link AlignSoftwareTargetAction}.
 * <p>
 * The calculation is expensive and takes locks on many systems, so it is not done inside of the transaction of the
 * alignment, but in separate, short transactions, one step per message. The target stays in the status BUILDING until
 * the last step was processed. See {@link AlignSoftwareTargetCacheMsg}.
 */
public class AlignSoftwareTargetCacheAction implements MessageAction {

    private static final Logger LOG = LogManager.getLogger(AlignSoftwareTargetCacheAction.class);

    @Override
    public void execute(EventMessage msgIn) {
        AlignSoftwareTargetCacheMsg msg = (AlignSoftwareTargetCacheMsg) msgIn;

        SoftwareEnvironmentTarget target = ContentProjectFactory.lookupSwEnvironmentTargetById(msg.getTargetId())
                .orElse(null);
        if (target == null || target.getStatus() != Status.BUILDING) {
            // the alignment failed or the target is gone, there is nothing more to do
            LOG.warn("Skipping {}: target is missing or not in status BUILDING", msg);
            return;
        }

        try {
            Channel channel = target.getChannel();
            LOG.debug("Calculating errata cache: {}", msg);
            // a step handles either the removed errata and packages, or one added erratum, or added packages,
            // in this order. The notifications of the added errata stay pending until the last step.
            ErrataCacheManager.deleteCacheEntriesForChannelErrata(channel.getId(), msg.getRemovedErrataIds());
            ErrataCacheManager.deleteCacheEntriesForChannelPackages(channel.getId(), msg.getRemovedPackageIds());
            msg.getAddedErrataIds()
                    .forEach(errataId -> ErrataCacheManager.insertCacheForChannelErrata(channel.getId(), errataId));
            ErrataCacheManager.insertCacheForChannelPackages(channel.getId(), null, msg.getAddedPackageIds());

            if (msg.isLast()) {
                new ContentManager().requestRepodataRegen(channel, UserFactory.lookupById(msg.getUserId()));
                // the channel is in the repodata queue now, so the notifications are held back until it is done
                ErrataManager.releasePendingErrataNotifications(channel.getId());
                target.setStatus(Status.GENERATING_REPODATA);
                // the errata are committed now, so the search server can see them
                ErrataManager.updateSearchIndex();
                LOG.info("Finished aligning target {}", target.getId());
            }
            else {
                publish(msg.next());
            }
        }
        catch (Throwable t) {
            throw new AlignSoftwareTargetCacheException(target, t);
        }
    }

    /**
     * Publishes the message for the next step. The message is processed after the current transaction has been
     * committed, so a step is never skipped if its transaction fails.
     * @param msg the message
     */
    protected void publish(AlignSoftwareTargetCacheMsg msg) {
        MessageQueue.publishAfterCommit(msg);
    }

    @Override
    public boolean canRunConcurrently() {
        return false;
    }

    @Override
    public Consumer<Exception> getExceptionHandler() {
        return (e) -> {
            if (e instanceof AlignSoftwareTargetCacheException exc) {
                SoftwareEnvironmentTarget target = exc.getTarget();
                LOG.error("Error calculating the errata cache of target {}", target.getId(), e);
                target.setStatus(Status.FAILED);
                ContentProjectFactory.save(target);
                // the content is already aligned and a new build would not notice the missing cache entries,
                // so let taskomatic recalculate the cache of the channel. The notifications are released after the
                // repodata, which have not been requested yet, are regenerated.
                ErrataManager.insertErrataCacheTask(target.getChannel());
                ChannelManager.queueChannelChange(target.getChannel().getLabel(), "java::alignChannel",
                        "Channel aligned");
                ErrataManager.releasePendingErrataNotifications(target.getChannel().getId());
            }
        };
    }

    @Override
    public boolean needsTransactionHandling() {
        return true;
    }

    private static class AlignSoftwareTargetCacheException extends RuntimeException {

        private final transient SoftwareEnvironmentTarget target;

        AlignSoftwareTargetCacheException(SoftwareEnvironmentTarget targetIn, Throwable cause) {
            super(cause);
            this.target = targetIn;
        }

        SoftwareEnvironmentTarget getTarget() {
            return target;
        }
    }
}
