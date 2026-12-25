/*
 * Copyright (c) 2018--2025 SUSE LLC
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

package com.redhat.rhn.domain.action.channel;

import com.redhat.rhn.GlobalInstanceHolder;
import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.server.ServerAction;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactory;
import com.redhat.rhn.domain.server.MinionSummary;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ServerGroupFactory;
import com.redhat.rhn.manager.system.SystemManager;

import com.suse.manager.reactor.messaging.ApplyStatesEventMessage;
import com.suse.manager.utils.SaltUtils;
import com.suse.manager.webui.services.iface.SaltApi;
import com.suse.salt.netapi.calls.LocalCall;
import com.suse.salt.netapi.calls.modules.State;

import com.google.gson.JsonElement;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import jakarta.persistence.CascadeType;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Transient;

/**
 * SubscribeChannelsAction - Class representing a channel(s) subscription action
 */
@Entity
@DiscriminatorValue("506")
public class SubscribeChannelsAction extends Action {

    private static final String DROPPED_CHILDREN_MSG =
            "Child channels without an equivalent under the new base channel were unsubscribed: ";

    @Transient
    private SaltApi saltApi = null;

    @OneToOne(mappedBy = "parentAction", fetch = FetchType.LAZY, cascade = CascadeType.ALL)
    private SubscribeChannelsActionDetails details;

    /**
     * @return the action details
     */
    public SubscribeChannelsActionDetails getDetails() {
        return details;
    }

    /**
     * @param actionDetails to set
     */
    public void setDetails(SubscribeChannelsActionDetails actionDetails) {
        this.details = actionDetails;
    }

    /**
     * @param saltApiIn SaltApi to set
     */
    public void setSaltApi(SaltApi saltApiIn) {
        this.saltApi = saltApiIn;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Map<LocalCall<?>, List<MinionSummary>> getSaltCalls(List<MinionSummary> minionSummaries) {

        Map<LocalCall<?>, List<MinionSummary>> ret = new HashMap<>();
        SystemManager sysMgr = new SystemManager(ServerFactory.SINGLETON, ServerGroupFactory.SINGLETON,
                (null == saltApi) ? GlobalInstanceHolder.SALT_API : saltApi);

        List<MinionServer> minions = MinionServerFactory.lookupByMinionIds(
                minionSummaries.stream().map(MinionSummary::getMinionId).collect(Collectors.toSet()));

        minions.forEach(minion ->
                // change channels in DB and execult the ChannelsChangedEventMessageAction
                // which regenerate pillar and refresh Tokens but does not execute a "state.apply channels"
                reportDroppedChildren(minion, sysMgr.updateServerChannels(
                        details.getParentAction().getSchedulerUser(),
                        minion,
                        Optional.ofNullable(details.getBaseChannel()),
                        details.getChannels()))
        );
        ret.put(State.apply(List.of(ApplyStatesEventMessage.CHANNELS), Optional.empty()),
                minionSummaries);

        return ret;
    }

    private void reportDroppedChildren(MinionServer minion, List<Channel> droppedChildren) {
        if (droppedChildren.isEmpty()) {
            return;
        }
        String message = DROPPED_CHILDREN_MSG +
                droppedChildren.stream().map(Channel::getLabel).sorted().collect(Collectors.joining(", "));

        // handleUpdateServerAction() keeps this in the final result
        getServerActions().stream()
                .filter(sa -> minion.getId().equals(sa.getServerId()))
                .forEach(sa -> sa.setResultMsg(message));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void handleUpdateServerAction(ServerAction serverAction, JsonElement jsonResult, UpdateAuxArgs auxArgs) {
        String previousResult = Objects.toString(serverAction.getResultMsg(), "");
        int droppedChildrenIdx = previousResult.indexOf(DROPPED_CHILDREN_MSG);
        String droppedChildren = droppedChildrenIdx < 0 ? "" : "\n" + previousResult.substring(droppedChildrenIdx);
        if (serverAction.isStatusCompleted()) {
            serverAction.setResultMsg("Successfully applied state: " + ApplyStatesEventMessage.CHANNELS +
                    droppedChildren);
        }
        else {
            serverAction.setResultMsg("Failed to apply state: " + ApplyStatesEventMessage.CHANNELS + ".\n" +
                    SaltUtils.getJsonResultWithPrettyPrint(jsonResult) + droppedChildren);
        }
    }
}
