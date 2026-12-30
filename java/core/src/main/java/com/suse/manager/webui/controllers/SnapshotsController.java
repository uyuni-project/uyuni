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
package com.suse.manager.webui.controllers;

import static com.suse.manager.reactor.messaging.ApplyStatesEventMessage.SNAPSHOTS_CREATE;
import static com.suse.manager.reactor.messaging.ApplyStatesEventMessage.SNAPSHOTS_DELETE;
import static com.suse.manager.webui.utils.SparkApplicationHelper.badRequest;
import static com.suse.manager.webui.utils.SparkApplicationHelper.forbidden;
import static com.suse.manager.webui.utils.SparkApplicationHelper.internalServerError;
import static com.suse.manager.webui.utils.SparkApplicationHelper.json;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withCsrfToken;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withDocsLocale;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUserAndServer;
import static spark.Spark.get;
import static spark.Spark.halt;
import static spark.Spark.post;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.common.security.acl.Access;
import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.action.ActionManager;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import com.suse.manager.maintenance.NotInMaintenanceModeException;
import com.suse.manager.webui.utils.RouteWithUserAndServer;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import spark.ModelAndView;
import spark.Request;
import spark.Response;
import spark.template.jade.JadeTemplateEngine;

/**
 * Controller for the Btrfs Snapshots page under Software.
 */
public class SnapshotsController {

    private static final Logger LOG = LogManager.getLogger(SnapshotsController.class);
    private static final LocalizationService LOCAL = LocalizationService.getInstance();
    private static final String SNAPSHOTS_PATH = "/manager/systems/details/snapshots";

    private SnapshotsController() { }

    /**
     * Invoked from Router. Initialize routes for the Snapshots view.
     *
     * @param jade the template engine
     */
    public static void initRoutes(JadeTemplateEngine jade) {
        get(SNAPSHOTS_PATH,
                withCsrfToken(withDocsLocale(withUserAndServer(SnapshotsController::snapshots))),
                jade);
        // AuthFilterSpark validates the CSRF token before these POST handlers run.
        post(SNAPSHOTS_PATH + "/create/:sid",
                withUserAndServer((RouteWithUserAndServer) (request, response, user, server) ->
                        schedule(request, response, user, server, SNAPSHOTS_CREATE)));
        post(SNAPSHOTS_PATH + "/delete/:sid",
                withUserAndServer((RouteWithUserAndServer) (request, response, user, server) ->
                        schedule(request, response, user, server, SNAPSHOTS_DELETE)));
    }

    /**
     * Handler for the Btrfs snapshots page.
     *
     * @param request  the request object
     * @param response the response object
     * @param user     the current user
     * @param server   the server
     * @return the ModelAndView to render
     */
    public static ModelAndView snapshots(Request request, Response response, User user, Server server) {
        if (!supportsSnapshots(server)) {
            throw halt(404);
        }
        Map<String, Object> model = new HashMap<>();
        model.put("canManageSnapshots", canManageSnapshots(user));
        return new ModelAndView(model, "templates/minion/snapshots.jade");
    }

    private static boolean canManageSnapshots(User user) {
        return user != null &&
                new Access().aclAuthorizedFor(Map.of("user", user), new String[]{"systems.snapshots", "W"});
    }

    private static boolean supportsSnapshots(Server server) {
        return server.asMinionServer().map(MinionServer::supportsBtrfsSnapshots).orElse(false);
    }

    private static String schedule(Request request, Response response, User user, Server server, String state) {
        if (!canManageSnapshots(user)) {
            return forbidden(response);
        }
        if (!supportsSnapshots(server)) {
            return badRequest(response, "This system does not support Btrfs snapshots.");
        }

        Map<String, Object> pillar;
        String actionName;
        try {
            JsonElement body = JsonParser.parseString(request.body());
            if (SNAPSHOTS_CREATE.equals(state)) {
                pillar = Map.of("snapshot_description", parseDescription(body));
                actionName = LOCAL.getMessage("snapshots.btrfs.create_action");
            }
            else {
                long number = parseNumber(body);
                pillar = Map.of("snapshot_number", number);
                actionName = LOCAL.getMessage("snapshots.btrfs.delete_action", Long.toString(number));
            }
        }
        catch (JsonParseException | ArithmeticException | IllegalArgumentException | IllegalStateException e) {
            return badRequest(response, "Invalid snapshot request.");
        }

        try {
            Action action = ActionManager.scheduleApplyStates(user, List.of(server.getId()), List.of(state),
                    Optional.of(pillar), new Date(), Optional.empty(), false);
            action.setName(actionName);
            new TaskomaticApi().scheduleActionExecution(action);
            return json(response, Map.of("actionId", action.getId()), new TypeToken<Map<String, Long>>() { });
        }
        catch (NotInMaintenanceModeException e) {
            HibernateFactory.rollbackTransaction();
            return badRequest(response, e.getMessage());
        }
        catch (TaskomaticApiException e) {
            LOG.error("Could not schedule {} on system {}", state, server.getId(), e);
            HibernateFactory.rollbackTransaction();
            return internalServerError(response, "Unable to schedule the snapshot action.");
        }
    }

    static String parseDescription(JsonElement body) {
        JsonElement field = body.getAsJsonObject().get("description");
        if (field == null) {
            return "";
        }
        if (!field.isJsonPrimitive() || !field.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException();
        }
        String description = field.getAsString();
        if (description.length() > 255 || description.indexOf(0) >= 0) {
            throw new IllegalArgumentException();
        }
        return description.trim();
    }

    static long parseNumber(JsonElement body) {
        JsonElement field = body.getAsJsonObject().get("number");
        if (field == null || !field.isJsonPrimitive() || !field.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException();
        }
        long number = field.getAsBigDecimal().longValueExact();
        if (number <= 0 || number > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException();
        }
        return number;
    }
}
