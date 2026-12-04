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

package com.suse.manager.webui.controllers.account;

import java.util.Set;

/**
 * The changes submitted from the user administration details page
 */
public class UserDetailsAdminRequest extends UserDetailsRequest {

    private Long uid;
    private boolean readonly;
    private Set<String> roles;

    /**
     * @return the id of the user to update
     */
    public Long getUid() {
        return uid;
    }

    /**
     * @param uidIn the id of the user to update
     */
    public void setUid(Long uidIn) {
        uid = uidIn;
    }

    /**
     * @return true if the user is a read-only API user
     */
    public boolean isReadonly() {
        return readonly;
    }

    /**
     * @param readonlyIn true if the user is a read-only API user
     */
    public void setReadonly(boolean readonlyIn) {
        readonly = readonlyIn;
    }

    /**
     * @return the labels of the selected administrative and RBAC roles
     */
    public Set<String> getRoles() {
        return roles == null ? Set.of() : roles;
    }

    /**
     * @param rolesIn the labels of the selected administrative and RBAC roles
     */
    public void setRoles(Set<String> rolesIn) {
        roles = rolesIn;
    }
}
