/*
 * Copyright (c) 2019 SUSE LLC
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

package com.redhat.rhn.frontend.events;

import static java.util.Collections.emptyList;

import com.redhat.rhn.common.messaging.EventMessage;
import com.redhat.rhn.common.messaging.MessageAction;
import com.redhat.rhn.common.messaging.MessageQueue;
import com.redhat.rhn.common.security.PermissionException;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactory;
import com.redhat.rhn.domain.contentmgmt.ContentFilter;
import com.redhat.rhn.domain.contentmgmt.ContentProjectFactory;
import com.redhat.rhn.domain.contentmgmt.EnvironmentTarget.Status;
import com.redhat.rhn.domain.contentmgmt.SoftwareEnvironmentTarget;
import com.redhat.rhn.manager.EntityNotExistsException;
import com.redhat.rhn.manager.contentmgmt.ContentManager;
import com.redhat.rhn.manager.user.UserManager;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Align Errata and Packages of {@link Channel} to given {@link Channel}
 *
 */
public class AlignSoftwareTargetAction implements MessageAction {

    private static final Logger LOG = LogManager.getLogger(AlignSoftwareTargetAction.class);
    private static final int CACHE_CHUNK_SIZE = 500;

    @Override
    public void execute(EventMessage msgIn) {
        ContentManager contentManager = new ContentManager();
        AlignSoftwareTargetMsg msg = (AlignSoftwareTargetMsg) msgIn;
        Long targetId = msg.getTarget().getId();
        List<ContentFilter> filters = msg.getFilters();

        SoftwareEnvironmentTarget target = null;
        try {
            Channel sourceChannel = ChannelFactory.lookupById(msg.getSource().getId());
            target = ContentProjectFactory
                    .lookupSwEnvironmentTargetById(targetId)
                    .orElseThrow(() -> new EntityNotExistsException(targetId));
            Channel targetChannel = target.getChannel();

            if (!UserManager.verifyChannelAdmin(msg.getUser(), targetChannel)) {
                throw new PermissionException("User " + msg.getUser().getLogin() + " has no permission for channel " +
                        targetChannel.getLabel());
            }

            LOG.info("Asynchronously aligning: {}", msg);
            Instant start = Instant.now();
            if (msg.isDeferCacheCalculation()) {
                List<Long> newPackageIds = contentManager.alignEnvironmentTargetContent(filters, sourceChannel,
                        targetChannel, msg.getUser());
                // the target stays in status BUILDING until the cache is calculated
                publishCacheCalculation(targetId, msg.getUser().getId(), newPackageIds);
            }
            else {
                contentManager.alignEnvironmentTargetSync(filters, sourceChannel, targetChannel, msg.getUser());
                target.setStatus(Status.GENERATING_REPODATA);
            }
            LOG.info("Finished aligning {} in {}", msg, Duration.between(start, Instant.now()));
        }
        catch (Exception e) {
            throw new AlignSoftwareTargetException(target, e);
        }
    }

    // calculate the cache in chunks, each processed in its own transaction after the current one has finished
    private static void publishCacheCalculation(Long targetId, Long userId, List<Long> packageIds) {
        for (int i = 0; i < packageIds.size(); i += CACHE_CHUNK_SIZE) {
            List<Long> chunk = packageIds.subList(i, Math.min(i + CACHE_CHUNK_SIZE, packageIds.size()));
            MessageQueue.publish(new AlignSoftwareTargetCacheMsg(targetId, userId, new ArrayList<>(chunk), false));
        }
        // the last message finishes the alignment
        MessageQueue.publish(new AlignSoftwareTargetCacheMsg(targetId, userId, emptyList(), true));
    }

    @Override
    public boolean canRunConcurrently() {
        return false;
    }

    @Override
    public Consumer<Exception> getExceptionHandler() {
        return (e) -> {
            if (e instanceof AlignSoftwareTargetException exc) {
                SoftwareEnvironmentTarget target = exc.getTarget();
                if (target == null) {
                    LOG.error("Error aligning target: target entity was not available", e);
                    return;
                }

                LOG.error("Error aligning target {}", target.getId(), e);
                target.setStatus(Status.FAILED);
                ContentProjectFactory.save(target);
            }
        };
    }

    @Override
    public boolean needsTransactionHandling() {
        return true;
    }

    private class AlignSoftwareTargetException extends RuntimeException {

        private final SoftwareEnvironmentTarget target;

        AlignSoftwareTargetException(SoftwareEnvironmentTarget targetIn, Throwable cause) {
            super(cause);
            this.target = targetIn;
        }

        /**
         * Gets the target.
         *
         * @return target
         */
        public SoftwareEnvironmentTarget getTarget() {
            return target;
        }
    }
}
