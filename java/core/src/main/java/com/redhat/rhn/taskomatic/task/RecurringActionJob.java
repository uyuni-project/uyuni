/*
 * Copyright (c) 2020 SUSE LLC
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
package com.redhat.rhn.taskomatic.task;

import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionFactory;
import com.redhat.rhn.domain.contentmgmt.ContentEnvironment;
import com.redhat.rhn.domain.contentmgmt.ContentProject;
import com.redhat.rhn.domain.recurringactions.RecurringAction;
import com.redhat.rhn.domain.recurringactions.RecurringActionFactory;
import com.redhat.rhn.domain.recurringactions.state.RecurringStateConfig;
import com.redhat.rhn.domain.recurringactions.type.RecurringActionType;
import com.redhat.rhn.domain.recurringactions.type.RecurringChainTemplate;
import com.redhat.rhn.domain.recurringactions.type.RecurringContentLifecycleType;
import com.redhat.rhn.domain.recurringactions.type.RecurringHighstate;
import com.redhat.rhn.domain.recurringactions.type.RecurringPlaybook;
import com.redhat.rhn.domain.recurringactions.type.RecurringScapPolicy;
import com.redhat.rhn.domain.recurringactions.type.RecurringState;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.frontend.context.Context;
import com.redhat.rhn.manager.action.ActionChainManager;
import com.redhat.rhn.manager.action.ActionManager;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateManager;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateRunResult;
import com.redhat.rhn.manager.contentmgmt.ContentManager;
import com.redhat.rhn.manager.system.AnsibleManager;
import com.redhat.rhn.taskomatic.TaskoXmlRpcHandler;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import com.suse.manager.maintenance.MaintenanceManager;

import org.quartz.JobExecutionContext;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Used to schedule actions from Recurring action schedules
 */
public class RecurringActionJob extends RhnJavaJob {

    private static MaintenanceManager maintenanceManager = new MaintenanceManager();
    private static ActionChainTemplateManager templateManager = new ActionChainTemplateManager();

    @Override
    public String getConfigNamespace() {
        return "recurring_state_apply";
    }

    /**
     * Schedule recurring action application.
     *
     * If the {@link RecurringAction} data is not found, clean the schedule.
     *
     * {@inheritDoc}
     */
    @Override
    public void execute(JobExecutionContext context) {
        String scheduleName = context.getJobDetail().getKey().getName();
        Optional<RecurringAction> recurringAction = RecurringActionFactory.lookupByJobName(scheduleName);

        recurringAction.ifPresentOrElse(
                action ->  {
                    if (action.isActive()) {
                        scheduleAction(context, action);
                    }
                    else {
                        log.debug(String.format("Action %s not active, skipping", action));
                    }
                },
                () -> cleanSchedule(scheduleName)
        );
    }

    private void scheduleAction(JobExecutionContext context, RecurringAction action) {
        RecurringActionType actionType = action.getRecurringActionType();
        if (actionType instanceof RecurringContentLifecycleType clmType) {
            if (action.getActionType() == RecurringActionType.ActionType.CLM_BUILD) {
                executeClmBuild(clmType, action);
            }
            else {
                executeClmPromote(clmType, action);
            }
            return;
        }

        if (actionType instanceof RecurringChainTemplate chainTemplate) {
            // the template run skips systems outside of their maintenance window itself
            executeChainTemplate(context, action, chainTemplate);
            return;
        }

        List<Long> minionIds = maintenanceManager.systemIdsMaintenanceMode(action.computeMinions());

        if (action.getName() != null && !action.getName().isBlank()) {
            Context.getCurrentContext().setActionDescription("Recurring Action: " + action.getName());
        }
        try {
            scheduleMinionAction(context, action, actionType, minionIds);
        }
        catch (TaskomaticApiException e) {
            log.error("Error scheduling states application for recurring action {}", action, e);
        }
        finally {
            Context.getCurrentContext().setActionDescription(null);
        }
    }

    private void executeChainTemplate(JobExecutionContext context, RecurringAction action,
                                      RecurringChainTemplate chainTemplateType) {
        Set<Long> minionIds = action.computeMinions().stream().map(MinionServer::getId).collect(Collectors.toSet());
        if (minionIds.isEmpty()) {
            log.info("Recurring action '{}' has no minions to run the action chain template on", action.getName());
            return;
        }

        Context.getCurrentContext().setActionDescription("Recurring Action: " + action.getName());
        try {
            // a failure rolls back the whole run and marks the Taskomatic run as failed
            ActionChainTemplateRunResult result = templateManager.run(action.getCreator(),
                    chainTemplateType.getTemplate(), minionIds, Set.of(), context.getFireTime(), Optional.empty());
            log.info("Recurring action '{}' ran the action chain template '{}' on {} systems, {} skipped",
                    action.getName(), chainTemplateType.getTemplate().getLabel(), result.scheduledSystems().size(),
                    result.skippedSystems().size());
        }
        catch (TaskomaticApiException e) {
            throw new RuntimeException("Error scheduling the action chain template for recurring action " +
                    action.getName(), e);
        }
        catch (RuntimeException e) {
            log.error("Error running the action chain template for recurring action {}", action.getName(), e);
            throw e;
        }
        finally {
            Context.getCurrentContext().setActionDescription(null);
        }
    }

    private void executeClmBuild(RecurringContentLifecycleType buildType, RecurringAction action) {
        ContentProject project = buildType.getProject();
        if (project == null) {
            log.warn("RecurringContentLifecycleType {} has no project assigned, skipping execution",
                    action.getId());
            return;
        }
        if (project.getFirstEnvironmentOpt().isEmpty()) {
            log.warn("Skipping recurring CLM build for project '{}': " +
                    "project has no environments configured.", project.getLabel());
            return;
        }
        if (project.lookupSwSourceLeader().isEmpty()) {
            log.warn("Skipping recurring CLM build for project '{}': " +
                    "project has no base channel associated with it.", project.getLabel());
            return;
        }
        ContentManager contentManager = new ContentManager();
        try {
            contentManager.buildProject(project,
                    Optional.of("Automated build from recurring action: " + action.getName()),
                    true, action.getCreator());
        }
        catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains("already in progress")) {
                log.info("Build/Promote already in progress for project '{}', skipping this run.",
                        project.getLabel());
            }
            else {
                log.error("Error executing recurring CLM build for project {}", project.getLabel(), e);
                throw new RuntimeException("Error executing recurring CLM build for project " +
                        project.getLabel(), e);
            }
        }
    }

    private void executeClmPromote(RecurringContentLifecycleType promoteType, RecurringAction action) {
        ContentProject project = promoteType.getProject();
        ContentEnvironment env = promoteType.getEnvironment();
        if (project == null || env == null) {
            log.warn("RecurringContentLifecycleType {} has missing project or environment, skipping execution",
                    action.getId());
            return;
        }
        if (env.getNextEnvironmentOpt().isEmpty()) {
            log.warn("Skipping recurring CLM promote for project '{}': " +
                    "environment '{}' has no successor.", project.getLabel(), env.getLabel());
            return;
        }
        ContentManager contentManager = new ContentManager();
        try {
            contentManager.promoteProject(project.getLabel(), env.getLabel(), true, action.getCreator());
        }
        catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().contains("already in progress")) {
                log.info("Build/Promote already in progress for project '{}' and env '{}', skipping this run.",
                        project.getLabel(), env.getLabel());
            }
            else {
                log.error("Error executing recurring CLM promote for project {} and env {}",
                        project.getLabel(), env.getLabel(), e);
                throw new RuntimeException("Error executing recurring CLM promote for project " +
                        project.getLabel() + " and env " + env.getLabel(), e);
            }
        }
    }

    private void scheduleMinionAction(JobExecutionContext context, RecurringAction action,
                                      RecurringActionType actionType, List<Long> minionIds)
            throws TaskomaticApiException {
        if (actionType instanceof RecurringHighstate highstateType) {
            ActionChainManager.scheduleApplyStates(action.getCreator(), minionIds,
                    Optional.of(highstateType.isTestMode()), context.getFireTime(), null);
        }
        else if (actionType instanceof RecurringState stateType) {
            scheduleCustomState(context, action, stateType, minionIds);
        }
        else if (actionType instanceof RecurringPlaybook playbookType) {
            schedulePlaybook(context, action, playbookType, minionIds);
        }
        else if (actionType instanceof RecurringScapPolicy scapPolicyType) {
            scheduleScapPolicy(context, action, scapPolicyType, minionIds);
        }
    }

    private void scheduleCustomState(JobExecutionContext context, RecurringAction action,
                                     RecurringState stateType, List<Long> minionIds)
            throws TaskomaticApiException {
        Set<RecurringStateConfig> configs = stateType.getStateConfig();
        List<String> mods = configs.stream()
                .sorted(Comparator.comparingLong(RecurringStateConfig::getPosition))
                .map(RecurringStateConfig::getStateName)
                .collect(Collectors.toList());
        Action a = ActionManager.scheduleApplyStates(action.getCreator(),
                minionIds, mods,
                Optional.of(Map.of("rec_id", action.getId().toString())),
                context.getFireTime(),
                Optional.of(stateType.isTestMode()),
                true,
                false,
                stateType.isUseTransactionalUpdate());
        ActionFactory.save(a);
        new TaskomaticApi().scheduleActionExecution(a);
    }

    private void schedulePlaybook(JobExecutionContext context, RecurringAction action,
                                  RecurringPlaybook playbookType, List<Long> minionIds)
            throws TaskomaticApiException {
        AnsibleManager.schedulePlaybook(
                playbookType.getPlaybookPath(),
                playbookType.getInventoryPath(),
                minionIds.get(0),
                playbookType.isTestMode(),
                playbookType.isFlushCache(),
                playbookType.getExtraVarsContents(),
                context.getFireTime(),
                Optional.empty(),
                action.getCreator()
        );
    }

    private void scheduleScapPolicy(JobExecutionContext context, RecurringAction action,
                                    RecurringScapPolicy scapPolicyType, List<Long> minionIds)
            throws TaskomaticApiException {
        if (scapPolicyType.getScapPolicy() == null) {
            log.warn("RecurringScapPolicy {} has no SCAP policy assigned, skipping execution",
                    action.getId());
            return;
        }
        String parameters = "--profile " + scapPolicyType.getScapPolicy().getXccdfProfileId();
        if (scapPolicyType.getScapPolicy().getTailoringFile() != null &&
                scapPolicyType.getScapPolicy().getTailoringProfileId() != null) {
            parameters += " --tailoring-file " + scapPolicyType.getScapPolicy().getTailoringFile().
              getFileName() + " --tailoring-profile-id " + scapPolicyType.getScapPolicy().
              getTailoringProfileId();
        }
        ActionManager.scheduleXccdfEval(
                action.getCreator(),
                new HashSet<>(minionIds),
                scapPolicyType.getScapPolicy().getDataStreamName(),
                parameters,
                null,
                context.getFireTime(),
                scapPolicyType.getScapPolicy().getId(),
                null,
                null,
                true
        );
    }

    private void cleanSchedule(String scheduleName) {
        log.warn("Can't find a recurring action data for schedule '{}'. Cleaning the schedule!", scheduleName);
        int result = new TaskoXmlRpcHandler().unscheduleBunch(null, scheduleName);
        if (result != 1) {
            log.error("Error cleaning schedule '{}'", scheduleName);
        }
    }
}
