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

import com.suse.manager.reactor.messaging.ApplyStatesEventMessage;

import org.apache.commons.lang3.StringUtils;

import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Step applying specific Salt states.
 * @param mods the state modules, at least one
 * @param pillar additional pillar data, may be empty
 * @param useTransactionalUpdate whether transactional systems apply the states through transactional-update
 */
public record ApplyStatesPayload(List<String> mods, Map<String, Object> pillar, boolean useTransactionalUpdate)
        implements StepPayload {

    public static final String TYPE = "apply_states";

    /**
     * Validating constructor.
     * @param mods the state modules, at least one
     * @param pillar additional pillar data, null for none
     * @param useTransactionalUpdate whether transactional systems use transactional-update
     */
    public ApplyStatesPayload {
        if (mods == null || mods.isEmpty() || mods.stream().anyMatch(StringUtils::isBlank)) {
            throw new IllegalArgumentException("At least one state is required and state names must not be empty");
        }
        mods = List.copyOf(mods);
        // pillar values may be null, so Map.copyOf cannot be used
        pillar = pillar == null ? Map.of() : Collections.unmodifiableMap(new HashMap<>(pillar));
    }

    @Override
    public String stepType() {
        return TYPE;
    }

    @Override
    public ActionTypeEnum actionType() {
        return ActionTypeEnum.TYPE_APPLY_STATES;
    }

    @Override
    public boolean canBeScheduledAnyway() {
        // like ApplyStatesAction: changing channels is allowed outside of maintenance windows
        return mods.equals(List.of(ApplyStatesEventMessage.CHANNELS));
    }

    @Override
    public Collection<Action> schedule(User user, List<Long> serverIds, Date earliest, ActionChain chain)
            throws TaskomaticApiException {
        return ActionChainManager.scheduleApplyStates(user, serverIds, mods,
                pillar.isEmpty() ? Optional.empty() : Optional.of(pillar), useTransactionalUpdate, earliest, chain);
    }
}
