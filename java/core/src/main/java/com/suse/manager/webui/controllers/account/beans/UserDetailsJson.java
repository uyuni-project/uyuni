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

package com.suse.manager.webui.controllers.account.beans;

import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.user.User;

import java.util.Date;
import java.util.List;

/**
 * The data shown on the user details page
 */
public class UserDetailsJson {

    /**
     * A user prefix choice
     * @param label the localized label
     * @param value the stored value
     */
    public record Prefix(String label, String value) { }

    private final String login;
    private final String prefix;
    private final String firstNames;
    private final String lastName;
    private final String title;
    private final String email;
    private final boolean usePam;
    private final boolean showPam;
    private final Date created;
    private final Date lastLoggedIn;
    private final List<Prefix> prefixes;

    /**
     * Constructor
     * @param user the user to show
     * @param prefixesIn the available prefixes
     */
    public UserDetailsJson(User user, List<Prefix> prefixesIn) {
        login = user.getLogin();
        prefix = user.getPrefix();
        firstNames = user.getFirstNames();
        lastName = user.getLastName();
        title = user.getTitle();
        email = user.getEmail();
        usePam = user.getUsePamAuthentication();
        showPam = user.hasRole(RoleFactory.ORG_ADMIN);
        created = user.getCreated();
        lastLoggedIn = user.getLastLoggedIn();
        prefixes = prefixesIn;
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
     * @return true if the PAM setting can be changed
     */
    public boolean isShowPam() {
        return showPam;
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
    public List<Prefix> getPrefixes() {
        return prefixes;
    }
}
