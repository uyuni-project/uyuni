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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.user.Address;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.testing.UserTestUtils;

import com.suse.manager.webui.controllers.BaseControllerTestCase;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import spark.ModelAndView;
import spark.Request;

public class AddressesControllerTest extends BaseControllerTestCase {

    private static final String VIEW_URL = "/manager/account/addresses";

    private AddressesController controller;

    @BeforeEach
    public void setUp() {
        controller = new AddressesController();
    }

    private JsonObject show(User target) {
        ModelAndView view = controller.show(getRequestWithCsrf(VIEW_URL), response, target);
        assertEquals("controllers/account/templates/addresses.jade", view.getViewName());
        return JsonParser.parseString((String) ((Map<?, ?>) view.getModel()).get("address")).getAsJsonObject();
    }

    @Test
    public void testShowWithAddress() {
        user.setAddress(UserTestUtils.createTestAddress());

        JsonObject address = show(user);

        assertEquals("444 Castro", address.get("address1").getAsString());
        assertEquals("#1", address.get("address2").getAsString());
        assertEquals("Mountain View", address.get("city").getAsString());
        assertEquals("CA", address.get("state").getAsString());
        assertEquals("94043", address.get("zip").getAsString());
        assertEquals("650-555-1212", address.get("phone").getAsString());
        assertEquals("650-555-1212", address.get("fax").getAsString());
    }

    @Test
    public void testShowWithBlankCityAndZip() {
        Address blank = UserTestUtils.createTestAddress();
        blank.setCity("");
        blank.setZip("");
        user.setAddress(blank);

        JsonObject address = show(user);

        assertEquals("", address.get("city").getAsString());
        assertEquals("", address.get("zip").getAsString());
    }

    @Test
    public void testShowWithoutAddress() {
        user.setAddress(null);

        JsonObject address = show(user);

        assertTrue(address.get("city").isJsonNull());
        assertTrue(address.get("zip").isJsonNull());
    }

    @Test
    public void testShowWithoutFlashMessage() {
        ModelAndView view = controller.show(getRequestWithCsrf(VIEW_URL), response, user);

        assertEquals("null", ((Map<?, ?>) view.getModel()).get("flashMessage"));
    }

    @Test
    public void testShowWithFlashMessage() {
        Request request = getRequestWithCsrf(VIEW_URL);
        request.attribute("___flash", "Address changed");

        ModelAndView view = controller.show(request, response, user);

        assertEquals("\"Address changed\"", ((Map<?, ?>) view.getModel()).get("flashMessage"));
    }
}
