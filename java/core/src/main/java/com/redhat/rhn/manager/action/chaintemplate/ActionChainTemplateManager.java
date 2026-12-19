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
import com.redhat.rhn.domain.recurringactions.RecurringAction;
import com.redhat.rhn.domain.recurringactions.RecurringActionFactory;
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
     * @return the minions the user can choose as targets of a run
     */
    public List<MinionServer> listTargetSystems(User user) {
        return MinionServerFactory.lookupVisibleToUser(user).toList();
    }

    /**
     * @param user the user
     * @return the system groups the user can choose as targets of a run
     */
    public List<ManagedServerGroup> listTargetGroups(User user) {
        return ServerGroupFactory.listManagedGroups(user.getOrg());
    }

    /**
     * Create a template in the user's organization.
     * @param user the user creating the template
     * @param label the label, unique in the organization
     * @param steps the steps in execution order
     * @return the new template
     * @throws IllegalArgumentException if a value is invalid
     * @throws EntityExistsException if the label is already used
     */
    public ActionChainTemplate create(User user, String label, List<StepPayload> steps) {
        ActionChainTemplate template = new ActionChainTemplate(user.getOrg(), validateLabel(user, label, null),
                user);
        setSteps(template, steps);
        ActionChainTemplateFactory.save(template);
        ActionChainTemplateFactory.flush();
        return template;
    }

    /**
     * Replace label and steps of a template. Runs created before are not affected.
     * @param user the user changing the template
     * @param template the template
     * @param expectedVersion the version of the template the user's change is based on
     * @param label the label, unique in the organization
     * @param steps the steps in execution order
     * @throws OptimisticLockException if the template was changed in the meantime
     * @throws PermissionException if recurring actions run the template and the user cannot change one of them
     * @throws IllegalArgumentException if a value is invalid
     * @throws EntityExistsException if the label is used by another template
     */
    public void update(User user, ActionChainTemplate template, long expectedVersion, String label,
                       List<StepPayload> steps) {
        checkCanChange(user, template, expectedVersion);
        // recurring actions run the current steps with the rights of their creator, so changing the steps
        // counts as changing these actions
        for (RecurringAction action : RecurringActionFactory.listActionsForChainTemplate(template)) {
            if (!action.canAccess(user)) {
                throw new PermissionException("The action chain template is used by the recurring action " +
                        action.getName() + ", which you cannot change");
            }
        }
        template.setLabel(validateLabel(user, label, template));
        template.setModifiedBy(user);
        setSteps(template, steps);
        ActionChainTemplateFactory.flush();
    }

    /**
     * Delete a template. Runs created before are kept.
     * @param user the user deleting the template
     * @param template the template
     * @param expectedVersion the version of the template the user's change is based on
     * @throws OptimisticLockException if the template was changed in the meantime
     * @throws IllegalStateException if recurring actions run the template
     */
    public void delete(User user, ActionChainTemplate template, long expectedVersion) {
        checkCanChange(user, template, expectedVersion);
        List<RecurringAction> recurringActions = RecurringActionFactory.listActionsForChainTemplate(template);
        if (!recurringActions.isEmpty()) {
            throw new IllegalStateException("The action chain template is used by the recurring actions: " +
                    recurringActions.stream().map(RecurringAction::getName).collect(Collectors.joining(", ")) +
                    ". Delete them first.");
        }
        ActionChainTemplateFactory.delete(template);
    }

    private static void checkOrg(User user, ActionChainTemplate template) {
        if (!template.getOrg().equals(user.getOrg())) {
            throw new PermissionException("The action chain template belongs to another organization");
        }
    }

    private static void checkCanChange(User user, ActionChainTemplate template, long expectedVersion) {
        checkOrg(user, template);
        checkVersion(template, expectedVersion);
    }

    private static void checkVersion(ActionChainTemplate template, long expectedVersion) {
        if (template.getVersion() != expectedVersion) {
            throw new OptimisticLockException("The action chain template was changed by another user");
        }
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

    private static void setSteps(ActionChainTemplate template, List<StepPayload> steps) {
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("The action chain template needs at least one step");
        }
        steps.forEach(StepPayload::validateReferences);
        template.replaceSteps(steps.stream().map(StepPayloads::toStep).toList());
    }

    /**
     * Run a template: create a new action chain with the steps of the template for the target systems and
     * schedule it. Nothing is created if any check fails. Systems outside of their maintenance window are
     * left out of the run completely and get a history entry; if all systems are left out, no chain is
     * created.
     *
     * @param user the user running the template, who becomes the scheduler of all actions
     * @param template the template
     * @param serverIds ids of the target systems; they must be minions
     * @param groupIds ids of the target system groups; their members are expanded now, members that are not
     *        minions are reported as skipped
     * @param earliest the earliest execution date
     * @param expectedVersion the version of the template the caller has seen; the run is refused if the
     *        template was changed since
     * @return the result with the created chain and the skipped systems
     * @throws OptimisticLockException if the template was changed since the expected version
     * @throws PermissionException if the user cannot access all target systems
     * @throws IllegalArgumentException if the template has no steps, no target is given or resolves to a
     *         system, or an explicit target is not a minion
     * @throws TaskomaticApiException if the chain could not be scheduled; the caller must roll back
     */
    public ActionChainTemplateRunResult run(User user, ActionChainTemplate template, Set<Long> serverIds,
                                            Set<Long> groupIds, Date earliest, Optional<Long> expectedVersion)
            throws TaskomaticApiException {
        checkOrg(user, template);
        expectedVersion.ifPresent(version -> checkVersion(template, version));
        List<StepPayload> steps = template.getSteps().stream().map(StepPayloads::fromStep).toList();
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("The action chain template has no steps");
        }
        if (serverIds.isEmpty() && groupIds.isEmpty()) {
            throw new IllegalArgumentException("No target systems or system groups given");
        }

        List<SkippedSystem> skipped = new ArrayList<>();
        Map<Long, Server> targets = lookupSystems(user, serverIds);
        targets.putAll(resolveGroups(user, groupIds, skipped));
        if (targets.isEmpty() && skipped.isEmpty()) {
            throw new IllegalArgumentException("The target system groups have no systems");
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
        List<Long> scheduledIds = List.copyOf(targets.keySet());
        for (StepPayload step : steps) {
            step.schedule(user, scheduledIds, earliest, chain);
        }
        ActionChainFactory.schedule(chain, earliest);
        return new ActionChainTemplateRunResult(Optional.of(chain), scheduled, skipped);
    }

    private static Map<Long, Server> lookupSystems(User user, Set<Long> serverIds) {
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

    private static Map<Long, Server> resolveGroups(User user, Set<Long> groupIds, List<SkippedSystem> skipped) {
        Map<Long, Server> targets = new TreeMap<>();
        Map<Long, Server> nonMinionMembers = new TreeMap<>();
        for (Long groupId : groupIds) {
            ManagedServerGroup group = ServerGroupFactory.lookupByIdAndOrg(groupId, user.getOrg());
            if (group == null) {
                throw new IllegalArgumentException("No system group with id " + groupId);
            }
            for (Server member : ServerGroupFactory.listServers(group)) {
                if (MinionServerUtils.isMinionServer(member)) {
                    targets.put(member.getId(), member);
                }
                else {
                    nonMinionMembers.put(member.getId(), member);
                }
            }
        }
        nonMinionMembers.values().stream()
                .filter(member -> !targets.containsKey(member.getId()))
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
