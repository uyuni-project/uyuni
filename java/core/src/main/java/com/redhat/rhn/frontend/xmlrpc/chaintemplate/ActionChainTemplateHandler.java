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
package com.redhat.rhn.frontend.xmlrpc.chaintemplate;

import com.redhat.rhn.common.hibernate.LookupException;
import com.redhat.rhn.common.security.PermissionException;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.xmlrpc.BaseHandler;
import com.redhat.rhn.frontend.xmlrpc.EntityExistsFaultException;
import com.redhat.rhn.frontend.xmlrpc.EntityNotExistsFaultException;
import com.redhat.rhn.frontend.xmlrpc.InvalidArgsException;
import com.redhat.rhn.frontend.xmlrpc.InvalidParameterException;
import com.redhat.rhn.frontend.xmlrpc.PermissionCheckFailureException;
import com.redhat.rhn.frontend.xmlrpc.TaskomaticApiException;
import com.redhat.rhn.manager.EntityExistsException;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateManager;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateRunResult;
import com.redhat.rhn.manager.action.chaintemplate.StepPayloadMapper;

import com.suse.manager.api.ReadOnly;

import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import jakarta.persistence.OptimisticLockException;

/**
 * API handler for action chain templates.
 *
 * @apidoc.namespace actionchaintemplate
 * @apidoc.doc Provides methods to manage reusable action chain templates. A template is shared within the
 * organization. Running it creates and schedules a new action chain for its target systems; the template
 * itself is not changed by a run. Creating, changing, deleting and running a template requires access to
 * all its target systems, including the current members of its target groups.
 */
public class ActionChainTemplateHandler extends BaseHandler {

    private final ActionChainTemplateManager manager;

    /**
     * Default constructor.
     */
    public ActionChainTemplateHandler() {
        this(new ActionChainTemplateManager());
    }

    /**
     * @param managerIn the template manager
     */
    public ActionChainTemplateHandler(ActionChainTemplateManager managerIn) {
        manager = managerIn;
    }

    /**
     * List the action chain templates of the organization.
     *
     * @param loggedInUser the current user
     * @return the templates
     *
     * @apidoc.doc List the action chain templates of the organization.
     * @apidoc.param #session_key()
     * @apidoc.returntype
     *   #return_array_begin()
     *     $ActionChainTemplateSerializer
     *   #array_end()
     */
    @ReadOnly
    public List<ActionChainTemplate> listTemplates(User loggedInUser) {
        return manager.list(loggedInUser);
    }

    /**
     * Get an action chain template.
     *
     * @param loggedInUser the current user
     * @param templateId the template id
     * @return the template
     *
     * @apidoc.doc Get an action chain template.
     * @apidoc.param #session_key()
     * @apidoc.param #param("int", "templateId")
     * @apidoc.returntype $ActionChainTemplateSerializer
     */
    @ReadOnly
    public ActionChainTemplate getDetails(User loggedInUser, Integer templateId) {
        return translateErrors(() -> manager.lookup(loggedInUser, templateId));
    }

    /**
     * Create an action chain template.
     *
     * @param loggedInUser the current user
     * @param label the label
     * @param steps the steps
     * @param systemIds the target systems
     * @param groupIds the target system groups
     * @return the template id
     *
     * @apidoc.doc Create an action chain template.
     * @apidoc.param #session_key()
     * @apidoc.param #param_desc("string", "label", "unique in the organization, at most 200 characters")
     * @apidoc.param
     *   #array_begin("steps")
     *     #struct_begin("step, executed in the order of the array")
     *       #prop_desc("string", "type", "one of the following, with the listed additional keys:")
     *         #options()
     *           #item_desc("apply_states", "states (array of string), pillar (struct, optional),
     *             transactional_update (boolean, optional)")
     *           #item_desc("highstate", "no additional keys")
     *           #item_desc("script", "label, script, username, groupname (string), timeout (int, seconds),
     *             transactional_update (boolean, optional)")
     *           #item_desc("reboot", "no additional keys")
     *           #item_desc("packages", "mode (string, installed, removed or latest), packages (array of struct
     *             with name, arch, epoch (optional), version, release; for latest only name and arch
     *             (optional), the salt package is not supported)")
     *         #options_end()
     *     #struct_end()
     *   #array_end()
     * @apidoc.param #array_single_desc("int", "systemIds", "the target systems; they must be Salt minions")
     * @apidoc.param #array_single_desc("int", "groupIds", "the target system groups")
     * @apidoc.returntype #param_desc("int", "id", "the id of the new template")
     */
    public int create(User loggedInUser, String label, List<Map<String, Object>> steps, List<Integer> systemIds,
                      List<Integer> groupIds) {
        return translateErrors(() -> manager.create(loggedInUser, label, StepPayloadMapper.toPayloads(steps),
                toLongs(systemIds), toLongs(groupIds))).getId().intValue();
    }

    /**
     * Replace label, steps and targets of an action chain template.
     *
     * @param loggedInUser the current user
     * @param templateId the template id
     * @param version the version the change is based on
     * @param label the label
     * @param steps the steps
     * @param systemIds the target systems
     * @param groupIds the target system groups
     * @return 1 on success
     *
     * @apidoc.doc Replace label, steps and targets of an action chain template. Runs that were created
     * before are not changed. Fails if the template was changed since the given version was read.
     * @apidoc.param #session_key()
     * @apidoc.param #param("int", "templateId")
     * @apidoc.param #param_desc("int", "version", "the version returned by getDetails or listTemplates")
     * @apidoc.param #param_desc("string", "label", "unique in the organization, at most 200 characters")
     * @apidoc.param #array_single_desc("struct", "steps", "the steps, as described for create")
     * @apidoc.param #array_single_desc("int", "systemIds", "the target systems; they must be Salt minions")
     * @apidoc.param #array_single_desc("int", "groupIds", "the target system groups")
     * @apidoc.returntype #return_int_success()
     */
    public int update(User loggedInUser, Integer templateId, Integer version, String label,
                      List<Map<String, Object>> steps, List<Integer> systemIds, List<Integer> groupIds) {
        translateErrors(() -> {
            manager.update(loggedInUser, manager.lookup(loggedInUser, templateId), version, label,
                    StepPayloadMapper.toPayloads(steps), toLongs(systemIds), toLongs(groupIds));
            return null;
        });
        return 1;
    }

    /**
     * Delete an action chain template.
     *
     * @param loggedInUser the current user
     * @param templateId the template id
     * @param version the version the deletion is based on
     * @return 1 on success
     *
     * @apidoc.doc Delete an action chain template. Runs that were created before are kept.
     * @apidoc.param #session_key()
     * @apidoc.param #param("int", "templateId")
     * @apidoc.param #param_desc("int", "version", "the version returned by getDetails or listTemplates")
     * @apidoc.returntype #return_int_success()
     */
    public int delete(User loggedInUser, Integer templateId, Integer version) {
        translateErrors(() -> {
            manager.delete(loggedInUser, manager.lookup(loggedInUser, templateId), version);
            return null;
        });
        return 1;
    }

    /**
     * Run an action chain template on its target systems.
     *
     * @param loggedInUser the current user
     * @param templateId the template id
     * @param earliestOccurrence the earliest execution date
     * @return the run result
     *
     * @apidoc.doc Run an action chain template on its target systems: create a new action chain and schedule
     * it. Systems outside of their maintenance window at the given date are left out of the run and get an
     * entry in their history. If all systems are left out, no action chain is created. Fails if the template has
     * no target systems.
     * @apidoc.param #session_key()
     * @apidoc.param #param("int", "templateId")
     * @apidoc.param #param_desc("$date", "earliestOccurrence", "the earliest execution date")
     * @apidoc.returntype #struct_begin("run result")
     *   #prop_desc("int", "action_chain_id", "the id of the new action chain, absent if no chain was created")
     *   #prop_array("scheduled_system_ids", "int", "the systems the chain runs on")
     *   #prop_array_begin("skipped_systems")
     *     #struct_begin("skipped system")
     *       #prop("int", "id")
     *       #prop("string", "name")
     *       #prop_desc("string", "reason", "outside_maintenance_window or not_a_minion")
     *     #struct_end()
     *   #prop_array_end()
     * #struct_end()
     */
    public Map<String, Object> run(User loggedInUser, Integer templateId, Date earliestOccurrence) {
        return run(loggedInUser, templateId, earliestOccurrence, Optional.empty());
    }

    /**
     * Run an action chain template on the given systems instead of its targets.
     *
     * @param loggedInUser the current user
     * @param templateId the template id
     * @param earliestOccurrence the earliest execution date
     * @param systemIds the systems to run the template on
     * @return the run result
     *
     * @apidoc.doc Run an action chain template on the given systems instead of its target systems. Otherwise
     * like run.
     * @apidoc.param #session_key()
     * @apidoc.param #param("int", "templateId")
     * @apidoc.param #param_desc("$date", "earliestOccurrence", "the earliest execution date")
     * @apidoc.param #array_single_desc("int", "systemIds", "the systems; they must be Salt minions")
     * @apidoc.returntype #struct_begin("run result, as for run")
     * #struct_end()
     */
    public Map<String, Object> runOnSystems(User loggedInUser, Integer templateId, Date earliestOccurrence,
                                            List<Integer> systemIds) {
        return run(loggedInUser, templateId, earliestOccurrence, Optional.of(toLongs(systemIds)));
    }

    private Map<String, Object> run(User user, Integer templateId, Date earliest, Optional<Set<Long>> systemIds) {
        ActionChainTemplateRunResult result = translateErrors(() -> {
            try {
                return manager.run(user, manager.lookup(user, templateId), earliest, systemIds);
            }
            catch (com.redhat.rhn.taskomatic.TaskomaticApiException e) {
                throw new TaskomaticApiException(e.getMessage());
            }
        });
        Map<String, Object> response = new HashMap<>();
        result.chain().ifPresent(chain -> response.put("action_chain_id", chain.getId()));
        response.put("scheduled_system_ids", result.scheduledSystems().stream().map(s -> s.getId()).toList());
        response.put("skipped_systems", result.skippedSystems().stream().map(skipped -> Map.of(
                "id", skipped.server().getId(),
                "name", skipped.server().getName(),
                "reason", skipped.reason().name().toLowerCase(Locale.ROOT))).toList());
        return response;
    }

    private static Set<Long> toLongs(List<Integer> ids) {
        Set<Long> result = new HashSet<>();
        ids.forEach(id -> result.add(id.longValue()));
        return result;
    }

    private static <T> T translateErrors(Supplier<T> call) {
        try {
            return call.get();
        }
        catch (LookupException e) {
            throw new EntityNotExistsFaultException(e);
        }
        catch (EntityExistsException e) {
            throw new EntityExistsFaultException(e);
        }
        catch (PermissionException e) {
            throw new PermissionCheckFailureException(e.getMessage());
        }
        catch (OptimisticLockException e) {
            throw new InvalidParameterException(e.getMessage());
        }
        catch (IllegalArgumentException e) {
            throw new InvalidArgsException(e.getMessage());
        }
    }
}
