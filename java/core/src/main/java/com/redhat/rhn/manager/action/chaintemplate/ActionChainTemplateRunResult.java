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
package com.redhat.rhn.manager.action.chaintemplate;

import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.server.Server;

import java.util.List;
import java.util.Optional;

/**
 * The outcome of running an action chain template.
 * @param chain the scheduled action chain, empty if every system was skipped
 * @param scheduledSystems the systems the chain runs on
 * @param skippedSystems the systems that were left out, with the reason
 */
public record ActionChainTemplateRunResult(Optional<ActionChain> chain, List<Server> scheduledSystems,
                                           List<SkippedSystem> skippedSystems) {

    /**
     * Why a system was left out of a run.
     */
    public enum SkipReason {
        /** The first step must run in a maintenance window, and the system has none at the start date. */
        OUTSIDE_MAINTENANCE_WINDOW,
        /** The system is a member of a target group, but not a Salt minion. */
        NOT_A_MINION
    }

    /**
     * A system that was left out of a run.
     * @param server the system
     * @param reason why it was left out
     */
    public record SkippedSystem(Server server, SkipReason reason) {
    }
}
