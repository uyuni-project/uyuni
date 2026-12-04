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
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUserPreferences;
import static spark.Spark.get;
import static spark.Spark.halt;
import static spark.Spark.post;

import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.user.UserManager;

import com.suse.manager.webui.controllers.ECMAScriptDateAdapter;
import com.suse.manager.webui.utils.FlashScopeHelper;
import com.suse.manager.webui.utils.ViewHelper;
import com.suse.manager.webui.utils.gson.ResultJson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import org.apache.http.HttpStatus;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import spark.ModelAndView;
import spark.Request;
import spark.Response;
import spark.template.jade.JadeTemplateEngine;

/**
 * Spark controller for the details tab of the user administration pages
 */
public class UserDetailsAdminController {

    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(Date.class, new ECMAScriptDateAdapter())
            .serializeNulls()
            .create();
    private static final String USER_NAV = "/WEB-INF/nav/user_detail.xml";
    private static final String ACCOUNT_URL = "/rhn/manager/account/user-details";

    /**
     * The result of an update
     * @param details the updated details
     * @param redirectUrl the page to go to, null to stay on the page
     */
    public record UpdateResult(UserDetailsAdminJson details, String redirectUrl) { }

    private final UserDetailsAdminService service;

    /**
     * Constructor
     * @param serviceIn the user details service
     */
    public UserDetailsAdminController(UserDetailsAdminService serviceIn) {
        service = serviceIn;
    }

    /**
     * Initialize the routes of the user details tab
     * @param jade the template engine
     */
    public void initRoutes(JadeTemplateEngine jade) {
        get("/manager/users/user-details",
                withUserPreferences(withCsrfToken(withOrgAdmin(this::show))), jade);
        post("/manager/api/users/user-details", withOrgAdmin(this::update));
    }

    /**
     * Show the details of a user selected by an org admin
     * @param request the request, the user id is the query parameter "uid"
     * @param response the response
     * @param user the logged-in org admin
     * @return the page
     */
    public ModelAndView show(Request request, Response response, User user) {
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
        // The error of a failed deletion, deactivation or reactivation of the user
        String flashMessage = FlashScopeHelper.flash(request);
        data.put("flashMessage", GSON.toJson(flashMessage));
        return new ModelAndView(data, "controllers/account/templates/users-user-details.jade");
    }

    /**
     * Update the details and roles of a user selected by an org admin
     * @param request the request, the body is a {@link UserDetailsAdminRequest}
     * @param response the response
     * @param user the logged-in org admin
     * @return the updated details or the error messages
     */
    public String update(Request request, Response response, User user) {
        UserDetailsAdminRequest changes;
        try {
            changes = GSON.fromJson(request.body(), UserDetailsAdminRequest.class);
        }
        catch (JsonParseException e) {
            changes = null;
        }
        if (changes == null || changes.getUid() == null) {
            return error(response, HttpStatus.SC_BAD_REQUEST, "Invalid request body");
        }
        User target = UserManager.lookupUser(user, changes.getUid());
        if (target == null) {
            return error(response, HttpStatus.SC_NOT_FOUND, "User not found");
        }

        List<String> errors = service.update(user, target, changes);
        if (!errors.isEmpty()) {
            return json(GSON, response, HttpStatus.SC_BAD_REQUEST, ResultJson.error(errors), new TypeToken<>() { });
        }

        // An org admin who removed their own org admin role cannot see this page anymore
        boolean lostAccess = user.equals(target) && !target.hasRole(RoleFactory.ORG_ADMIN);
        UpdateResult result = new UpdateResult(service.getDetails(target), lostAccess ? ACCOUNT_URL : null);
        String message = LocalizationService.getInstance().getMessage("message.userInfoUpdated");
        return json(GSON, response, ResultJson.success(result, message), new TypeToken<ResultJson<UpdateResult>>() { });
    }

    /**
     * Render the tabs of the user administration pages
     * @param request the request
     * @return the tabs markup
     */
    protected String renderTabs(Request request) {
        return ViewHelper.getInstance().renderNavigationMenu(request, USER_NAV);
    }

    private static String error(Response response, int status, String message) {
        return json(GSON, response, status, ResultJson.error(List.of(message)), new TypeToken<>() { });
    }

    private static Long parseUid(String uid) {
        try {
            return Long.valueOf(uid);
        }
        catch (NumberFormatException e) {
            return null;
        }
    }
}
