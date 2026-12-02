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
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUser;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUserPreferences;
import static spark.Spark.get;
import static spark.Spark.post;

import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.domain.user.User;

import com.suse.manager.webui.utils.FlashScopeHelper;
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
 * Spark controller for the edit address page of the logged-in user
 */
public class EditAddressController {

    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private final EditAddressService service;

    /**
     * Constructor
     * @param serviceIn the edit address service
     */
    public EditAddressController(EditAddressService serviceIn) {
        service = serviceIn;
    }

    /**
     * Initialize the routes of the edit address page
     * @param jade the template engine
     */
    public void initRoutes(JadeTemplateEngine jade) {
        get("/manager/account/edit-address",
                withUserPreferences(withCsrfToken(withUser(this::show))), jade);
        post("/manager/api/account/edit-address", withUser(this::update));
    }

    /**
     * Show the edit address page
     * @param request the request
     * @param response the response
     * @param user the logged-in user
     * @return the page
     */
    public ModelAndView show(Request request, Response response, User user) {
        Map<String, Object> data = new HashMap<>();
        data.put("address", GSON.toJson(service.getAddress(user)));
        return new ModelAndView(data, "controllers/account/templates/edit-address.jade");
    }

    /**
     * Update the address of the logged-in user
     * @param request the request, the body is an {@link EditAddressRequest}
     * @param response the response
     * @param user the logged-in user
     * @return the success message or the error messages
     */
    public String update(Request request, Response response, User user) {
        EditAddressRequest changes;
        try {
            changes = GSON.fromJson(request.body(), EditAddressRequest.class);
        }
        catch (JsonParseException e) {
            changes = null;
        }
        if (changes == null) {
            return badRequest(response, List.of("Invalid request body"));
        }

        List<String> errors = service.update(user, changes);
        if (!errors.isEmpty()) {
            return badRequest(response, errors);
        }
        String message = LocalizationService.getInstance().getMessage("message.addressChanged");
        FlashScopeHelper.flash(request, message);
        return json(GSON, response, ResultJson.successMessage(message),
                new TypeToken<ResultJson<Object>>() { });
    }

    private static String badRequest(Response response, List<String> messages) {
        return json(GSON, response, HttpStatus.SC_BAD_REQUEST, ResultJson.error(messages), new TypeToken<>() { });
    }
}
