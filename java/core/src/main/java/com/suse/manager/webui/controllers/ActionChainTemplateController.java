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

import static com.suse.manager.webui.utils.SparkApplicationHelper.badRequest;
import static com.suse.manager.webui.utils.SparkApplicationHelper.forbidden;
import static com.suse.manager.webui.utils.SparkApplicationHelper.internalServerError;
import static com.suse.manager.webui.utils.SparkApplicationHelper.json;
import static com.suse.manager.webui.utils.SparkApplicationHelper.notFound;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withCsrfToken;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUser;
import static com.suse.manager.webui.utils.SparkApplicationHelper.withUserPreferences;
import static spark.Spark.get;
import static spark.Spark.post;

import com.redhat.rhn.common.hibernate.LookupException;
import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.common.security.PermissionException;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplateTarget;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerGroup;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.EntityExistsException;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateManager;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateRunResult;
import com.redhat.rhn.manager.action.chaintemplate.StepPayloadMapper;
import com.redhat.rhn.manager.action.chaintemplate.StepPayloads;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import com.suse.manager.webui.utils.gson.ResultJson;
import com.suse.utils.Json;

import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import jakarta.persistence.OptimisticLockException;
import spark.ModelAndView;
import spark.Request;
import spark.Response;
import spark.template.jade.JadeTemplateEngine;

/**
 * Web UI controller for action chain templates.
 */
public class ActionChainTemplateController {

    private static final String API_BASE = "/manager/api/schedule/action-chain-templates";

    private static final ActionChainTemplateManager MANAGER = new ActionChainTemplateManager();

    private ActionChainTemplateController() {
    }

    /**
     * A template as shown in the web UI.
     * @param id the id
     * @param label the label
     * @param version the version for optimistic locking
     * @param steps the steps, in the format of {@link StepPayloadMapper}
     * @param systemIds the target systems
     * @param groupIds the target system groups
     * @param modified the last modification time as ISO 8601 instant, null if not loaded yet
     * @param modifiedBy the login of the last user who changed it, null if unknown
     */
    public record TemplateJson(long id, String label, long version, List<Map<String, Object>> steps,
                               List<Long> systemIds, List<Long> groupIds, String modified, String modifiedBy) {
    }

    /**
     * A request to create or update a template.
     * @param id the id, null to create a template
     * @param version the version the change is based on, null to create a template
     * @param label the label
     * @param steps the steps, in the format of {@link StepPayloadMapper}
     * @param systemIds the target systems
     * @param groupIds the target system groups
     */
    public record SaveRequest(Long id, Long version, String label, List<Map<String, Object>> steps,
                              List<Long> systemIds, List<Long> groupIds) {

        /**
         * Validating constructor: an update needs the version, missing lists are empty.
         */
        public SaveRequest {
            if (id != null && version == null) {
                throw new IllegalArgumentException("The version is required to update a template");
            }
            steps = steps == null ? List.of() : steps;
            systemIds = systemIds == null ? List.of() : systemIds;
            groupIds = groupIds == null ? List.of() : groupIds;
        }
    }

    /**
     * A request to delete a template.
     * @param version the version the deletion is based on
     */
    public record DeleteRequest(Long version) {
    }

    /**
     * A request to run a template.
     * @param earliest the earliest execution date as ISO instant
     */
    public record RunRequest(String earliest) {
    }

    /**
     * A system or group to choose as target.
     * @param id the id
     * @param name the name
     */
    public record TargetOption(long id, String name) {
    }

    /**
     * Invoked from Router. Initialize routes for the action chain template views.
     * @param jade the Jade engine to use to render the pages
     */
    public static void initRoutes(JadeTemplateEngine jade) {
        get("/manager/schedule/action-chain-templates",
                withUserPreferences(withCsrfToken(withUser(ActionChainTemplateController::page))), jade);
        get(API_BASE, withUser(ActionChainTemplateController::list));
        get(API_BASE + "/targets", withUser(ActionChainTemplateController::targets));
        post(API_BASE + "/save", withUser(ActionChainTemplateController::save));
        post(API_BASE + "/:id/delete", withUser(ActionChainTemplateController::delete));
        post(API_BASE + "/:id/run", withUser(ActionChainTemplateController::run));
    }

    /**
     * Render the action chain templates page.
     * @param request the request
     * @param response the response
     * @param user the user
     * @return the page
     */
    public static ModelAndView page(Request request, Response response, User user) {
        return new ModelAndView(new HashMap<String, Object>(), "templates/schedule/action-chain-templates.jade");
    }

    /**
     * List the templates of the user's organization.
     * @param request the request
     * @param response the response
     * @param user the user
     * @return the templates as JSON
     */
    public static String list(Request request, Response response, User user) {
        List<TemplateJson> templates = MANAGER.list(user).stream()
                .map(ActionChainTemplateController::toJson)
                .toList();
        return json(Json.GSON, response, ResultJson.success(templates), new TypeToken<>() { });
    }

    /**
     * List the minions and system groups the user can choose as targets.
     * @param request the request
     * @param response the response
     * @param user the user
     * @return the systems and groups as JSON
     */
    public static String targets(Request request, Response response, User user) {
        Map<String, List<TargetOption>> targets = Map.of(
                "systems", MANAGER.listTargetSystems(user).stream()
                        .map(minion -> new TargetOption(minion.getId(), minion.getName()))
                        .sorted(Comparator.comparing(TargetOption::name))
                        .toList(),
                "groups", MANAGER.listTargetGroups(user).stream()
                        .map(group -> new TargetOption(group.getId(), group.getName()))
                        .sorted(Comparator.comparing(TargetOption::name))
                        .toList());
        return json(Json.GSON, response, ResultJson.success(targets), new TypeToken<>() { });
    }

    /**
     * Create or update a template.
     * @param request the request with a {@link SaveRequest} body
     * @param response the response
     * @param user the user
     * @return the saved template as JSON
     */
    public static String save(Request request, Response response, User user) {
        return handleErrors(response, () -> {
            SaveRequest save = Json.GSON.fromJson(request.body(), SaveRequest.class);
            if (save == null) {
                throw new IllegalArgumentException("The template is missing");
            }
            ActionChainTemplate template;
            if (save.id() == null) {
                template = MANAGER.create(user, save.label(), StepPayloadMapper.toPayloads(save.steps()),
                        new HashSet<>(save.systemIds()), new HashSet<>(save.groupIds()));
            }
            else {
                template = MANAGER.lookup(user, save.id());
                MANAGER.update(user, template, save.version(), save.label(),
                        StepPayloadMapper.toPayloads(save.steps()), new HashSet<>(save.systemIds()),
                        new HashSet<>(save.groupIds()));
            }
            return json(Json.GSON, response, ResultJson.success(toJson(template)), new TypeToken<>() { });
        });
    }

    /**
     * Delete a template.
     * @param request the request with a {@link DeleteRequest} body
     * @param response the response
     * @param user the user
     * @return the result as JSON
     */
    public static String delete(Request request, Response response, User user) {
        return handleErrors(response, () -> {
            DeleteRequest delete = Json.GSON.fromJson(request.body(), DeleteRequest.class);
            if (delete == null || delete.version() == null) {
                throw new IllegalArgumentException("The version is required to delete a template");
            }
            MANAGER.delete(user, MANAGER.lookup(user, Long.parseLong(request.params("id"))), delete.version());
            return json(Json.GSON, response, ResultJson.success(), new TypeToken<>() { });
        });
    }

    /**
     * Run a template on its targets.
     * @param request the request with a {@link RunRequest} body
     * @param response the response
     * @param user the user
     * @return the run result as JSON
     */
    public static String run(Request request, Response response, User user) {
        return handleErrors(response, () -> {
            RunRequest run = Json.GSON.fromJson(request.body(), RunRequest.class);
            if (run == null || run.earliest() == null) {
                throw new IllegalArgumentException("The earliest execution date is required");
            }
            Date earliest = Date.from(Instant.parse(run.earliest()));
            ActionChainTemplateRunResult result;
            try {
                result = MANAGER.run(user, MANAGER.lookup(user, Long.parseLong(request.params("id"))), earliest,
                        Optional.empty());
            }
            catch (TaskomaticApiException e) {
                return internalServerError(response,
                        LocalizationService.getInstance().getMessage("taskscheduler.down"));
            }
            Map<String, Object> data = new HashMap<>();
            result.chain().ifPresent(chain -> data.put("actionChainId", chain.getId()));
            data.put("scheduledSystems", result.scheduledSystems().size());
            data.put("skippedSystems", result.skippedSystems().stream()
                    .map(skipped -> Map.of(
                            "id", skipped.server().getId(),
                            "name", skipped.server().getName(),
                            "reason", skipped.reason().name().toLowerCase(Locale.ROOT)))
                    .toList());
            return json(Json.GSON, response, ResultJson.success(data), new TypeToken<>() { });
        });
    }

    private static TemplateJson toJson(ActionChainTemplate template) {
        return new TemplateJson(template.getId(), template.getLabel(), template.getVersion(),
                template.getSteps().stream().map(step -> StepPayloadMapper.toMap(StepPayloads.fromStep(step)))
                        .toList(),
                template.getTargets().stream().map(ActionChainTemplateTarget::getServer).filter(Objects::nonNull)
                        .map(Server::getId).sorted().toList(),
                template.getTargets().stream().map(ActionChainTemplateTarget::getGroup).filter(Objects::nonNull)
                        .map(ServerGroup::getId).sorted().toList(),
                template.getModified() == null ? null : template.getModified().toInstant().toString(),
                template.getModifiedBy() == null ? null : template.getModifiedBy().getLogin());
    }

    /**
     * Turn the exceptions of the template manager into error responses. Error responses are not committed,
     * so nothing of a failed operation is stored.
     */
    private static String handleErrors(Response response, Supplier<String> call) {
        LocalizationService ls = LocalizationService.getInstance();
        try {
            return call.get();
        }
        catch (LookupException e) {
            return notFound(response, ls.getMessage("actionchaintemplate.error.notfound"));
        }
        catch (PermissionException e) {
            return forbidden(response, e.getMessage());
        }
        catch (EntityExistsException e) {
            return badRequest(response, ls.getMessage("actionchaintemplate.error.labelexists"));
        }
        catch (OptimisticLockException e) {
            return badRequest(response, ls.getMessage("actionchaintemplate.error.changed"));
        }
        catch (IllegalArgumentException | JsonParseException | DateTimeParseException e) {
            return badRequest(response, e.getMessage());
        }
    }
}
