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

package com.suse.manager.webui.controllers.account.service;

import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.common.util.validation.password.PasswordPolicyCheckFail;
import com.redhat.rhn.common.util.validation.password.PasswordValidationUtils;
import com.redhat.rhn.common.validator.Validator;
import com.redhat.rhn.common.validator.ValidatorError;
import com.redhat.rhn.common.validator.ValidatorException;
import com.redhat.rhn.common.validator.ValidatorService;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.action.user.UserActionHelper;
import com.redhat.rhn.frontend.struts.Scrubber;
import com.redhat.rhn.manager.user.UserManager;

import com.suse.manager.webui.controllers.account.beans.UserDetailsJson;
import com.suse.manager.webui.controllers.account.beans.UserDetailsRequest;

import org.apache.commons.lang3.StringUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads and updates the details of the logged-in user, like the former Struts SelfEditAction
 */
public class UserDetailsService {

    // The constraints of the user details form, shared with the user administration page
    private static final String VALIDATION_XSD =
            "/com/redhat/rhn/frontend/action/user/validation/userDetailsForm.xsd";

    /**
     * Get the details of a user
     * @param user the user
     * @return the details to show
     */
    public UserDetailsJson getDetails(User user) {
        List<UserDetailsJson.Prefix> prefixes = UserActionHelper.getPrefixes().stream()
                .map(prefix -> new UserDetailsJson.Prefix(prefix.getLabel(), prefix.getValue()))
                .toList();
        return new UserDetailsJson(user, prefixes);
    }

    /**
     * Validate the changes and store them if they are valid
     * @param user the user to update
     * @param request the changes
     * @return the localized error messages, empty if the user was updated
     */
    public List<String> update(User user, UserDetailsRequest request) {
        LocalizationService ls = LocalizationService.getInstance();
        scrubTextFields(request);
        List<String> errors = new ArrayList<>(validateNames(request));

        String password = StringUtils.defaultString(request.getDesiredpassword());
        String confirm = StringUtils.defaultString(request.getDesiredpasswordConfirm());
        if (!password.equals(confirm)) {
            errors.add(ls.getMessage("error.password_mismatch"));
        }

        if (!password.isEmpty()) {
            PasswordValidationUtils.validatePasswordFromConfiguration(password).stream()
                    .map(PasswordPolicyCheckFail::getLocalizedErrorMessage)
                    .forEach(errors::add);
        }

        if (!errors.isEmpty()) {
            return errors;
        }

        if (!password.isEmpty()) {
            user.setPassword(password);
        }
        user.setFirstNames(request.getFirstNames());
        user.setLastName(request.getLastName());
        user.setTitle(request.getTitle());
        String prefix = StringUtils.defaultString(request.getPrefix());
        user.setPrefix(prefix.isEmpty() ? " " : prefix);
        if (user.hasRole(RoleFactory.ORG_ADMIN)) {
            user.setUsePamAuthentication(request.isUsePam());
        }
        UserManager.storeUser(user);
        return errors;
    }

    // Struts scrubbed every form field except the passwords
    private static void scrubTextFields(UserDetailsRequest request) {
        request.setFirstNames((String) Scrubber.scrub(request.getFirstNames()));
        request.setLastName((String) Scrubber.scrub(request.getLastName()));
        request.setTitle((String) Scrubber.scrub(request.getTitle()));
        request.setPrefix((String) Scrubber.scrub(request.getPrefix()));
    }

    private static List<String> validateNames(UserDetailsRequest request) {
        try {
            Validator validator = Validator.getInstance(UserDetailsService.class.getResource(VALIDATION_XSD));
            return ValidatorService.getInstance().validateObject(request, validator).getErrors().stream()
                    .map(ValidatorError::getLocalizedMessage)
                    .toList();
        }
        catch (IOException e) {
            throw new ValidatorException("Failed to instantiate Validator", e);
        }
    }
}
