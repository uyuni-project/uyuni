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

import java.util.Objects;
import java.util.Set;

/**
 * The exact difference between the channels a system has and the channels it must have after a change.
 *
 * @param oldBase the current base channel, null if the system has none
 * @param newBase the base channel after the change, null if the system must have none
 * @param addedChildren the child channels to subscribe to. When the base changes, this is every child channel the
 * system must have after the change, because all of them have to be subscribed against the new base
 * @param removedChildren the child channels to unsubscribe from. When the base changes, this is every child channel
 * the system currently has, because they must be removed before the old base is unsubscribed
 */
record ChannelDiff(Channel oldBase, Channel newBase, Set<Channel> addedChildren, Set<Channel> removedChildren) {

    /**
     * Check if applying this diff would not change anything.
     *
     * @return true if the base is the same and no child channel is added or removed
     */
    public boolean isEmpty() {
        return Objects.equals(oldBase, newBase) && addedChildren.isEmpty() && removedChildren.isEmpty();
    }

    /**
     * Check if the base channel is different after the change.
     *
     * @return true if the old and the new base differ, including when the system loses or gains a base
     */
    public boolean isBaseChanged() {
        return !Objects.equals(oldBase, newBase);
    }
}
