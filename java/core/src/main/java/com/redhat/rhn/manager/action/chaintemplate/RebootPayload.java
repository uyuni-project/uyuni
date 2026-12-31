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
import java.util.HashSet;
import java.util.List;

/**
 * Step rebooting the systems.
 */
public record RebootPayload() implements StepPayload {

    public static final String TYPE = "reboot";

    @Override
    public String stepType() {
        return TYPE;
    }

    @Override
    public ActionTypeEnum actionType() {
        return ActionTypeEnum.TYPE_REBOOT;
    }

    @Override
    public Collection<Action> schedule(User user, List<Long> serverIds, Date earliest, ActionChain chain)
            throws TaskomaticApiException {
        return ActionChainManager.scheduleRebootActions(user, new HashSet<>(serverIds), earliest, chain);
    }
}
