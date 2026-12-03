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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.testing.UserTestUtils;

import com.suse.manager.webui.controllers.BaseControllerTestCase;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.UnsupportedEncodingException;
import java.util.Map;

import spark.HaltException;
import spark.ModelAndView;
import spark.Request;

public class ChangeEmailControllerTest extends BaseControllerTestCase {

    private static final String ACCOUNT_VIEW_URL = "/manager/account/change-email";
    private static final String USER_VIEW_URL = "/manager/users/change-email";
    private static final String ACCOUNT_API_URL = "/manager/api/account/change-email";
    private static final String USER_API_URL = "/manager/api/users/change-email";

    private ChangeEmailController controller;
    private User other;

    @BeforeEach
    public void setUp() {
        controller = new ChangeEmailController(new ChangeEmailService()) {
            @Override
            protected String renderTabs(Request request) {
                return "<ul class=\"tabs\"></ul>";
            }
        };
        other = UserTestUtils.createUser("other-user", user.getOrg().getId());
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static JsonObject body(String email, Long uid) {
        JsonObject body = new JsonObject();
        body.addProperty("email", email);
        if (uid != null) {
            body.addProperty("uid", uid);
        }
        return body;
    }

    private JsonObject updateAccount(JsonObject body) throws UnsupportedEncodingException {
        return parse(controller.updateAccount(getPostRequestWithCsrfAndBody(ACCOUNT_API_URL, body.toString()),
                response, user));
    }

    private JsonObject updateUser(String body) throws UnsupportedEncodingException {
        return parse(controller.updateUser(getPostRequestWithCsrfAndBody(USER_API_URL, body), response, user));
    }

    private static String message(JsonObject result) {
        return result.getAsJsonArray("messages").get(0).getAsString();
    }

    @Test
    public void testShowAccount() {
        user.setEmail("me@example.com");

        ModelAndView view = controller.showAccount(getRequestWithCsrf(ACCOUNT_VIEW_URL), response, user);

        assertEquals("controllers/account/templates/change-email.jade", view.getViewName());
        JsonObject details = parse((String) ((Map<?, ?>) view.getModel()).get("details"));
        assertEquals("me@example.com", details.get("email").getAsString());
        assertEquals(user.getId(), details.get("uid").getAsLong());
        assertTrue(details.get("maxEmailLength").getAsInt() > 0);
    }

    @Test
    public void testShowUser() {
        other.setEmail("other@example.com");
        Request request = getRequestWithCsrfAndParams(USER_VIEW_URL, Map.of("uid", String.valueOf(other.getId())));

        ModelAndView view = controller.showUser(request, response, user);

        assertEquals("controllers/account/templates/users-change-email.jade", view.getViewName());
        Map<?, ?> model = (Map<?, ?>) view.getModel();
        assertEquals(other.getLogin(), model.get("login"));
        assertEquals(other.getId(), model.get("uid"));
        assertEquals(false, model.get("disabled"));
        assertEquals("<ul class=\"tabs\"></ul>", model.get("tabs"));
        assertEquals("other@example.com", parse((String) model.get("details")).get("email").getAsString());
    }

    @Test
    public void testShowUnknownOrInvalidUser() {
        assertThrows(HaltException.class, () -> controller.showUser(
                getRequestWithCsrfAndParams(USER_VIEW_URL, Map.of("uid", "-1")), response, user));
        assertThrows(HaltException.class, () -> controller.showUser(
                getRequestWithCsrfAndParams(USER_VIEW_URL, Map.of("uid", "not-a-number")), response, user));
        assertThrows(HaltException.class, () -> controller.showUser(
                getRequestWithCsrf(USER_VIEW_URL), response, user));
    }

    @Test
    public void testUpdateAccount() throws UnsupportedEncodingException {
        user.setEmail("me@example.com");

        JsonObject result = updateAccount(body("new@example.com", null));

        assertTrue(result.get("success").getAsBoolean());
        assertEquals(LocalizationService.getInstance().getMessage("email.verified"), message(result));
        assertEquals("new@example.com", user.getEmail());
    }

    @Test
    public void testUpdateAccountIgnoresTheUid() throws UnsupportedEncodingException {
        other.setEmail("other@example.com");

        updateAccount(body("new@example.com", other.getId()));

        assertEquals("new@example.com", user.getEmail());
        assertEquals("other@example.com", other.getEmail());
    }

    @Test
    public void testUpdateUser() throws UnsupportedEncodingException {
        other.setEmail("other@example.com");

        JsonObject result = updateUser(body("new@example.com", other.getId()).toString());

        assertTrue(result.get("success").getAsBoolean());
        assertEquals("new@example.com", other.getEmail());
    }

    @Test
    public void testSameEmail() throws UnsupportedEncodingException {
        user.setEmail("me@example.com");

        JsonObject result = updateAccount(body("me@example.com", null));

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
        assertEquals(LocalizationService.getInstance().getMessage("error.same_email"), message(result));
    }

    @Test
    public void testInvalidEmail() throws UnsupportedEncodingException {
        user.setEmail("me@example.com");

        for (String email : new String[] {"", "not an address", "a@b@c"}) {
            JsonObject result = updateAccount(body(email, null));

            assertFalse(result.get("success").getAsBoolean(), email);
            assertEquals(LocalizationService.getInstance().getMessage("error.addr_invalid", email),
                    message(result), email);
            assertEquals("me@example.com", user.getEmail(), email);
        }
    }

    @Test
    public void testEmailIsScrubbed() throws UnsupportedEncodingException {
        user.setEmail("me@example.com");

        JsonObject result = updateAccount(body("<b>new@example.com</b>", null));

        assertTrue(result.get("success").getAsBoolean());
        assertFalse(user.getEmail().contains("<"));
    }

    @Test
    public void testUpdateUnknownUser() throws UnsupportedEncodingException {
        JsonObject result = updateUser(body("new@example.com", -1L).toString());

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(404, response.status());
    }

    @Test
    public void testInvalidBody() throws UnsupportedEncodingException {
        assertFalse(updateUser("not json").get("success").getAsBoolean());
        assertEquals(400, response.status());
        assertFalse(updateUser(body("new@example.com", null).toString()).get("success").getAsBoolean());
        assertEquals(400, response.status());
    }
}
