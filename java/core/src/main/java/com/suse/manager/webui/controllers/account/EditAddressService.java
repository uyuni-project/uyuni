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

import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.common.validator.Validator;
import com.redhat.rhn.common.validator.ValidatorError;
import com.redhat.rhn.common.validator.ValidatorException;
import com.redhat.rhn.common.validator.ValidatorService;
import com.redhat.rhn.domain.user.Address;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.domain.user.UserFactory;
import com.redhat.rhn.frontend.struts.Scrubber;
import com.redhat.rhn.manager.user.UserManager;

import java.io.IOException;
import java.util.List;

/**
 * Reads and updates the address of a user, like the former Struts EditAddressSetupAction and EditAddressAction
 */
public class EditAddressService {

    // The constraints of the edit address form, shared with the user administration page
    private static final String VALIDATION_XSD =
            "/com/redhat/rhn/frontend/action/user/validation/editAddressForm.xsd";

    /**
     * Get the address of a user together with the countries to choose from
     * @param user the user
     * @return the data to show
     */
    public EditAddressJson getAddress(User user) {
        List<EditAddressJson.Country> countries = LocalizationService.getInstance().availableCountries()
                .entrySet().stream()
                .map(entry -> new EditAddressJson.Country(entry.getKey(), entry.getValue()))
                .toList();
        return new EditAddressJson(user.getAddress(), countries);
    }

    /**
     * Validate the new address and store it if it is valid
     * @param user the user to update
     * @param request the new address
     * @return the localized error messages, empty if the address was updated
     */
    public List<String> update(User user, EditAddressRequest request) {
        scrub(request);
        List<String> errors = validate(request);
        if (!errors.isEmpty()) {
            return errors;
        }

        Address address = user.getAddress();
        if (address == null) {
            address = UserFactory.createAddress();
            user.setAddress(address);
        }
        address.setPhone(request.getPhone());
        address.setFax(request.getFax());
        address.setAddress1(request.getAddress1());
        address.setAddress2(request.getAddress2());
        address.setCity(request.getCity());
        address.setState(request.getState());
        address.setZip(request.getZip());
        address.setCountry(request.getCountry());
        UserManager.storeUser(user);
        return errors;
    }

    // Same input cleaning the Struts form applied
    private static void scrub(EditAddressRequest request) {
        request.setAddress1((String) Scrubber.scrub(request.getAddress1()));
        request.setAddress2((String) Scrubber.scrub(request.getAddress2()));
        request.setCity((String) Scrubber.scrub(request.getCity()));
        request.setState((String) Scrubber.scrub(request.getState()));
        request.setZip((String) Scrubber.scrub(request.getZip()));
        request.setCountry((String) Scrubber.scrub(request.getCountry()));
        request.setPhone((String) Scrubber.scrub(request.getPhone()));
        request.setFax((String) Scrubber.scrub(request.getFax()));
    }

    private static List<String> validate(EditAddressRequest request) {
        try {
            Validator validator = Validator.getInstance(EditAddressService.class.getResource(VALIDATION_XSD));
            return ValidatorService.getInstance().validateObject(request, validator).getErrors().stream()
                    .map(ValidatorError::getLocalizedMessage)
                    .toList();
        }
        catch (IOException e) {
            throw new ValidatorException("Failed to instantiate Validator", e);
        }
    }
}
