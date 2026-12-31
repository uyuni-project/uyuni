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

/**
 * The changes submitted from the user details page
 */
public class UserDetailsRequest {

    private String prefix;
    private String firstNames;
    private String lastName;
    private String title;
    private boolean usePam;
    private String desiredpassword;
    private String desiredpasswordConfirm;

    /**
     * @return the prefix
     */
    public String getPrefix() {
        return prefix;
    }

    /**
     * @param prefixIn the prefix
     */
    public void setPrefix(String prefixIn) {
        prefix = prefixIn;
    }

    /**
     * @return the first names
     */
    public String getFirstNames() {
        return firstNames;
    }

    /**
     * @param firstNamesIn the first names
     */
    public void setFirstNames(String firstNamesIn) {
        firstNames = firstNamesIn;
    }

    /**
     * @return the last name
     */
    public String getLastName() {
        return lastName;
    }

    /**
     * @param lastNameIn the last name
     */
    public void setLastName(String lastNameIn) {
        lastName = lastNameIn;
    }

    /**
     * @return the title
     */
    public String getTitle() {
        return title;
    }

    /**
     * @param titleIn the title
     */
    public void setTitle(String titleIn) {
        title = titleIn;
    }

    /**
     * @return true if PAM authentication should be used
     */
    public boolean isUsePam() {
        return usePam;
    }

    /**
     * @param usePamIn true if PAM authentication should be used
     */
    public void setUsePam(boolean usePamIn) {
        usePam = usePamIn;
    }

    /**
     * @return the new password, empty to keep the current one
     */
    public String getDesiredpassword() {
        return desiredpassword;
    }

    /**
     * @param desiredpasswordIn the new password
     */
    public void setDesiredpassword(String desiredpasswordIn) {
        desiredpassword = desiredpasswordIn;
    }

    /**
     * @return the confirmation of the new password
     */
    public String getDesiredpasswordConfirm() {
        return desiredpasswordConfirm;
    }

    /**
     * @param desiredpasswordConfirmIn the confirmation of the new password
     */
    public void setDesiredpasswordConfirm(String desiredpasswordConfirmIn) {
        desiredpasswordConfirm = desiredpasswordConfirmIn;
    }
}
