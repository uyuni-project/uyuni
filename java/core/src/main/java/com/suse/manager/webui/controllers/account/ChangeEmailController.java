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

import static com.suse.manager.webui.utils.SparkApplicationHelper.json;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withCsrfToken;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withOrgAdmin;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUser;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUserPreferences;
import static spark.Spark.get;
import static spark.Spark.halt;
import static spark.Spark.post;

import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.user.UserManager;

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
 * Spark controller for the change email pages of the logged-in user and of any user (for org admins)
 */
public class ChangeEmailController {

    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    private static final String USER_NAV = "/WEB-INF/nav/user_detail.xml";

    private final ChangeEmailService service;

    /**
     * Constructor
     * @param serviceIn the change email service
     */
    public ChangeEmailController(ChangeEmailService serviceIn) {
        service = serviceIn;
    }

    /**
     * Initialize the routes of the change email pages
     * @param jade the template engine
     */
    public void initRoutes(JadeTemplateEngine jade) {
        get("/manager/account/change-email",
                withUserPreferences(withCsrfToken(withUser(this::showAccount))), jade);
        post("/manager/api/account/change-email", withUser(this::updateAccount));
        get("/manager/users/change-email",
                withUserPreferences(withCsrfToken(withOrgAdmin(this::showUser))), jade);
        post("/manager/api/users/change-email", withOrgAdmin(this::updateUser));
    }

    /**
     * Show the change email page of the logged-in user
     * @param request the request
     * @param response the response
     * @param user the logged-in user
     * @return the page
     */
    public ModelAndView showAccount(Request request, Response response, User user) {
        Map<String, Object> data = new HashMap<>();
        data.put("details", GSON.toJson(service.getDetails(user)));
        return new ModelAndView(data, "controllers/account/templates/change-email.jade");
    }

    /**
     * Show the change email page of a user selected by an org admin
     * @param request the request, the user id is the query parameter "uid"
     * @param response the response
     * @param user the logged-in org admin
     * @return the page
     */
    public ModelAndView showUser(Request request, Response response, User user) {
        User target = UserManager.lookupUser(user, parseUid(request.queryParams("uid")));
        if (target == null) {
            throw halt(HttpStatus.SC_NOT_FOUND);
        }

        Map<String, Object> data = new HashMap<>();
        data.put("uid", target.getId());
        data.put("login", target.getLogin());
        data.put("disabled", target.isDisabled());
        data.put("tabs", renderTabs(request));
        data.put("details", GSON.toJson(service.getDetails(target)));
        return new ModelAndView(data, "controllers/account/templates/users-change-email.jade");
    }

    /**
     * Update the email of the logged-in user
     * @param request the request, the body is a {@link ChangeEmailRequest}
     * @param response the response
     * @param user the logged-in user
     * @return the success message or the error messages
     */
    public String updateAccount(Request request, Response response, User user) {
        ChangeEmailRequest changes = parseBody(request);
        if (changes == null) {
            return badRequest(response, List.of("Invalid request body"));
        }
        return update(response, user, changes);
    }

    /**
     * Update the email of a user selected by an org admin
     * @param request the request, the body is a {@link ChangeEmailRequest} with the user id
     * @param response the response
     * @param user the logged-in org admin
     * @return the success message or the error messages
     */
    public String updateUser(Request request, Response response, User user) {
        ChangeEmailRequest changes = parseBody(request);
        if (changes == null || changes.getUid() == null) {
            return badRequest(response, List.of("Invalid request body"));
        }
        User target = UserManager.lookupUser(user, changes.getUid());
        if (target == null) {
            return json(GSON, response, HttpStatus.SC_NOT_FOUND, ResultJson.error(List.of("User not found")),
                    new TypeToken<>() { });
        }
        return update(response, target, changes);
    }

    /**
     * Render the tabs of the user administration pages
     * @param request the request
     * @return the tabs markup
     */
    protected String renderTabs(Request request) {
        return ViewHelper.getInstance().renderNavigationMenu(request, USER_NAV);
    }

    private String update(Response response, User target, ChangeEmailRequest changes) {
        List<String> errors = service.update(target, changes.getEmail());
        if (!errors.isEmpty()) {
            return badRequest(response, errors);
        }
        String message = LocalizationService.getInstance().getMessage("email.verified");
        return json(GSON, response, ResultJson.successMessage(message), new TypeToken<ResultJson<Object>>() { });
    }

    private static ChangeEmailRequest parseBody(Request request) {
        try {
            return GSON.fromJson(request.body(), ChangeEmailRequest.class);
        }
        catch (JsonParseException e) {
            return null;
        }
    }

    private static Long parseUid(String uid) {
        try {
            return Long.valueOf(uid);
        }
        catch (NumberFormatException e) {
            return null;
        }
    }

    private static String badRequest(Response response, List<String> messages) {
        return json(GSON, response, HttpStatus.SC_BAD_REQUEST, ResultJson.error(messages), new TypeToken<>() { });
    }
}
