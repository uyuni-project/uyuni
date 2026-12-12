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

package com.redhat.rhn.domain.recurringactions.type;

import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

/**
 * Recurring Action type that runs an action chain template on the targets of the recurring action.
 */
@Entity
@Table(name = "suseRecurringChainTemplate")
public class RecurringChainTemplate extends RecurringActionType {

    private ActionChainTemplate template;

    /**
     * Standard constructor
     */
    public RecurringChainTemplate() {
    }

    /**
     * Constructor specifying the template
     *
     * @param templateIn the template to run
     */
    public RecurringChainTemplate(ActionChainTemplate templateIn) {
        template = templateIn;
    }

    @Override
    @Transient
    public ActionType getActionType() {
        return ActionType.CHAIN_TEMPLATE;
    }

    /**
     * Gets the template to run
     *
     * @return the template
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "template_id", nullable = false)
    public ActionChainTemplate getTemplate() {
        return template;
    }

    /**
     * Sets the template to run
     *
     * @param templateIn the template
     */
    public void setTemplate(ActionChainTemplate templateIn) {
        template = templateIn;
    }
}
