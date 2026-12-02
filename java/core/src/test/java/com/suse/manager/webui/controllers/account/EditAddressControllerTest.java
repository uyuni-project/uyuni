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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.testing.UserTestUtils;

import com.suse.manager.webui.controllers.BaseControllerTestCase;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.UnsupportedEncodingException;
import java.util.Map;

import spark.ModelAndView;
import spark.Request;

public class EditAddressControllerTest extends BaseControllerTestCase {

    private static final String VIEW_URL = "/manager/account/edit-address";
    private static final String API_URL = "/manager/api/account/edit-address";
    private static final String FLASH = "___flash";

    private EditAddressController controller;

    @BeforeEach
    public void setUp() {
        controller = new EditAddressController(new EditAddressService());
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static JsonObject address(String country, String state) {
        JsonObject body = new JsonObject();
        body.addProperty("phone", "650-555-1212");
        body.addProperty("fax", "650-555-1213");
        body.addProperty("address1", "444 Castro");
        body.addProperty("address2", "#1");
        body.addProperty("city", "Mountain View");
        body.addProperty("state", state);
        body.addProperty("zip", "94043");
        body.addProperty("country", country);
        return body;
    }

    private JsonObject update(User target, Request request) {
        return parse(controller.update(request, response, target));
    }

    private JsonObject update(User target, JsonObject body) throws UnsupportedEncodingException {
        return update(target, getPostRequestWithCsrfAndBody(API_URL, body.toString()));
    }

    private JsonObject show(User target) {
        ModelAndView view = controller.show(getRequestWithCsrf(VIEW_URL), response, target);
        assertEquals("controllers/account/templates/edit-address.jade", view.getViewName());
        return parse((String) ((Map<?, ?>) view.getModel()).get("address"));
    }

    @Test
    public void testShowWithAddress() {
        user.setAddress(UserTestUtils.createTestAddress());

        JsonObject data = show(user);

        assertEquals("444 Castro", data.get("address1").getAsString());
        assertEquals("#1", data.get("address2").getAsString());
        assertEquals("Mountain View", data.get("city").getAsString());
        assertEquals("CA", data.get("state").getAsString());
        assertEquals("94043", data.get("zip").getAsString());
        assertEquals("US", data.get("country").getAsString());
        assertEquals("650-555-1212", data.get("phone").getAsString());
        assertEquals("650-555-1212", data.get("fax").getAsString());
        assertFalse(data.getAsJsonArray("countries").isEmpty());
    }

    @Test
    public void testShowWithoutAddress() {
        user.setAddress(null);

        JsonObject data = show(user);

        assertEquals("", data.get("address1").getAsString());
        assertEquals("", data.get("country").getAsString());
        assertFalse(data.getAsJsonArray("countries").isEmpty());
    }

    @Test
    public void testUpdateCreatesTheAddress() throws UnsupportedEncodingException {
        user.setAddress(null);
        Request request = getPostRequestWithCsrfAndBody(API_URL, address("US", "CA").toString());

        JsonObject result = update(user, request);

        assertTrue(result.get("success").getAsBoolean());
        assertNotNull(user.getAddress());
        assertEquals("444 Castro", user.getAddress().getAddress1());
        assertEquals("#1", user.getAddress().getAddress2());
        assertEquals("Mountain View", user.getAddress().getCity());
        assertEquals("CA", user.getAddress().getState());
        assertEquals("94043", user.getAddress().getZip());
        assertEquals("US", user.getAddress().getCountry());
        assertEquals("650-555-1212", user.getAddress().getPhone());
        assertEquals("650-555-1213", user.getAddress().getFax());
        assertNotNull(request.session().attribute(FLASH));
    }

    @Test
    public void testUpdateExistingAddress() throws UnsupportedEncodingException {
        user.setAddress(UserTestUtils.createTestAddress());
        JsonObject body = address("DE", "");
        body.addProperty("city", "Berlin");

        JsonObject result = update(user, body);

        assertTrue(result.get("success").getAsBoolean());
        assertEquals("Berlin", user.getAddress().getCity());
        assertEquals("DE", user.getAddress().getCountry());
    }

    @Test
    public void testStateNotRequiredOutsideUsAndCanada() throws UnsupportedEncodingException {
        assertTrue(update(user, address("DE", "")).get("success").getAsBoolean());
    }

    @Test
    public void testStateRequiredForUsAndCanada() throws UnsupportedEncodingException {
        for (String country : new String[] {"US", "CA"}) {
            JsonObject result = update(user, address(country, ""));

            assertFalse(result.get("success").getAsBoolean());
            assertEquals(400, response.status());
        }
    }

    @Test
    public void testMissingRequiredFields() throws UnsupportedEncodingException {
        for (String field : new String[] {"phone", "address1", "city", "zip", "country"}) {
            JsonObject body = address("DE", "");
            body.addProperty(field, "");
            Request request = getPostRequestWithCsrfAndBody(API_URL, body.toString());

            JsonObject result = update(user, request);

            assertFalse(result.get("success").getAsBoolean(), field);
            assertFalse(result.getAsJsonArray("messages").isEmpty(), field);
            assertNull(request.session().attribute(FLASH), field);
        }
    }

    @Test
    public void testTooLongFields() throws UnsupportedEncodingException {
        JsonObject body = address("DE", "");
        body.addProperty("phone", "1".repeat(33));
        body.addProperty("city", "c".repeat(129));

        JsonObject result = update(user, body);

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
        assertTrue(result.getAsJsonArray("messages").size() >= 2);
    }

    @Test
    public void testInvalidAddressIsNotStored() throws UnsupportedEncodingException {
        user.setAddress(UserTestUtils.createTestAddress());
        JsonObject body = address("DE", "");
        body.addProperty("city", "");

        update(user, body);

        assertEquals("Mountain View", user.getAddress().getCity());
    }

    @Test
    public void testInvalidBody() throws UnsupportedEncodingException {
        JsonObject result = update(user, getPostRequestWithCsrfAndBody(API_URL, "not json"));

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
    }
}
