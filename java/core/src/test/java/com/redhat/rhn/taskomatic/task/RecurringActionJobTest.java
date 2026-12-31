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
package com.redhat.rhn.taskomatic.task;

import static com.redhat.rhn.domain.recurringactions.RecurringAction.TargetType.ORG;
import static com.redhat.rhn.domain.recurringactions.type.RecurringActionType.ActionType.CHAIN_TEMPLATE;
import static com.redhat.rhn.domain.role.RoleFactory.ORG_ADMIN;
import static com.suse.manager.model.maintenance.MaintenanceSchedule.ScheduleType.SINGLE;
import static org.jmock.AbstractExpectations.returnValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.common.util.FileUtils;
import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.action.ActionChainEntry;
import com.redhat.rhn.domain.action.ActionChainFactory;
import com.redhat.rhn.domain.action.chaintemplate.ActionChainTemplate;
import com.redhat.rhn.domain.recurringactions.RecurringAction;
import com.redhat.rhn.domain.recurringactions.RecurringActionFactory;
import com.redhat.rhn.domain.recurringactions.type.RecurringChainTemplate;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.action.ActionChainManager;
import com.redhat.rhn.manager.action.chaintemplate.ActionChainTemplateManager;
import com.redhat.rhn.manager.action.chaintemplate.RebootPayload;
import com.redhat.rhn.manager.recurringactions.RecurringActionManager;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.testing.JMockBaseTestCaseWithUser;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import com.suse.manager.maintenance.MaintenanceManager;
import com.suse.manager.model.maintenance.MaintenanceCalendar;
import com.suse.manager.model.maintenance.MaintenanceSchedule;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.Calendar;
import org.quartz.Job;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.TriggerKey;
import org.quartz.impl.JobExecutionContextImpl;
import org.quartz.spi.OperableTrigger;
import org.quartz.spi.TriggerFiredBundle;

import java.io.File;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tests for the action chain template part of {@link RecurringActionJob}
 */
public class RecurringActionJobTest extends JMockBaseTestCaseWithUser {

    private static final Date OUTSIDE_WINDOW = Date.from(ZonedDateTime.parse("2020-07-27T11:00:00+02:00")
            .toInstant());

    private Scheduler scheduler;
    private JobDetail jobDetail;
    private Calendar calendar;
    private OperableTrigger trigger;
    private Job job;

    @BeforeEach
    public void setUp() {
        setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
        user.addPermanentRole(ORG_ADMIN);
        scheduler = mock(Scheduler.class);
        jobDetail = mock(JobDetail.class);
        calendar = mock(Calendar.class);
        trigger = mock(OperableTrigger.class);
        job = mock(Job.class);

        TaskomaticApi taskomatic = new TaskomaticApi() {
            @Override
            public void scheduleActionChainExecution(ActionChain actionchain) {
                // not called in tests
            }

            @Override
            public void scheduleActionExecution(Action action) {
                // not called in tests
            }
        };
        ActionChainFactory.setTaskomaticApi(taskomatic);
        ActionChainManager.setTaskomaticApi(taskomatic);
    }

    @Test
    public void testRunsTheTemplateOnTheMinionsOfTheOrg() {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        RecurringAction recurringAction = saveRecurringAction(user, createTemplate());
        Date fireTime = new Date();

        new RecurringActionJob().execute(contextFor(recurringAction, fireTime));

        HibernateFactory.getSession().flush();
        ActionChain chain = singleChainOfTemplate(recurringAction);
        assertTrue(chain.isDispatched());
        assertEquals(Set.of(minion.getId()),
                chain.getEntries().stream().map(ActionChainEntry::getServerId).collect(Collectors.toSet()));
        Action action = chain.getEntries().iterator().next().getAction();
        assertEquals("Recurring Action: weekly patching", action.getActionDescription());
        assertEquals(user, action.getSchedulerUser());
        assertEquals(fireTime, action.getEarliestAction());
    }

    @Test
    public void testSkipsMinionsOutsideTheirMaintenanceWindowAndWritesHistory() throws Exception {
        MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
        MaintenanceSchedule schedule = assignSchedule(minion);
        RecurringAction recurringAction = saveRecurringAction(user, createTemplate());

        new RecurringActionJob().execute(contextFor(recurringAction, OUTSIDE_WINDOW));

        HibernateFactory.getSession().flush();
        ActionChainTemplate template = ((RecurringChainTemplate) recurringAction.getRecurringActionType())
                .getTemplate();
        assertTrue(HibernateFactory.getSession().createQuery("FROM ActionChain WHERE template = :template",
                ActionChain.class).setParameter("template", template).list().isEmpty());
        String details = minion.getHistory().stream()
                .filter(e -> e.getSummary().contains("Skipped run of action chain template"))
                .findFirst().orElseThrow().getDetails();
        assertTrue(details.contains(schedule.getName()), details);
    }

    @Test
    public void testDoesNothingWithoutMinions() {
        RecurringAction recurringAction = saveRecurringAction(user, createTemplate());

        new RecurringActionJob().execute(contextFor(recurringAction, new Date()));

        HibernateFactory.getSession().flush();
        ActionChainTemplate template = ((RecurringChainTemplate) recurringAction.getRecurringActionType())
                .getTemplate();
        assertTrue(HibernateFactory.getSession().createQuery("FROM ActionChain WHERE template = :template",
                ActionChain.class).setParameter("template", template).list().isEmpty());
    }

    @Test
    public void testFailsIfTheCreatorCannotAccessTheMinions() {
        MinionServerFactoryTest.createTestMinionServer(user);
        User regularUser = UserTestUtils.createUser("regular" + TestUtils.randomString(), user.getOrg().getId());
        RecurringAction recurringAction = saveRecurringAction(regularUser, createTemplate());

        assertThrows(RuntimeException.class,
                () -> new RecurringActionJob().execute(contextFor(recurringAction, new Date())));
    }

    private ActionChainTemplate createTemplate() {
        return new ActionChainTemplateManager().create(user, "template " + TestUtils.randomString(),
                List.of(new RebootPayload()));
    }

    private RecurringAction saveRecurringAction(User creator, ActionChainTemplate template) {
        RecurringAction recurringAction = RecurringActionManager.createRecurringAction(ORG, CHAIN_TEMPLATE,
                user.getOrg().getId(), creator);
        ((RecurringChainTemplate) recurringAction.getRecurringActionType()).setTemplate(template);
        recurringAction.setCronExpr("0 0 3 ? * SUN");
        recurringAction.setName("weekly patching");
        RecurringActionFactory.save(recurringAction);
        HibernateFactory.getSession().flush();
        return recurringAction;
    }

    private ActionChain singleChainOfTemplate(RecurringAction recurringAction) {
        ActionChainTemplate template =
                ((RecurringChainTemplate) recurringAction.getRecurringActionType()).getTemplate();
        List<ActionChain> chains = HibernateFactory.getSession()
                .createQuery("FROM ActionChain WHERE template = :template", ActionChain.class)
                .setParameter("template", template).list();
        assertEquals(1, chains.size());
        return chains.get(0);
    }

    private JobExecutionContext contextFor(RecurringAction recurringAction, Date fireTime) {
        checking(expectations -> {
            expectations.ignoring(jobDetail).getKey();
            expectations.will(returnValue(new JobKey(
                    RecurringAction.RECURRING_ACTION_PREFIX + recurringAction.getId())));
            expectations.ignoring(jobDetail).getJobDataMap();
            expectations.will(returnValue(new JobDataMap()));
            expectations.ignoring(trigger).getJobDataMap();
            expectations.will(returnValue(new JobDataMap()));
            expectations.ignoring(trigger).getKey();
            expectations.will(returnValue(new TriggerKey("dummyTrigger")));
        });
        TriggerFiredBundle firedBundle = new TriggerFiredBundle(jobDetail, trigger, calendar, false, fireTime,
                fireTime, null, null);
        return new JobExecutionContextImpl(scheduler, firedBundle, job);
    }

    private MaintenanceSchedule assignSchedule(MinionServer minion) throws Exception {
        MaintenanceManager mm = new MaintenanceManager();
        File ical = new File(TestUtils.findTestData(new File(
                "/com/suse/manager/maintenance/testdata/maintenance-windows-exchange.ics").getAbsolutePath())
                .getPath());
        MaintenanceCalendar maintenanceCalendar = mm.createCalendar(user, "calendar-" + TestUtils.randomString(),
                FileUtils.readStringFromFile(ical.getAbsolutePath()));
        MaintenanceSchedule schedule = mm.createSchedule(user, "schedule-" + TestUtils.randomString(), SINGLE,
                Optional.of(maintenanceCalendar));
        mm.assignScheduleToSystems(user, schedule, Set.of(minion.getId()), false);
        return schedule;
    }
}
