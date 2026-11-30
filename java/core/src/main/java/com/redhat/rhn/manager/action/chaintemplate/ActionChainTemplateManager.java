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
package com.redhat.rhn.manager.action.chaintemplate;

import com.redhat.rhn.common.hibernate.LookupException;
import com.redhat.rhn.common.localization.LocalizationService;
import com.redhat.rhn.common.security.PermissionException;
import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.action.ActionChainFactory;
import com.redhat.rhn.domain.action.ActionFactory;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplateFactory;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplateTarget;
import com.redhat.rhn.domain.server.ManagedServerGroup;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactory;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ServerGroupFactory;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.struts.ActionChainHelper;
import com.redhat.rhn.manager.EntityExistsException;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateRunResult.SkipReason;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateRunResult.SkippedSystem;
import com.redhat.rhn.manager.system.SystemManager;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import com.suse.manager.maintenance.MaintenanceManager;
import com.suse.manager.model.maintenance.MaintenanceSchedule;
import com.suse.manager.utils.MinionServerUtils;

import org.apache.commons.lang3.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import jakarta.persistence.OptimisticLockException;

/**
 * Business logic for action chain templates.
 */
public class ActionChainTemplateManager {

    /** Maximum template label length; leaves room in the chain label for the run timestamp. */
    public static final int MAX_LABEL_LENGTH = 200;

    private static final DateTimeFormatter LABEL_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final MaintenanceManager maintenanceManager;

    /**
     * Default constructor.
     */
    public ActionChainTemplateManager() {
        this(new MaintenanceManager());
    }

    /**
     * @param maintenanceManagerIn the maintenance manager
     */
    public ActionChainTemplateManager(MaintenanceManager maintenanceManagerIn) {
        maintenanceManager = maintenanceManagerIn;
    }

    /**
     * Look up a template of the user's organization.
     * @param user the user
     * @param id the template id
     * @return the template
     * @throws LookupException if the template does not exist in the user's organization
     */
    public ActionChainTemplate lookup(User user, long id) {
        return ActionChainTemplateFactory.lookupById(user.getOrg(), id)
                .orElseThrow(() -> new LookupException("No action chain template with id " + id));
    }

    /**
     * @param user the user
     * @return all templates of the user's organization, ordered by label
     */
    public List<ActionChainTemplate> list(User user) {
        return ActionChainTemplateFactory.listByOrg(user.getOrg());
    }

    /**
     * @param user the user
     * @return the minions the user can choose as targets of a template
     */
    public List<MinionServer> listTargetSystems(User user) {
        return MinionServerFactory.lookupVisibleToUser(user).toList();
    }

    /**
     * @param user the user
     * @return the system groups the user can choose as targets of a template
     */
    public List<ManagedServerGroup> listTargetGroups(User user) {
        return ServerGroupFactory.listManagedGroups(user.getOrg());
    }

    /**
     * Create a template in the user's organization.
     * @param user the user creating the template
     * @param label the label, unique in the organization
     * @param steps the steps in execution order
     * @param serverIds ids of target systems; they must be minions
     * @param groupIds ids of target system groups
     * @return the new template
     * @throws PermissionException if the user cannot access all target systems
     * @throws IllegalArgumentException if a value is invalid
     * @throws EntityExistsException if the label is already used
     */
    public ActionChainTemplate create(User user, String label, List<StepPayload> steps, Set<Long> serverIds,
                                      Set<Long> groupIds) {
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), validateLabel(user, label, null),
                user);
        setStepsAndTargets(user, template, steps, serverIds, groupIds);
        ActionChainTemplateFactory.save(template);
        ActionChainTemplateFactory.flush();
        return template;
    }

    /**
     * Replace label, steps and targets of a template. Runs created before are not affected.
     * @param user the user changing the template
     * @param template the template
     * @param expectedVersion the version of the template the user's change is based on
     * @param label the label, unique in the organization
     * @param steps the steps in execution order
     * @param serverIds ids of target systems; they must be minions
     * @param groupIds ids of target system groups
     * @throws OptimisticLockException if the template was changed in the meantime
     * @throws PermissionException if the user cannot access all current or new target systems
     * @throws IllegalArgumentException if a value is invalid
     * @throws EntityExistsException if the label is used by another template
     */
    public void update(User user, ActionChainTemplate template, long expectedVersion, String label,
                       List<StepPayload> steps, Set<Long> serverIds, Set<Long> groupIds) {
        checkCanChange(user, template, expectedVersion);
        template.setLabel(validateLabel(user, label, template));
        template.setModifiedBy(user);
        setStepsAndTargets(user, template, steps, serverIds, groupIds);
        ActionChainTemplateFactory.flush();
    }

    /**
     * Delete a template. Runs created before are kept.
     * @param user the user deleting the template
     * @param template the template
     * @param expectedVersion the version of the template the user's change is based on
     * @throws OptimisticLockException if the template was changed in the meantime
     * @throws PermissionException if the user cannot access all target systems
     */
    public void delete(User user, ActionChainTemplate template, long expectedVersion) {
        checkCanChange(user, template, expectedVersion);
        ActionChainTemplateFactory.delete(template);
    }

    private static void checkOrg(User user, ActionChainTemplate template) {
        if (!template.getOrg().equals(user.getOrg())) {
            throw new PermissionException("The action chain template belongs to another organization");
        }
    }

    private static void checkCanChange(User user, ActionChainTemplate template, long expectedVersion) {
        checkOrg(user, template);
        if (template.getVersion() != expectedVersion) {
            throw new OptimisticLockException("The action chain template was changed by another user");
        }
        checkAccess(user, resolveTemplateTargets(template, new ArrayList<>()).keySet());
    }

    private static String validateLabel(User user, String label, ActionChainTemplate template) {
        String trimmed = StringUtils.trimToEmpty(label);
        if (trimmed.isEmpty() || trimmed.length() > MAX_LABEL_LENGTH) {
            throw new IllegalArgumentException("The label must have 1 to " + MAX_LABEL_LENGTH + " characters");
        }
        ActionChainTemplateFactory.lookupByLabel(user.getOrg(), trimmed)
                .filter(existing -> !existing.equals(template))
                .ifPresent(existing -> {
                    throw new EntityExistsException(existing);
                });
        return trimmed;
    }

    private static void setStepsAndTargets(User user, ActionChainTemplate template, List<StepPayload> steps,
                                           Set<Long> serverIds, Set<Long> groupIds) {
        steps.forEach(StepPayload::validateReferences);
        Set<ActionChainTemplateTarget> targets = new HashSet<>();
        lookupOverrideTargets(user, serverIds).values()
                .forEach(server -> targets.add(ActionChainTemplateTarget.forServer(server)));
        for (Long groupId : groupIds) {
            ManagedServerGroup group = ServerGroupFactory.lookupByIdAndOrg(groupId, user.getOrg());
            if (group == null) {
                throw new IllegalArgumentException("No system group with id " + groupId);
            }
            targets.add(ActionChainTemplateTarget.forGroup(group));
        }
        template.replaceSteps(steps.stream().map(StepPayloads::toStep).toList());
        template.replaceTargets(targets);
        checkAccess(user, resolveTemplateTargets(template, new ArrayList<>()).keySet());
    }

    /**
     * Run a template: create a new action chain with the steps of the template for all target systems and
     * schedule it. Nothing is created if any check fails. Systems outside of their maintenance window are
     * left out of the run completely and get a history entry; if all systems are left out, no chain is
     * created.
     *
     * @param user the user running the template, who becomes the scheduler of all actions
     * @param template the template
     * @param earliest the earliest execution date
     * @param targetOverride system ids to use instead of the targets of the template
     * @return the result with the created chain and the skipped systems
     * @throws PermissionException if the user cannot access all target systems
     * @throws IllegalArgumentException if the template has no steps, no target systems, or an explicit target
     *         is not a minion
     * @throws TaskomaticApiException if the chain could not be scheduled; the caller must roll back
     */
    public ActionChainTemplateRunResult run(User user, ActionChainTemplate template, Date earliest,
                                            Optional<Set<Long>> targetOverride) throws TaskomaticApiException {
        checkOrg(user, template);
        List<StepPayload> steps = template.getSteps().stream().map(StepPayloads::fromStep).toList();
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("The action chain template has no steps");
        }

        List<SkippedSystem> skipped = new ArrayList<>();
        Map<Long, Server> targets = targetOverride
                .map(ids -> lookupOverrideTargets(user, ids))
                .orElseGet(() -> resolveTemplateTargets(template, skipped));
        if (targets.isEmpty() && skipped.isEmpty()) {
            throw new IllegalArgumentException("The action chain template has no target systems");
        }
        checkAccess(user, targets.keySet());
        skipSystemsOutsideMaintenanceWindow(template, steps.get(0), targets, earliest, skipped);

        List<Server> scheduled = List.copyOf(targets.values());
        if (scheduled.isEmpty()) {
            return new ActionChainTemplateRunResult(Optional.empty(), scheduled, skipped);
        }

        ActionChain chain = ActionChainFactory.createActionChain(chainLabel(template), user);
        chain.setDispatched(true);
        chain.setTemplate(template);
        List<Long> serverIds = List.copyOf(targets.keySet());
        for (StepPayload step : steps) {
            step.schedule(user, serverIds, earliest, chain);
        }
        ActionChainFactory.schedule(chain, earliest);
        return new ActionChainTemplateRunResult(Optional.of(chain), scheduled, skipped);
    }

    private static Map<Long, Server> lookupOverrideTargets(User user, Set<Long> serverIds) {
        Map<Long, Server> targets = new TreeMap<>();
        Set<Long> unknown = new TreeSet<>();
        for (Long serverId : serverIds) {
            Server server = ServerFactory.lookupByIdAndOrg(serverId, user.getOrg());
            if (server == null) {
                unknown.add(serverId);
            }
            else {
                targets.put(serverId, requireMinion(server));
            }
        }
        if (!unknown.isEmpty()) {
            throw inaccessibleSystems(unknown);
        }
        return targets;
    }

    private static Map<Long, Server> resolveTemplateTargets(ActionChainTemplate template,
                                                            List<SkippedSystem> skipped) {
        Map<Long, Server> targets = new TreeMap<>();
        Map<Long, Server> nonMinionMembers = new TreeMap<>();
        for (ActionChainTemplateTarget target : template.getTargets()) {
            if (target.getServer() != null) {
                targets.put(target.getServer().getId(), requireMinion(target.getServer()));
            }
            else {
                for (Server member : ServerGroupFactory.listServers(target.getGroup())) {
                    if (MinionServerUtils.isMinionServer(member)) {
                        targets.put(member.getId(), member);
                    }
                    else {
                        nonMinionMembers.put(member.getId(), member);
                    }
                }
            }
        }
        nonMinionMembers.values()
                .forEach(server -> skipped.add(new SkippedSystem(server, SkipReason.NOT_A_MINION)));
        return targets;
    }

    private static Server requireMinion(Server server) {
        if (!MinionServerUtils.isMinionServer(server)) {
            throw new IllegalArgumentException("System " + server.getName() + " (" + server.getId() +
                    ") is not a Salt minion");
        }
        return server;
    }

    private static void checkAccess(User user, Set<Long> serverIds) {
        Set<Long> inaccessible = new TreeSet<>(serverIds);
        inaccessible.removeAll(SystemManager.filterSystemsAvailableToUser(user.getId(), serverIds));
        if (!inaccessible.isEmpty()) {
            throw inaccessibleSystems(inaccessible);
        }
    }

    private static PermissionException inaccessibleSystems(Set<Long> serverIds) {
        return new PermissionException("No access to the following systems: " +
                serverIds.stream().map(String::valueOf).collect(Collectors.joining(", ")));
    }

    private void skipSystemsOutsideMaintenanceWindow(ActionChainTemplate template, StepPayload firstStep,
                                                     Map<Long, Server> targets, Date earliest,
                                                     List<SkippedSystem> skipped) {
        // as in MaintenanceManager.canActionBeScheduled: only the first action of a chain is checked
        boolean maintenanceModeOnly = ActionFactory.lookupActionTypeByEnum(firstStep.actionType())
                .isMaintenanceModeOnly();
        if (!maintenanceModeOnly || firstStep.canBeScheduledAnyway()) {
            return;
        }
        Map<Long, MaintenanceSchedule> outside =
                maintenanceManager.findSystemsOutsideMaintenanceWindow(targets.keySet(), earliest);
        LocalizationService ls = LocalizationService.getInstance();
        // sorted for a stable order of the skipped systems
        new TreeMap<>(outside).forEach((serverId, schedule) -> {
            Server server = targets.remove(serverId);
            skipped.add(new SkippedSystem(server, SkipReason.OUTSIDE_MAINTENANCE_WINDOW));
            SystemManager.addHistoryEvent(server,
                    ls.getMessage("actionchaintemplate.run.skipped.summary", template.getLabel()),
                    ls.getMessage("actionchaintemplate.run.skipped.details", template.getLabel(),
                            ls.formatDate(earliest), schedule.getName()));
        });
    }

    private static String chainLabel(ActionChainTemplate template) {
        return ActionChainHelper.sanitizeLabel(template.getLabel()) + " " + LocalDateTime.now().format(LABEL_TIMESTAMP);
    }
}
