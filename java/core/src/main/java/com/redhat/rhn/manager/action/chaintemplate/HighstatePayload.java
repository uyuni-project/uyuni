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
import com.redhat.rhn.manager.action.ActionChainManager;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Optional;

/**
 * Step applying the highstate. Test mode is not offered: later steps depend on the changes of earlier ones.
 */
public record HighstatePayload() implements StepPayload {

    public static final String TYPE = "highstate";

    @Override
    public String stepType() {
        return TYPE;
    }

    @Override
    public ActionTypeEnum actionType() {
        return ActionTypeEnum.TYPE_APPLY_STATES;
    }

    @Override
    public Collection<Action> schedule(User user, List<Long> serverIds, Date earliest, ActionChain chain)
            throws TaskomaticApiException {
        return ActionChainManager.scheduleApplyStates(user, serverIds, Optional.empty(), earliest, chain);
    }
}
