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

import com.redhat.rhn.domain.user.Address;

import java.util.List;

/**
 * The data shown on the edit address page
 */
public class EditAddressJson {

    /**
     * A country choice
     * @param label the localized country name
     * @param value the ISO country code
     */
    public record Country(String label, String value) { }

    private final String address1;
    private final String address2;
    private final String city;
    private final String state;
    private final String zip;
    private final String country;
    private final String phone;
    private final String fax;
    private final List<Country> countries;

    /**
     * Constructor
     * @param address the address to edit, null if the user has none yet
     * @param countriesIn the countries to choose from
     */
    public EditAddressJson(Address address, List<Country> countriesIn) {
        address1 = address == null ? "" : address.getAddress1();
        address2 = address == null ? "" : address.getAddress2();
        city = address == null ? "" : address.getCity();
        state = address == null ? "" : address.getState();
        zip = address == null ? "" : address.getZip();
        country = address == null ? "" : address.getCountry();
        phone = address == null ? "" : address.getPhone();
        fax = address == null ? "" : address.getFax();
        countries = countriesIn;
    }

    /**
     * @return the first address line
     */
    public String getAddress1() {
        return address1;
    }

    /**
     * @return the second address line
     */
    public String getAddress2() {
        return address2;
    }

    /**
     * @return the city
     */
    public String getCity() {
        return city;
    }

    /**
     * @return the state
     */
    public String getState() {
        return state;
    }

    /**
     * @return the zip code
     */
    public String getZip() {
        return zip;
    }

    /**
     * @return the ISO code of the country
     */
    public String getCountry() {
        return country;
    }

    /**
     * @return the phone number
     */
    public String getPhone() {
        return phone;
    }

    /**
     * @return the fax number
     */
    public String getFax() {
        return fax;
    }

    /**
     * @return the countries to choose from
     */
    public List<Country> getCountries() {
        return countries;
    }
}
