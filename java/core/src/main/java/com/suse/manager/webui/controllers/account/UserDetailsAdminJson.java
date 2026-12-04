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

import com.redhat.rhn.domain.user.User;

import java.util.Date;
import java.util.List;

/**
 * The data shown on the user administration details page
 */
public class UserDetailsAdminJson {

    /**
     * A role the user can have
     * @param name the localized name
     * @param value the role label
     * @param selected true if the user has the role
     * @param disabled true if the role cannot be changed
     */
    public record Role(String name, String value, boolean selected, boolean disabled) { }

    private final Long uid;
    private final String login;
    private final String prefix;
    private final String firstNames;
    private final String lastName;
    private final String title;
    private final String email;
    private final boolean usePam;
    private final boolean readonly;
    private final Date created;
    private final Date lastLoggedIn;
    private final List<UserDetailsJson.Prefix> prefixes;
    private final List<Role> adminRoles;
    private final List<Role> rbacRoles;
    private final String temporaryRoles;

    /**
     * Constructor
     * @param user the user to show
     * @param prefixesIn the available prefixes
     * @param adminRolesIn the administrative roles
     * @param rbacRolesIn the RBAC roles
     * @param temporaryRolesIn the names of the temporary roles, null if there are none
     */
    public UserDetailsAdminJson(User user, List<UserDetailsJson.Prefix> prefixesIn, List<Role> adminRolesIn,
                                List<Role> rbacRolesIn, String temporaryRolesIn) {
        uid = user.getId();
        login = user.getLogin();
        prefix = user.getPrefix();
        firstNames = user.getFirstNames();
        lastName = user.getLastName();
        title = user.getTitle();
        email = user.getEmail();
        usePam = user.getUsePamAuthentication();
        readonly = user.isReadOnly();
        created = user.getCreated();
        lastLoggedIn = user.getLastLoggedIn();
        prefixes = prefixesIn;
        adminRoles = adminRolesIn;
        rbacRoles = rbacRolesIn;
        temporaryRoles = temporaryRolesIn;
    }

    /**
     * @return the user id
     */
    public Long getUid() {
        return uid;
    }

    /**
     * @return the login
     */
    public String getLogin() {
        return login;
    }

    /**
     * @return the prefix
     */
    public String getPrefix() {
        return prefix;
    }

    /**
     * @return the first names
     */
    public String getFirstNames() {
        return firstNames;
    }

    /**
     * @return the last name
     */
    public String getLastName() {
        return lastName;
    }

    /**
     * @return the title
     */
    public String getTitle() {
        return title;
    }

    /**
     * @return the email address
     */
    public String getEmail() {
        return email;
    }

    /**
     * @return true if the user authenticates with PAM
     */
    public boolean isUsePam() {
        return usePam;
    }

    /**
     * @return true if the user is a read-only API user
     */
    public boolean isReadonly() {
        return readonly;
    }

    /**
     * @return the creation date
     */
    public Date getCreated() {
        return created;
    }

    /**
     * @return the date of the last login, null if never logged in
     */
    public Date getLastLoggedIn() {
        return lastLoggedIn;
    }

    /**
     * @return the available prefixes
     */
    public List<UserDetailsJson.Prefix> getPrefixes() {
        return prefixes;
    }

    /**
     * @return the administrative roles
     */
    public List<Role> getAdminRoles() {
        return adminRoles;
    }

    /**
     * @return the RBAC roles
     */
    public List<Role> getRbacRoles() {
        return rbacRoles;
    }

    /**
     * @return the names of the temporary roles, null if there are none
     */
    public String getTemporaryRoles() {
        return temporaryRoles;
    }
}
