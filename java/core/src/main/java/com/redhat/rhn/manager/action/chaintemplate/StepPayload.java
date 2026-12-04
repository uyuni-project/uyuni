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

import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.action.ActionTypeEnum;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import java.util.Collection;
import java.util.Date;
import java.util.List;

/**
 * The typed content of an action chain template step. Each implementation validates itself on
 * construction and knows how to add its actions to an action chain.
 */
public sealed interface StepPayload
        permits ApplyStatesPayload, HighstatePayload, ScriptPayload, RebootPayload, PackagesPayload {

    /**
     * @return the step type label stored with the step
     */
    String stepType();

    /**
     * @return the type of the actions this step creates
     */
    ActionTypeEnum actionType();

    /**
     * Whether the actions of this step may be scheduled outside of a maintenance window although their type
     * is maintenance-mode-only. Mirrors {@link Action#canBeScheduledAnyway()}; the default is false.
     * @return true if the maintenance window does not apply
     */
    default boolean canBeScheduledAnyway() {
        return false;
    }

    /**
     * Check references to other database objects, such as package architectures. Called before a
     * template is saved; the default checks nothing.
     * @throws IllegalArgumentException if a reference is invalid
     */
    default void validateReferences() {
    }

    /**
     * Add the actions of this step for the given systems to an action chain. All actions get the same
     * sort order in the chain.
     * @param user the user scheduling the actions
     * @param serverIds the target systems
     * @param earliest the earliest execution date
     * @param chain the action chain
     * @return the created actions
     * @throws TaskomaticApiException if there was a Taskomatic error
     */
    Collection<Action> schedule(User user, List<Long> serverIds, Date earliest, ActionChain chain)
            throws TaskomaticApiException;
}
