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
package com.redhat.rhn.manager.system;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.xmlrpc.ChannelSubscriptionException;
import com.redhat.rhn.frontend.xmlrpc.InvalidChannelException;
import com.redhat.rhn.frontend.xmlrpc.PermissionCheckFailureException;
import com.redhat.rhn.manager.channel.ChannelManager;
import com.redhat.rhn.manager.errata.cache.ErrataCacheManager;
import com.redhat.rhn.manager.system.ChannelChangeRequest.NoChange;
import com.redhat.rhn.manager.system.ChannelChangeRequest.ReplaceChildren;
import com.redhat.rhn.manager.system.ChannelChangeRequest.SwitchBaseKeepCompatibleChildren;
import com.redhat.rhn.manager.system.ChannelChangeRequest.SwitchBaseReplaceChildren;
import com.redhat.rhn.manager.system.ChannelChangeRequest.UnsubscribeAll;

import com.suse.manager.reactor.messaging.ChannelsChangedEventMessage;
import com.suse.manager.reactor.messaging.ChannelsChangedEventMessageAction;
import com.suse.manager.webui.services.iface.SaltApi;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Handle the operations related to the channels a system is subscribed to.
 * <p>
 * A change is processed in four steps: the request is classified ({@link ChannelChangeRequest}), it is resolved into
 * the channels to add and remove ({@link ChannelDiff}), the diff is validated and, only if valid, it is applied.
 * Only the channels that actually change are touched, and the entity refresh and the errata cache update happen once
 * per system rather than once per channel.
 */
public class SystemChannelsManager {

    private final SaltApi saltApi;

    /**
     * Default constructor.
     *
     * @param saltApiIn the Salt API
     */
    public SystemChannelsManager(SaltApi saltApiIn) {
        this.saltApi = saltApiIn;
    }

    /**
     * Update the base and child channels of a server and regenerate its Salt pillar data.
     * <p>
     * The behavior depends on the arguments:
     * <ul>
     *   <li>new base null and no children: the server is unsubscribed from all its channels</li>
     *   <li>new base null and children: the base is kept, the children become the exact set of child channels</li>
     *   <li>new base unchanged: the children, if any, become the exact set of child channels</li>
     *   <li>new base changed and no children: the current children are kept when a compatible channel exists
     *   in the new base, the others are dropped</li>
     *   <li>new base changed and children: the children become the exact set of child channels</li>
     * </ul>
     * Validation happens before any change is applied, so an invalid request leaves the server untouched.
     *
     * @param user the user changing the channels
     * @param server the server for which to change channels
     * @param newBaseChannel the base channel to set, or null to keep the current one
     * @param newChildren the full list of child channels to set. Any channel not provided will be unsubscribed,
     * unless it is null or empty
     * @throws PermissionCheckFailureException if the user cannot access the server or subscribe to a channel
     * @throws InvalidChannelException if a channel is not a valid base or is not compatible with the server
     * @throws ChannelSubscriptionException if a child channel cannot be subscribed with the resulting base
     */
    public void updateChannels(User user, Server server, Channel newBaseChannel, Collection<Channel> newChildren) {
        Channel currentBase = server.getBaseChannel();
        Set<Channel> currentChildren = server.getChildChannels();

        var changeRequest = ChannelChangeRequest.of(currentBase, currentChildren, newBaseChannel, newChildren);
        var changeDiff = resolveDiff(changeRequest, currentBase, currentChildren, user);

        // Write the pending changes once. Validation and application only run queries and stored procedures that do
        // not depend on the Hibernate cache, so automatic flushes would just walk the whole session for every query
        HibernateFactory.getSession().flush();
        HibernateFactory.doWithoutAutoFlushing(() -> {
            // Check if the change is valid. The method throws exception on error
            validateChannelDiff(changeDiff, server, user);

            // Apply the change
            applyChannelDiff(changeDiff, server, user);
        });

        // Calling this asynchronous block execution util main thread close the Hibernate Session
        // as we require the result, we must call this synchronous
        var channelsChangeAction = new ChannelsChangedEventMessageAction(saltApi);
        channelsChangeAction.execute(new ChannelsChangedEventMessage(server.getId(), user.getId()));
    }

    /**
     * Compute the channels to add and remove for the given request.
     */
    private static ChannelDiff resolveDiff(ChannelChangeRequest changeRequest, Channel currentBase,
                                           Set<Channel> currentChildren, User user) {

        Channel targetBase;
        Set<Channel> targetChildren;

        if (changeRequest instanceof NoChange) {
            targetBase = currentBase;
            targetChildren = currentChildren;
        }
        else if (changeRequest instanceof UnsubscribeAll) {
            targetBase = null;
            targetChildren = Set.of();
        }
        else if (changeRequest instanceof ReplaceChildren childrenChange) {
            targetBase = currentBase;
            targetChildren = childrenChange.children();
        }
        else if (changeRequest instanceof SwitchBaseKeepCompatibleChildren baseChange) {
            targetBase = baseChange.base();

            var compatibilityMap = ChannelManager.findCompatibleChildren(currentBase, baseChange.base(), user);
            targetChildren = currentChildren.stream()
                .filter(channel -> compatibilityMap.containsKey(channel))
                .map(channel -> compatibilityMap.get(channel))
                .collect(Collectors.toSet());
        }
        else if (changeRequest instanceof SwitchBaseReplaceChildren baseAndChildrenChange) {
            targetBase = baseAndChildrenChange.base();
            targetChildren = baseAndChildrenChange.children();
        }
        else {
            throw new IllegalStateException("Unknown change request instance: " + changeRequest.getClass().getName());
        }

        // If the base stays the same, it's possible to apply only the differences, computing which channels are
        // added and which are removed.
        if (Objects.equals(currentBase, targetBase)) {
            Set<Channel> added = targetChildren.stream()
                .filter(channel -> !currentChildren.contains(channel))
                .collect(Collectors.toSet());

            Set<Channel> removed = currentChildren.stream()
                .filter(channel -> !targetChildren.contains(channel))
                .collect(Collectors.toSet());

            return new ChannelDiff(currentBase, targetBase, added, removed);
        }

        // When switching base every existing children must be unsubscribed before changing it, and every target child
        // has to be subscribed and validated against the new base, even if the server is currently subscribed to it.
        return new ChannelDiff(currentBase, targetBase, targetChildren, currentChildren);
    }

    /**
     * Check that the user can access the server and subscribe to every channel the diff adds. Nothing is modified.
     * <p>
     * The xmlrpc exceptions are used to keep the behavior expected by the existing callers.
     */
    private void validateChannelDiff(ChannelDiff changeDiff, Server server, User user)
        throws InvalidChannelException, ChannelSubscriptionException {

        if (!SystemManager.isAvailableToUser(user, server.getId())) {
            throw new PermissionCheckFailureException(server);
        }

        // A null new base means that the server is going to be unsubscribed from all channels
        if (changeDiff.isBaseChanged() && changeDiff.newBase() != null) {
            checkBase(server, user, changeDiff.newBase());
        }

        // Ensure the new children can be subscribed with the base
        if (!changeDiff.addedChildren().isEmpty()) {
            checkAddedChildren(server, user, changeDiff.newBase(), changeDiff.addedChildren());
        }
    }

    /**
     * Apply the diff using the stored procedures: children are removed first, then the base is switched, then the
     * new children are added. The server entity is refreshed once at the end.
     */
    private void applyChannelDiff(ChannelDiff channelDiff, Server server, User user) {
        if (channelDiff.isEmpty()) {
            // Nothing to do
            return;
        }

        channelDiff.removedChildren().forEach(child -> unsubscribeFromChannel(server, child));
        if (channelDiff.isBaseChanged()) {
            unsubscribeFromChannel(server, channelDiff.oldBase());
            subscribeToChannel(server, channelDiff.newBase(), user);
        }
        channelDiff.addedChildren().forEach(child -> subscribeToChannel(server, child, user));

        SystemManager.updateSystemOverview(server.getId());
        HibernateFactory.getSession().refresh(server);
        ErrataCacheManager.updateCacheForOrganizationAsync(user.getOrg());
    }

    /**
     * Check that the new base is visible to the user, is a base channel, is compatible with the server architecture
     * and can be subscribed by the user.
     */
    private void checkBase(Server server, User user, Channel base) {
        // Lookup the base to ensure the user has access (throws LookupException if not)
        ChannelManager.lookupByIdAndUser(base.getId(), user);

        // Check if it's a base channel
        if (base.getParentChannel() != null) {
            throw new InvalidChannelException(base.getLabel() + " is not a base channel");
        }

        // Verify architecture compatibility with the server
        if (!base.getChannelArch().isCompatible(server.getServerArch())) {
            throw new InvalidChannelException(base.getLabel() + " is not compatible with server " + server.getId());
        }

        // Verify if the user can subscribe
        if (!ChannelManager.verifyChannelSubscribe(user, base.getId())) {
            throw new PermissionCheckFailureException(
                "User " + user.getLogin() + " cannot subscribe to channel " + base.getLabel()
            );
        }
    }

    /**
     * Check that every added child is compatible with the server architecture, is subscribable for the given base
     * and can be subscribed by the user. All the offending channels are reported in a single exception.
     * Only the added children are checked: the ones the server already has are not considered subscribable again.
     */
    private void checkAddedChildren(Server server, User user, Channel base, Set<Channel> children) {
        // Verify the architecture of the children
        var serverArch = server.getServerArch();
        var incompatibleChildren = children.stream()
            .filter(child -> !child.getChannelArch().isCompatible(serverArch))
            .map(Channel::getLabel)
            .toList();

        if (!incompatibleChildren.isEmpty()) {
            throw new InvalidChannelException(
                "Child channels " + incompatibleChildren + " are not compatible with server " + server.getId()
            );
        }

        // Verify if the channels are subscribable given the base, if set
        if (base != null) {
            var subscribableIds = SystemManager.subscribableChannelIds(server.getId(), user.getId(), base.getId());
            List<String> invalidChildren = children.stream()
                .filter(child -> !subscribableIds.contains(child.getId()))
                .map(Channel::getLabel)
                .toList();

            if (!invalidChildren.isEmpty()) {
                throw new ChannelSubscriptionException(
                    "Child channels " + invalidChildren.toString() + " are not subscribable for base " + base.getLabel()
                );
            }
        }

        // Verify if the user can actually subscribe
        var forbiddenChildren = children.stream()
            .filter(child -> !ChannelManager.verifyChannelSubscribe(user, child.getId()))
            .map(Channel::getLabel)
            .toList();

        if (!forbiddenChildren.isEmpty()) {
            throw new PermissionCheckFailureException(
                "Child channels " + forbiddenChildren.toString() + " are not subscribable for user " + user.getLogin()
            );
        }
    }

    /**
     * Unsubscribe the server from a channel. Does nothing if the channel is null.
     * The procedure is called with the immediate flag set to 0 to only queue the needed cache update, instead of
     * running it synchronously for every channel.
     */
    private void unsubscribeFromChannel(Server server, Channel channel) {
        if (channel == null) {
            return;
        }

        HibernateFactory.getSession()
            .createNativeQuery("SELECT rhn_channel.unsubscribe_server(:sid, :cid, 0)", Object.class)
            .setParameter("sid", server.getId())
            .setParameter("cid", channel.getId())
            .getResultList();
    }

    /**
     * Subscribe the server to a channel. Does nothing if the channel is null.
     * The procedure is called with the immediate flag set to 0 to only queue the needed cache update, instead of
     * running it synchronously for every channel.
     */
    private void subscribeToChannel(Server server, Channel channel, User user) {
        if (channel == null) {
            return;
        }

        HibernateFactory.getSession()
            .createNativeQuery("SELECT rhn_channel.subscribe_server(:sid, :cid, 0, :uid)", Object.class)
            .setParameter("sid", server.getId())
            .setParameter("cid", channel.getId())
            .setParameter("uid", user.getId())
            .getResultList();
    }
}
