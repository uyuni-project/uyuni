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
import com.redhat.rhn.domain.user.User;

/**
 * The mailing address shown on the addresses page
 */
public class AddressesJson {

    private final long uid;
    private final String address1;
    private final String address2;
    private final String city;
    private final String state;
    private final String zip;
    private final String phone;
    private final String fax;

    /**
     * Constructor
     * @param user the user owning the address
     */
    public AddressesJson(User user) {
        Address address = user.getAddress();
        uid = user.getId();
        address1 = address == null ? null : address.getAddress1();
        address2 = address == null ? null : address.getAddress2();
        city = address == null ? null : address.getCity();
        state = address == null ? null : address.getState();
        zip = address == null ? null : address.getZip();
        phone = address == null ? null : address.getPhone();
        fax = address == null ? null : address.getFax();
    }

    /**
     * @return the id of the user owning the address
     */
    public long getUid() {
        return uid;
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
}
