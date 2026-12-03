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
package com.suse.manager.webui.controllers.channels;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.domain.access.AccessGroupFactory;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactory;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.channel.ChannelManager;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.manager.user.UserManager;

import com.suse.manager.webui.services.pillar.MinionPillarManager;

import java.util.Collections;

/**
 * Reads and updates the settings of a channel, like the former Struts ChannelDetailsAction
 */
public class ChannelDetailsService {

    /**
     * Look up a channel the user can see
     * @param user the user
     * @param cid the channel id
     * @return the channel, null if it does not exist or the user cannot see it
     */
    public Channel lookupChannel(User user, long cid) {
        return ChannelFactory.lookupByIdAndUser(cid, user);
    }

    /**
     * Check if the user can change the settings of a channel
     * @param user the user
     * @param channel the channel
     * @return true for the administrators of the channel, and for the channel administrators on vendor channels
     */
    public boolean hasAccess(User user, Channel channel) {
        return (channel.getOrg() == null && user.isMemberOf(AccessGroupFactory.getChannelAdmin())) ||
                UserManager.verifyChannelAdmin(user, channel);
    }

    /**
     * Check if the user can manage a channel, which enables the link to the channel management page
     * @param user the user
     * @param channel the channel
     * @return true if the user is an administrator of the channel
     */
    public boolean canManageChannel(User user, Channel channel) {
        return UserManager.verifyChannelAdmin(user, channel);
    }

    /**
     * Get the data shown on the channel details page
     * @param user the user
     * @param channel the channel
     * @return the data to show
     */
    public ChannelDetailsJson getDetails(User user, Channel channel) {
        Channel parent = channel.getParentChannel();
        return new ChannelDetailsJson(
                channel.getId(),
                channel.getName(),
                channel.getLabel(),
                parent == null ? null : new ChannelDetailsJson.ParentChannel(parent.getId(), parent.getName()),
                channel.getChecksumType() == null ? null : channel.getChecksumType().toString(),
                channel.getChannelArch().getName(),
                channel.getSummary(),
                channel.getDescription(),
                channel.getChannelFamily().getName(),
                LocalizationService.getInstance().formatCustomDate(channel.getLastModified()),
                ChannelManager.getRepoLastBuild(channel),
                channel.isAutoSync(),
                channel.getSyncStatus().getDescription(),
                ChannelFactory.getPackageCount(channel),
                SystemManager.subscribedToChannelSize(user, channel.getId()),
                channel.isGloballySubscribable(user.getOrg()),
                channel.getMaintainerName(),
                channel.getMaintainerEmail(),
                channel.getMaintainerPhone(),
                channel.getSupportPolicy(),
                channel.getGPGKeyUrl(),
                channel.getGPGKeyId(),
                channel.getGPGKeyFp(),
                channel.isGPGCheck(),
                hasAccess(user, channel));
    }

    /**
     * Store the settings of a channel and refresh the pillar of its minions
     * @param user the user
     * @param channel the channel to update
     * @param request the new settings
     */
    public void update(User user, Channel channel, ChannelDetailsRequest request) {
        channel.setGloballySubscribable(ChannelDetailsRequest.GLOBAL_ALL.equals(request.getGlobal()), user.getOrg());
        channel.setGPGCheck(request.isGpgCheck());

        // Flush the changes so the pillar generation sees them
        HibernateFactory.reload(channel);
        ServerFactory.listMinionsByChannel(channel.getId())
                .forEach(minion -> MinionPillarManager.INSTANCE.generatePillar(minion, false, Collections.emptySet()));
    }
}
