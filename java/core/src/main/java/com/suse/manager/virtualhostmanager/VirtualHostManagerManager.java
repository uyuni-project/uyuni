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

package com.suse.manager.virtualhostmanager;

import static com.redhat.rhn.domain.role.RoleFactory.ORG_ADMIN;

import com.redhat.rhn.common.security.PermissionException;
import com.redhat.rhn.domain.server.virtualhostmanager.VirtualHostManager;
import com.redhat.rhn.domain.server.virtualhostmanager.VirtualHostManagerFactory;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.EntityNotExistsException;

/**
 * Business logic for Virtual Host Managers.
 */
public class VirtualHostManagerManager {

    /**
     * Looks up a Virtual Host Manager by label in the organization of the user, who must be an org admin.
     *
     * @param user the user
     * @param label the Virtual Host Manager label
     * @return the Virtual Host Manager
     * @throws PermissionException when the user is not an org admin
     * @throws EntityNotExistsException when no Virtual Host Manager with this label exists in the user's organization
     */
    public VirtualHostManager lookupByLabel(User user, String label) {
        if (!user.hasRole(ORG_ADMIN)) {
            throw new PermissionException(ORG_ADMIN);
        }
        VirtualHostManager manager = VirtualHostManagerFactory.getInstance().lookupByLabelAndOrg(label, user.getOrg());
        if (manager == null) {
            throw new EntityNotExistsException(VirtualHostManager.class, label);
        }
        return manager;
    }
}
