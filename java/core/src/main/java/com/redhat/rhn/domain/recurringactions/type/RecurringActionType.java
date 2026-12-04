/*
 * Copyright (c) 2023 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */

package com.redhat.rhn.domain.recurringactions.type;

import com.redhat.rhn.domain.recurringactions.RecurringAction;

import java.io.Serializable;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Transient;

/**
 * Recurring Action Type base class
 */
@Entity
@Inheritance(strategy = InheritanceType.TABLE_PER_CLASS)
public abstract class RecurringActionType implements Serializable {

    private Long id;
    private RecurringAction recurringAction;

    public enum ActionType {
        HIGHSTATE("Highstate"),
        CUSTOMSTATE("Custom state"),
        PLAYBOOK("Ansible Playbook"),
        SCAPPOLICY("Scap Policy"),
        CLM_BUILD("CLM Build"),
        CLM_PROMOTE("CLM Promote"),
        CHAIN_TEMPLATE("Action Chain Template");
        private final String description;
        ActionType(String descriptionIn) {
            this.description = descriptionIn;
        }
        public String getDescription() {
            return this.description;
        }
    }

    /**
     * Standard constructor
     */
    protected RecurringActionType() {
    }

    /**
     * Returns the recurring action type
     *
     * @return recurring action type
     */
    @Transient
    public abstract ActionType getActionType();

    /**
     * Gets the recurring action id
     *
     * @return recurring action id
     */
    @Id
    public Long getId() {
        return id;
    }

    /**
     * Sets the recurring action id
     *
     * @param idIn recurring action id
     */
    public void setId(Long idIn) {
        id = idIn;
    }

    /**
     * Gets the RecurringAction object
     *
     * @return RecurringAction object
     */
    @OneToOne(optional = false)
    @JoinColumn(name = "rec_id")
    @MapsId
    public RecurringAction getRecurringAction() {
        return this.recurringAction;
    }

    /**
     * Sets the RecurringAction object
     *
     * @param recurringActionIn the RecurringAction object
     */
    public void setRecurringAction(RecurringAction recurringActionIn) {
        this.recurringAction = recurringActionIn;
    }
}
