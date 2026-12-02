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

/**
 * The address submitted from the edit address page
 */
public class EditAddressRequest {

    private String address1;
    private String address2;
    private String city;
    private String state;
    private String zip;
    private String country;
    private String phone;
    private String fax;

    /**
     * @return the first address line
     */
    public String getAddress1() {
        return address1;
    }

    /**
     * @param address1In the first address line
     */
    public void setAddress1(String address1In) {
        address1 = address1In;
    }

    /**
     * @return the second address line
     */
    public String getAddress2() {
        return address2;
    }

    /**
     * @param address2In the second address line
     */
    public void setAddress2(String address2In) {
        address2 = address2In;
    }

    /**
     * @return the city
     */
    public String getCity() {
        return city;
    }

    /**
     * @param cityIn the city
     */
    public void setCity(String cityIn) {
        city = cityIn;
    }

    /**
     * @return the state
     */
    public String getState() {
        return state;
    }

    /**
     * @param stateIn the state
     */
    public void setState(String stateIn) {
        state = stateIn;
    }

    /**
     * @return the zip code
     */
    public String getZip() {
        return zip;
    }

    /**
     * @param zipIn the zip code
     */
    public void setZip(String zipIn) {
        zip = zipIn;
    }

    /**
     * @return the ISO code of the country
     */
    public String getCountry() {
        return country;
    }

    /**
     * @param countryIn the ISO code of the country
     */
    public void setCountry(String countryIn) {
        country = countryIn;
    }

    /**
     * @return the phone number
     */
    public String getPhone() {
        return phone;
    }

    /**
     * @param phoneIn the phone number
     */
    public void setPhone(String phoneIn) {
        phone = phoneIn;
    }

    /**
     * @return the fax number
     */
    public String getFax() {
        return fax;
    }

    /**
     * @param faxIn the fax number
     */
    public void setFax(String faxIn) {
        fax = faxIn;
    }
}
