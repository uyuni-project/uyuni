/*
 * Copyright (c) 2020 SUSE LLC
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

package com.redhat.rhn.manager.satellite;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.contentmgmt.ContentProjectFactory;
import com.redhat.rhn.manager.BaseTransactionCommand;
import com.redhat.rhn.manager.channel.ChannelManager;
import com.redhat.rhn.manager.errata.ErrataManager;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;

/**
 * Tasks to be performed on the application startup
 */
public class StartupTasksCommand extends BaseTransactionCommand {

    private static final Logger LOG = LogManager.getLogger(StartupTasksCommand.class);

    /**
     * Constructor
     */
    public StartupTasksCommand() {
        super(LOG);
    }

    /**
     * Execution of application startup tasks
     */
    public void run() {
        try {
            // The alignment of a target is continued in the message queue, which is lost on restart. The content
            // of an interrupted target might already be aligned without the errata cache being complete, and this
            // would not be noticed by a new build. So let the cache of these channels be recalculated.
            List<Channel> staleChannels = ContentProjectFactory.listBuildingTargetChannels();
            int numOfUpgradedTgts = ContentProjectFactory.failStaleTargets();
            if (numOfUpgradedTgts > 0) {
                LOG.warn("Set {} stale Content Environment Targets to FAILED state", numOfUpgradedTgts);
            }
            staleChannels.forEach(channel -> {
                ErrataManager.insertErrataCacheTask(channel);
                // the repodata may not have been requested, so the notifications are released after they are
                // regenerated
                ChannelManager.queueChannelChange(channel.getLabel(), "java::alignChannel", "Channel aligned");
                ErrataManager.releasePendingErrataNotifications(channel.getId());
            });
        }
        catch (Exception e) {
            LOG.error("Error when executing startup tasks", e);
            HibernateFactory.rollbackTransaction();
        }
        finally {
            handleTransaction();
        }
    }
}
