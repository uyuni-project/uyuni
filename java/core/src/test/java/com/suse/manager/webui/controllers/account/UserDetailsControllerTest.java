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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.testing.TestStatics;
import com.redhat.rhn.testing.UserTestUtils;

import com.suse.manager.webui.controllers.BaseControllerTestCase;
import com.suse.manager.webui.controllers.account.service.UserDetailsService;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.UnsupportedEncodingException;
import java.util.Map;

import spark.ModelAndView;

public class UserDetailsControllerTest extends BaseControllerTestCase {

    private static final String VIEW_URL = "/manager/account/user-details";
    private static final String API_URL = "/manager/api/account/user-details";

    private UserDetailsController controller;

    @BeforeEach
    public void setUp() {
        controller = new UserDetailsController(new UserDetailsService());
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static String body(String firstNames, String password, String confirm, boolean usePam) {
        JsonObject body = new JsonObject();
        body.addProperty("prefix", "");
        body.addProperty("firstNames", firstNames);
        body.addProperty("lastName", "Doe");
        body.addProperty("title", "Engineer");
        body.addProperty("usePam", usePam);
        body.addProperty("desiredpassword", password);
        body.addProperty("desiredpasswordConfirm", confirm);
        return body.toString();
    }

    private JsonObject update(User target, String json) throws UnsupportedEncodingException {
        return parse(controller.update(getPostRequestWithCsrfAndBody(API_URL, json), response, target));
    }

    @Test
    public void testShow() {
        ModelAndView view = controller.show(getRequestWithCsrf(VIEW_URL), response, user);

        assertEquals("controllers/account/templates/user-details.jade", view.getViewName());
        JsonObject details = parse((String) ((Map<?, ?>) view.getModel()).get("details"));
        assertEquals(user.getLogin(), details.get("login").getAsString());
        assertEquals(user.getFirstNames(), details.get("firstNames").getAsString());
        assertTrue(details.get("showPam").getAsBoolean());
        assertFalse(details.getAsJsonArray("prefixes").isEmpty());
    }

    @Test
    public void testUpdate() throws UnsupportedEncodingException {
        String oldPassword = user.getPassword();
        JsonObject result = update(user, body("Jane", "", "", true));

        assertTrue(result.get("success").getAsBoolean());
        assertEquals("User information updated", result.getAsJsonArray("messages").get(0).getAsString());
        assertEquals("Jane", result.getAsJsonObject("data").get("firstNames").getAsString());
        assertEquals("Jane", user.getFirstNames());
        assertEquals("Doe", user.getLastName());
        assertEquals("Engineer", user.getTitle());
        // an empty prefix is stored as a blank
        assertEquals(" ", user.getPrefix());
        assertTrue(user.getUsePamAuthentication());
        // an empty password keeps the current one
        assertEquals(oldPassword, user.getPassword());
    }

    @Test
    public void testTextFieldsAreScrubbed() throws UnsupportedEncodingException {
        JsonObject json = parse(body("<b>Ja(n)e{}</b>", "", "", false));
        json.addProperty("lastName", "D<o>e");
        json.addProperty("title", "(Eng){ineer}");
        json.addProperty("prefix", "<Dr.>");

        JsonObject result = update(user, json.toString());

        assertTrue(result.get("success").getAsBoolean());
        assertEquals("bJane/b", user.getFirstNames());
        assertEquals("Doe", user.getLastName());
        assertEquals("Engineer", user.getTitle());
        assertEquals("Dr.", user.getPrefix());
    }

    @Test
    public void testPasswordIsNotScrubbed() throws UnsupportedEncodingException {
        String password = "New<Pass>(word)1";
        JsonObject result = update(user, body("Jane", password, password, false));

        assertTrue(result.get("success").getAsBoolean());
    }

    @Test
    public void testNameMadeOfProhibitedCharsIsInvalid() throws UnsupportedEncodingException {
        JsonObject result = update(user, body("<>", "", "", false));

        assertFalse(result.get("success").getAsBoolean());
    }

    @Test
    public void testUpdatePassword() throws UnsupportedEncodingException {
        String oldPassword = user.getPassword();
        JsonObject result = update(user, body("Jane", "NewPassword1", "NewPassword1", false));

        assertTrue(result.get("success").getAsBoolean());
        assertNotEquals(oldPassword, user.getPassword());
    }

    @Test
    public void testPasswordMismatch() throws UnsupportedEncodingException {
        String oldPassword = user.getPassword();
        String oldFirstNames = user.getFirstNames();
        JsonObject result = update(user, body("Jane", "NewPassword1", "OtherPassword1", false));

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
        assertEquals(oldPassword, user.getPassword());
        assertEquals(oldFirstNames, user.getFirstNames());
    }

    @Test
    public void testPasswordPolicy() throws UnsupportedEncodingException {
        String oldPassword = user.getPassword();
        JsonObject result = update(user, body("Jane", "A", "A", false));

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
        assertFalse(result.getAsJsonArray("messages").isEmpty());
        assertEquals(oldPassword, user.getPassword());
    }

    @Test
    public void testMissingFirstNames() throws UnsupportedEncodingException {
        String oldLastName = user.getLastName();
        JsonObject result = update(user, body("", "", "", false));

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
        assertEquals(oldLastName, user.getLastName());
    }

    @Test
    public void testInvalidBody() throws UnsupportedEncodingException {
        JsonObject result = update(user, "not json");

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
    }

    @Test
    public void testPamOnlyForOrgAdmin() throws UnsupportedEncodingException {
        User regular = UserTestUtils.createUser(TestStatics.TEST_USER + "regular", user.getOrg().getId());
        boolean usePam = regular.getUsePamAuthentication();

        JsonObject result = update(regular, body("Jane", "", "", !usePam));

        assertTrue(result.get("success").getAsBoolean());
        assertEquals(usePam, regular.getUsePamAuthentication());
        assertFalse(result.getAsJsonObject("data").get("showPam").getAsBoolean());
    }
}
