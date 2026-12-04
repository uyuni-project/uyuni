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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.user.UserManager;
import com.redhat.rhn.testing.UserTestUtils;

import com.suse.manager.webui.controllers.BaseControllerTestCase;
import com.suse.manager.webui.utils.FlashScopeHelper;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.UnsupportedEncodingException;
import java.util.Map;

import spark.HaltException;
import spark.ModelAndView;
import spark.Request;

public class UserDetailsAdminControllerTest extends BaseControllerTestCase {

    private static final String VIEW_URL = "/manager/users/user-details";
    private static final String API_URL = "/manager/api/users/user-details";
    private static final String ACCOUNT_URL = "/rhn/manager/account/user-details";

    private UserDetailsAdminController controller;
    private User other;

    @BeforeEach
    public void setUp() {
        controller = new UserDetailsAdminController(new UserDetailsAdminService()) {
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

    private static JsonObject body(User target) {
        JsonObject body = new JsonObject();
        body.addProperty("uid", target.getId());
        body.addProperty("prefix", "Mr.");
        body.addProperty("firstNames", "Jane");
        body.addProperty("lastName", "Doe");
        body.addProperty("title", "Tester");
        body.addProperty("usePam", false);
        body.addProperty("readonly", false);
        body.addProperty("desiredpassword", "");
        body.addProperty("desiredpasswordConfirm", "");
        body.add("roles", new JsonArray());
        return body;
    }

    private JsonObject update(JsonObject body) throws UnsupportedEncodingException {
        return parse(controller.update(getPostRequestWithCsrfAndBody(API_URL, body.toString()), response, user));
    }

    private static String message(JsonObject result) {
        return result.getAsJsonArray("messages").get(0).getAsString();
    }

    private ModelAndView show(Map<String, String> params) {
        return controller.show(getRequestWithCsrfAndParams(VIEW_URL, params), response, user);
    }

    @Test
    public void testShow() {
        other.setEmail("other@example.com");

        ModelAndView view = show(Map.of("uid", String.valueOf(other.getId())));

        assertEquals("controllers/account/templates/users-user-details.jade", view.getViewName());
        Map<?, ?> model = (Map<?, ?>) view.getModel();
        assertEquals(other.getLogin(), model.get("login"));
        assertEquals(other.getId(), model.get("uid"));
        assertEquals(false, model.get("disabled"));
        assertEquals("<ul class=\"tabs\"></ul>", model.get("tabs"));
        JsonObject details = parse((String) model.get("details"));
        assertEquals("other@example.com", details.get("email").getAsString());
        assertEquals(other.getLogin(), details.get("login").getAsString());
        assertFalse(details.get("readonly").getAsBoolean());
        assertEquals(2, details.getAsJsonArray("adminRoles").size());
        assertTrue(details.getAsJsonArray("prefixes").size() > 0);
        assertTrue(details.get("temporaryRoles").isJsonNull());
        assertEquals("null", model.get("flashMessage"));
    }

    @Test
    public void testShowMarksLockedRoles() {
        ModelAndView view = show(Map.of("uid", String.valueOf(user.getId())));

        JsonObject details = parse((String) ((Map<?, ?>) view.getModel()).get("details"));
        for (var element : details.getAsJsonArray("adminRoles")) {
            JsonObject role = element.getAsJsonObject();
            boolean satAdmin = RoleFactory.SAT_ADMIN.getLabel().equals(role.get("value").getAsString());
            if (satAdmin) {
                assertTrue(role.get("disabled").getAsBoolean());
            }
            if (RoleFactory.ORG_ADMIN.getLabel().equals(role.get("value").getAsString())) {
                assertTrue(role.get("selected").getAsBoolean());
                assertFalse(role.get("disabled").getAsBoolean());
            }
        }
        boolean hasLockedRbacRole = false;
        for (var element : details.getAsJsonArray("rbacRoles")) {
            JsonObject role = element.getAsJsonObject();
            if (role.get("disabled").getAsBoolean()) {
                hasLockedRbacRole = true;
                assertTrue(role.get("name").getAsString().endsWith(" - [ Admin Access ]"));
            }
        }
        assertTrue(hasLockedRbacRole);
    }

    @Test
    public void testShowFlashedError() {
        Request request = getRequestWithCsrfAndParams(VIEW_URL, Map.of("uid", String.valueOf(other.getId())));
        request.attribute("___flash", "You cannot delete yourself");
        assertEquals("You cannot delete yourself", FlashScopeHelper.flash(request));

        ModelAndView view = controller.show(request, response, user);

        assertEquals("\"You cannot delete yourself\"", ((Map<?, ?>) view.getModel()).get("flashMessage"));
    }

    @Test
    public void testShowUnknownOrInvalidUser() {
        assertThrows(HaltException.class, () -> show(Map.of("uid", "-1")));
        assertThrows(HaltException.class, () -> show(Map.of("uid", "not-a-number")));
        assertThrows(HaltException.class, () -> controller.show(getRequestWithCsrf(VIEW_URL), response, user));
    }

    @Test
    public void testUpdateDetails() throws UnsupportedEncodingException {
        JsonObject body = body(other);
        body.addProperty("usePam", true);
        body.addProperty("readonly", true);

        JsonObject result = update(body);

        assertTrue(result.get("success").getAsBoolean());
        assertEquals(LocalizationService.getInstance().getMessage("message.userInfoUpdated"), message(result));
        assertEquals("Jane", other.getFirstNames());
        assertEquals("Doe", other.getLastName());
        assertEquals("Tester", other.getTitle());
        assertEquals("Mr.", other.getPrefix());
        assertTrue(other.getUsePamAuthentication());
        assertTrue(other.isReadOnly());
        JsonObject data = result.getAsJsonObject("data");
        assertTrue(data.get("redirectUrl").isJsonNull());
        assertEquals("Jane", data.getAsJsonObject("details").get("firstNames").getAsString());
    }

    @Test
    public void testUpdateEmptyPrefixIsStoredAsSpace() throws UnsupportedEncodingException {
        JsonObject body = body(other);
        body.addProperty("prefix", "");

        update(body);

        assertEquals(" ", other.getPrefix());
    }

    @Test
    public void testUpdatePassword() throws UnsupportedEncodingException {
        String oldPassword = other.getPassword();
        JsonObject body = body(other);
        body.addProperty("desiredpassword", "Valid-Passw0rd!");
        body.addProperty("desiredpasswordConfirm", "Valid-Passw0rd!");

        JsonObject result = update(body);

        assertTrue(result.get("success").getAsBoolean());
        assertNotNull(other.getPassword());
        assertFalse(other.getPassword().equals(oldPassword));
    }

    @Test
    public void testPasswordMismatch() throws UnsupportedEncodingException {
        JsonObject body = body(other);
        body.addProperty("desiredpassword", "Valid-Passw0rd!");
        body.addProperty("desiredpasswordConfirm", "other");

        JsonObject result = update(body);

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
        assertEquals(LocalizationService.getInstance().getMessage("error.password_mismatch"), message(result));
        assertFalse("Jane".equals(other.getFirstNames()));
    }

    @Test
    public void testInvalidNames() throws UnsupportedEncodingException {
        JsonObject body = body(other);
        body.addProperty("firstNames", "");
        body.addProperty("lastName", "x".repeat(129));

        JsonObject result = update(body);

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
        assertEquals(2, result.getAsJsonArray("messages").size());
    }

    @Test
    public void testNamesAreScrubbed() throws UnsupportedEncodingException {
        JsonObject body = body(other);
        body.addProperty("firstNames", "<b>Jane</b>");

        update(body);

        assertFalse(other.getFirstNames().contains("<"));
    }

    @Test
    public void testLastOrgAdminCannotBeReadOnly() throws UnsupportedEncodingException {
        JsonObject body = body(user);
        body.addProperty("readonly", true);
        body.add("roles", rolesOf(RoleFactory.ORG_ADMIN.getLabel()));

        JsonObject result = update(body);

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(LocalizationService.getInstance().getMessage("error.readonly_org_admin",
                user.getOrg().getName()), message(result));
        assertFalse(user.isReadOnly());
    }

    @Test
    public void testAddAndRemoveOrgAdminRole() throws UnsupportedEncodingException {
        JsonObject body = body(other);
        body.add("roles", rolesOf(RoleFactory.ORG_ADMIN.getLabel()));

        assertTrue(update(body).get("success").getAsBoolean());
        assertTrue(other.hasPermanentRole(RoleFactory.ORG_ADMIN));

        assertTrue(update(body(other)).get("success").getAsBoolean());
        assertFalse(other.hasPermanentRole(RoleFactory.ORG_ADMIN));
    }

    @Test
    public void testSatAdminRoleCannotBeChanged() throws UnsupportedEncodingException {
        JsonObject body = body(other);
        body.add("roles", rolesOf(RoleFactory.SAT_ADMIN.getLabel()));

        update(body);

        assertFalse(other.hasPermanentRole(RoleFactory.SAT_ADMIN));
    }

    @Test
    public void testLastOrgAdminCannotLoseTheRole() throws UnsupportedEncodingException {
        JsonObject result = update(body(user));

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
        assertEquals(LocalizationService.getInstance().getMessage("userdetails.jsp.error.lastorgadmin"),
                message(result));
        assertTrue(user.hasPermanentRole(RoleFactory.ORG_ADMIN));
    }

    @Test
    public void testRemovingOwnOrgAdminRoleRedirectsToAccount() throws UnsupportedEncodingException {
        other.addPermanentRole(RoleFactory.ORG_ADMIN);
        UserManager.storeUser(other);

        JsonObject result = update(body(user));

        assertTrue(result.get("success").getAsBoolean());
        assertEquals(ACCOUNT_URL, result.getAsJsonObject("data").get("redirectUrl").getAsString());
        assertFalse(user.hasPermanentRole(RoleFactory.ORG_ADMIN));
    }

    @Test
    public void testUpdateUnknownUser() throws UnsupportedEncodingException {
        JsonObject body = body(other);
        body.addProperty("uid", -1L);

        JsonObject result = update(body);

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(404, response.status());
    }

    @Test
    public void testInvalidBody() throws UnsupportedEncodingException {
        assertFalse(parse(controller.update(getPostRequestWithCsrfAndBody(API_URL, "not json"), response, user))
                .get("success").getAsBoolean());
        assertEquals(400, response.status());

        JsonObject withoutUid = body(other);
        withoutUid.remove("uid");
        assertFalse(update(withoutUid).get("success").getAsBoolean());
        assertEquals(400, response.status());
    }

    private static JsonArray rolesOf(String... labels) {
        JsonArray roles = new JsonArray();
        for (String label : labels) {
            roles.add(label);
        }
        return roles;
    }
}
