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

import com.redhat.rhn.domain.channel.Channel;

import org.apache.commons.collections.CollectionUtils;

import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * The kind of channel change requested for a system, classified from the channels the system currently has and the
 * channels requested by the caller.
 * <p>
 * The request only describes the <em>intent</em>: the actual channels to add and remove are computed afterwards by
 * {@link SystemChannelsManager}, which turns the request into a {@link ChannelDiff}.
 */
sealed interface ChannelChangeRequest {

    /**
     * The system already has the requested channels: there is nothing to change.
     */
    record NoChange() implements ChannelChangeRequest { }

    /**
     * Keep the current base channel and make the given channels the exact set of child channels.
     *
     * @param children the complete set of child channels the system must have
     */
    record ReplaceChildren(Set<Channel> children) implements ChannelChangeRequest { }

    /**
     * Switch to a new base channel, keeping the current child channels that have a compatible equivalent in the new
     * base channel. Used when the caller provides a new base without any child channel.
     *
     * @param base the new base channel
     */
    record SwitchBaseKeepCompatibleChildren(Channel base) implements ChannelChangeRequest { }

    /**
     * Switch to a new base channel and make the given channels the exact set of child channels.
     *
     * @param base the new base channel
     * @param children the complete set of child channels the system must have
     */
    record SwitchBaseReplaceChildren(Channel base, Set<Channel> children) implements ChannelChangeRequest { }

    /**
     * Unsubscribe the system from its base channel and from all its child channels.
     */
    record UnsubscribeAll() implements ChannelChangeRequest { }

    /**
     * Classify a channel change.
     * <ul>
     *   <li>no new base, no new children: {@link UnsubscribeAll}, or {@link NoChange} if the system has no
     *   channel at all</li>
     *   <li>no new base, new children: {@link ReplaceChildren}, the current base is kept</li>
     *   <li>same base, no new children: {@link NoChange}</li>
     *   <li>same base, new children: {@link ReplaceChildren}</li>
     *   <li>different base, no new children: {@link SwitchBaseKeepCompatibleChildren}</li>
     *   <li>different base, new children: {@link SwitchBaseReplaceChildren}</li>
     * </ul>
     *
     * @param currentBase the base channel the system is currently subscribed to, if any
     * @param currentChildren the child channels the system is currently subscribed to
     * @param newBase the requested base channel, or null to not specify one
     * @param newChildren the requested child channels, null or empty to not specify any
     * @return the request describing the change
     */
    static ChannelChangeRequest of(Channel currentBase, Set<Channel> currentChildren,
                            Channel newBase, Collection<Channel> newChildren) {

        boolean sameBase = Objects.equals(newBase, currentBase);
        boolean hasChildren = CollectionUtils.isNotEmpty(newChildren);

        if (newBase == null) {
            if (!hasChildren) {
                // No base and no children: Unsubscribe from everything unless the server already has nothing
                if (currentBase == null && currentChildren.isEmpty()) {
                    return new NoChange();
                }

                return new UnsubscribeAll();
            }

            // No base, non-empty children: do not modify the base, set the new
            // children as the target
            return new ReplaceChildren(new HashSet<>(newChildren));
        }

        if (sameBase) {
            if (!hasChildren) {
                // Same base, no children: nothing to do
                return new NoChange();
            }

            // Same base, non-empty children: do not modify the base, set the
            // new children as the target
            return new ReplaceChildren(new HashSet<>(newChildren));
        }

        // Different base, no children
        if (!hasChildren) {
            return new SwitchBaseKeepCompatibleChildren(newBase);
        }

        // Different base, non-empty children: modify the base, set the new children as target
        return new SwitchBaseReplaceChildren(newBase, new HashSet<>(newChildren));
    }
}
