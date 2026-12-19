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
import com.redhat.rhn.domain.action.ActionFactory;
import com.redhat.rhn.domain.action.ActionTypeEnum;
import com.redhat.rhn.domain.action.script.ScriptActionDetails;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.action.ActionChainManager;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import org.apache.commons.lang3.StringUtils;

import java.util.Collection;
import java.util.Date;
import java.util.List;

/**
 * Step running a script.
 * @param label the name of the script action
 * @param contents the script, starting with an interpreter line
 * @param username the user running the script
 * @param groupname the group running the script
 * @param timeout the timeout in seconds
 * @param useTransactionalUpdate whether transactional systems run the script through transactional-update
 */
public record ScriptPayload(String label, String contents, String username, String groupname, long timeout,
                            boolean useTransactionalUpdate) implements StepPayload {

    public static final String TYPE = "script";

    /**
     * Validating constructor.
     * @param label the name of the script action
     * @param contents the script
     * @param username the user running the script
     * @param groupname the group running the script
     * @param timeout the timeout in seconds, positive
     * @param useTransactionalUpdate whether transactional systems use transactional-update
     */
    public ScriptPayload {
        if (StringUtils.isAnyBlank(label, contents, username, groupname)) {
            throw new IllegalArgumentException("Label, script, user and group of a script step are required");
        }
        if (timeout <= 0) {
            throw new IllegalArgumentException("The timeout of a script step must be positive");
        }
    }

    @Override
    public String stepType() {
        return TYPE;
    }

    @Override
    public ActionTypeEnum actionType() {
        return ActionTypeEnum.TYPE_SCRIPT_RUN;
    }

    @Override
    public Collection<Action> schedule(User user, List<Long> serverIds, Date earliest, ActionChain chain)
            throws TaskomaticApiException {
        ScriptActionDetails script = ActionFactory.createScriptActionDetails(username, groupname, timeout,
                contents, useTransactionalUpdate);
        return ActionChainManager.scheduleScriptRuns(user, serverIds, label, script, earliest, chain);
    }
}
