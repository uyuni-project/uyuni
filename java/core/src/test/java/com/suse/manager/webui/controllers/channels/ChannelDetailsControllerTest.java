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

package com.suse.manager.webui.controllers.channels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.testing.ChannelTestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import com.suse.manager.webui.controllers.BaseControllerTestCase;
import com.suse.manager.webui.controllers.channels.ChannelDetailsController.UpdateMessage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import spark.HaltException;
import spark.ModelAndView;
import spark.Request;

public class ChannelDetailsControllerTest extends BaseControllerTestCase {

    private static final String VIEW_URL = "/manager/channels/details";
    private static final String API_URL = "/manager/api/channels/details";
    private static final String FLASH = "___flash";

    private ChannelDetailsController controller;
    private Channel channel;

    @BeforeEach
    public void setUp() throws Exception {
        controller = new ChannelDetailsController(new ChannelDetailsService()) {
            @Override
            protected String renderTabs(Request request) {
                return "<ul class=\"tabs\"></ul>";
            }
        };
        channel = ChannelTestUtils.createBaseChannel(user);
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }

    private static JsonObject body(Long cid, String global, boolean gpgCheck) {
        JsonObject body = new JsonObject();
        body.addProperty("cid", cid);
        body.addProperty("global", global);
        body.addProperty("gpgCheck", gpgCheck);
        return body;
    }

    private ModelAndView show(User target, String cid) {
        Request request = getRequestWithCsrfAndParams(VIEW_URL, Map.of("cid", cid));
        return controller.show(request, response, target);
    }

    private JsonObject update(User target, Request request) {
        return parse(controller.update(request, response, target));
    }

    private Request updateRequest(JsonObject body) throws Exception {
        return getPostRequestWithCsrfAndBody(API_URL, body.toString());
    }

    @Test
    public void testShow() {
        ModelAndView view = show(user, String.valueOf(channel.getId()));

        assertEquals("controllers/channels/templates/channel-details.jade", view.getViewName());
        Map<?, ?> model = (Map<?, ?>) view.getModel();
        assertEquals(channel.getName(), model.get("channelName"));
        assertEquals(true, model.get("canManageChannel"));
        assertEquals("<ul class=\"tabs\"></ul>", model.get("tabs"));
        assertEquals("null", model.get("flashMessage"));

        JsonObject data = parse((String) model.get("channel"));
        assertEquals(channel.getId(), data.get("cid").getAsLong());
        assertEquals(channel.getName(), data.get("name").getAsString());
        assertEquals(channel.getLabel(), data.get("label").getAsString());
        assertTrue(data.get("parentChannel").isJsonNull());
        assertEquals(channel.getChannelArch().getName(), data.get("archName").getAsString());
        assertEquals(channel.getChannelFamily().getName(), data.get("channelFamily").getAsString());
        assertEquals(channel.isGPGCheck(), data.get("gpgCheck").getAsBoolean());
        assertTrue(data.get("hasAccess").getAsBoolean());
    }

    @Test
    public void testShowChildChannel() throws Exception {
        Channel child = ChannelTestUtils.createChildChannel(user, channel);

        JsonObject data = parse((String) ((Map<?, ?>) show(user, String.valueOf(child.getId())).getModel())
                .get("channel"));

        assertEquals(channel.getId(), data.getAsJsonObject("parentChannel").get("id").getAsLong());
        assertEquals(channel.getName(), data.getAsJsonObject("parentChannel").get("name").getAsString());
    }

    @Test
    public void testShowWithoutAccessToTheSettings() {
        User plainUser = UserTestUtils.createUser("plainuser", user.getOrg().getId());

        JsonObject data = parse((String) ((Map<?, ?>) show(plainUser, String.valueOf(channel.getId())).getModel())
                .get("channel"));

        assertFalse(data.get("hasAccess").getAsBoolean());
    }

    @Test
    public void testShowUnknownOrInvalidChannel() {
        assertThrows(HaltException.class, () -> show(user, "-1"));
        assertThrows(HaltException.class, () -> show(user, "not-a-number"));
    }

    @Test
    public void testShowFlashMessage() {
        Request request = getRequestWithCsrfAndParams(VIEW_URL, Map.of("cid", String.valueOf(channel.getId())));
        request.attribute(FLASH, new UpdateMessage("My channel", true));

        ModelAndView view = controller.show(request, response, user);

        JsonObject flash = parse((String) ((Map<?, ?>) view.getModel()).get("flashMessage"));
        assertEquals("My channel", flash.get("channelName").getAsString());
        assertTrue(flash.get("perUserRestriction").getAsBoolean());
    }

    @Test
    public void testUpdateToAllUsersWithGpgCheck() throws Exception {
        channel.setGPGCheck(false);
        Request request = updateRequest(body(channel.getId(), "all", true));

        JsonObject result = update(user, request);

        assertTrue(result.get("success").getAsBoolean());
        assertTrue(channel.isGloballySubscribable(user.getOrg()));
        assertTrue(channel.isGPGCheck());
        UpdateMessage flash = request.session().attribute(FLASH);
        assertEquals(channel.getName(), flash.channelName());
        assertFalse(flash.perUserRestriction());
    }

    @Test
    public void testUpdateToSelectedUsers() throws Exception {
        channel.setGloballySubscribable(true, user.getOrg());
        Request request = updateRequest(body(channel.getId(), "selected", false));

        JsonObject result = update(user, request);

        assertTrue(result.get("success").getAsBoolean());
        assertFalse(channel.isGloballySubscribable(user.getOrg()));
        assertFalse(channel.isGPGCheck());
        assertTrue(((UpdateMessage) request.session().attribute(FLASH)).perUserRestriction());
    }

    @Test
    public void testUpdateWithoutAccess() throws Exception {
        User plainUser = UserTestUtils.createUser("plainuser", user.getOrg().getId());
        boolean globally = channel.isGloballySubscribable(user.getOrg());
        Request request = updateRequest(body(channel.getId(), globally ? "selected" : "all", true));

        JsonObject result = update(plainUser, request);

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(403, response.status());
        assertEquals(globally, channel.isGloballySubscribable(user.getOrg()));
        assertNull(request.session().attribute(FLASH));
    }

    @Test
    public void testUpdateUnknownChannel() throws Exception {
        JsonObject result = update(user, updateRequest(body(-1L, "all", false)));

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(404, response.status());
    }

    @Test
    public void testUpdateInvalidSubscriptionMode() throws Exception {
        JsonObject result = update(user, updateRequest(body(channel.getId(), "everybody", false)));

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
    }

    @Test
    public void testUpdateInvalidBody() throws Exception {
        Request request = getPostRequestWithCsrfAndBody(API_URL, "not json");

        JsonObject result = update(user, request);

        assertFalse(result.get("success").getAsBoolean());
        assertEquals(400, response.status());
        assertNotNull(result.getAsJsonArray("messages"));
        assertNull(request.session().attribute(FLASH));
    }
}
