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

import static com.suse.manager.webui.utils.SparkApplicationHelper.json;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withCsrfToken;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUser;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUserPreferences;
import static spark.Spark.get;
import static spark.Spark.halt;
import static spark.Spark.post;

import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.user.User;

import com.suse.manager.webui.utils.FlashScopeHelper;
import com.suse.manager.webui.utils.ViewHelper;
import com.suse.manager.webui.utils.gson.ResultJson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import org.apache.http.HttpStatus;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import spark.ModelAndView;
import spark.Request;
import spark.Response;
import spark.template.jade.JadeTemplateEngine;

/**
 * Spark controller for the details page of a software channel
 */
public class ChannelDetailsController {

    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    private static final String CHANNEL_NAV = "/WEB-INF/nav/channel_detail.xml";

    /**
     * The message shown on the details page after the settings of a channel were updated
     * @param channelName the name of the updated channel
     * @param perUserRestriction true if the subscription is restricted to selected users
     */
    public record UpdateMessage(String channelName, boolean perUserRestriction) { }

    private final ChannelDetailsService service;

    /**
     * Constructor
     * @param serviceIn the channel details service
     */
    public ChannelDetailsController(ChannelDetailsService serviceIn) {
        service = serviceIn;
    }

    /**
     * Initialize the routes of the channel details page
     * @param jade the template engine
     */
    public void initRoutes(JadeTemplateEngine jade) {
        get("/manager/channels/details",
                withUserPreferences(withCsrfToken(withUser(this::show))), jade);
        post("/manager/api/channels/details", withUser(this::update));
    }

    /**
     * Show the channel details page
     * @param request the request, the channel id is the query parameter "cid"
     * @param response the response
     * @param user the logged-in user
     * @return the page
     */
    public ModelAndView show(Request request, Response response, User user) {
        Long cid = parseCid(request.queryParams("cid"));
        Channel channel = cid == null ? null : service.lookupChannel(user, cid);
        if (channel == null) {
            throw halt(HttpStatus.SC_NOT_FOUND);
        }

        Map<String, Object> data = new HashMap<>();
        data.put("channelId", channel.getId());
        data.put("channelName", channel.getName());
        data.put("canManageChannel", service.canManageChannel(user, channel));
        data.put("tabs", renderTabs(request));
        data.put("channel", GSON.toJson(service.getDetails(user, channel)));
        data.put("flashMessage", GSON.toJson(FlashScopeHelper.<UpdateMessage>flash(request)));
        return new ModelAndView(data, "controllers/channels/templates/channel-details.jade");
    }

    /**
     * Update the settings of a channel
     * @param request the request, the body is a {@link ChannelDetailsRequest}
     * @param response the response
     * @param user the logged-in user
     * @return the success message or the error messages
     */
    public String update(Request request, Response response, User user) {
        ChannelDetailsRequest changes;
        try {
            changes = GSON.fromJson(request.body(), ChannelDetailsRequest.class);
        }
        catch (JsonParseException e) {
            changes = null;
        }
        if (changes == null || !changes.isValid()) {
            return error(response, HttpStatus.SC_BAD_REQUEST, "Invalid request body");
        }

        Channel channel = service.lookupChannel(user, changes.getCid());
        if (channel == null) {
            return error(response, HttpStatus.SC_NOT_FOUND, "Channel not found");
        }
        if (!service.hasAccess(user, channel)) {
            return error(response, HttpStatus.SC_FORBIDDEN, "You are not allowed to change this channel");
        }

        service.update(user, channel, changes);
        FlashScopeHelper.flash(request, new UpdateMessage(channel.getName(),
                !ChannelDetailsRequest.GLOBAL_ALL.equals(changes.getGlobal())));
        return json(GSON, response, ResultJson.successMessage(), new TypeToken<ResultJson<Object>>() { });
    }

    /**
     * Render the tabs of the channel pages
     * @param request the request
     * @return the tabs markup
     */
    protected String renderTabs(Request request) {
        return ViewHelper.getInstance().renderNavigationMenu(request, CHANNEL_NAV);
    }

    private static Long parseCid(String cid) {
        try {
            return Long.valueOf(cid);
        }
        catch (NumberFormatException e) {
            return null;
        }
    }

    private static String error(Response response, int status, String message) {
        return json(GSON, response, status, ResultJson.error(List.of(message)), new TypeToken<>() { });
    }
}
