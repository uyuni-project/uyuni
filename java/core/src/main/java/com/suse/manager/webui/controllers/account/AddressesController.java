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

import static com.suse.manager.webui.utils.SparkApplicationHelper.withCsrfToken;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUser;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUserPreferences;
import static spark.Spark.get;

import com.redhat.rhn.domain.user.User;

import com.suse.manager.webui.utils.FlashScopeHelper;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.HashMap;
import java.util.Map;

import spark.ModelAndView;
import spark.Request;
import spark.Response;
import spark.template.jade.JadeTemplateEngine;

/**
 * Spark controller for the addresses page of the logged-in user
 */
public class AddressesController {

    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    /**
     * Initialize the routes of the addresses page
     * @param jade the template engine
     */
    public void initRoutes(JadeTemplateEngine jade) {
        get("/manager/account/addresses",
                withUserPreferences(withCsrfToken(withUser(this::show))), jade);
    }

    /**
     * Show the addresses page
     * @param request the request
     * @param response the response
     * @param user the logged-in user
     * @return the page
     */
    public ModelAndView show(Request request, Response response, User user) {
        Map<String, Object> data = new HashMap<>();
        data.put("address", GSON.toJson(new AddressesJson(user)));
        String flashMessage = FlashScopeHelper.flash(request);
        data.put("flashMessage", GSON.toJson(flashMessage));
        return new ModelAndView(data, "controllers/account/templates/addresses.jade");
    }
}
