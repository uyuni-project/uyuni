/*
 * Copyright (c) 2018 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */

package com.redhat.rhn.taskomatic.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionFactoryTest;
import com.redhat.rhn.domain.action.ActionTypeEnum;
import com.redhat.rhn.domain.action.channel.SubscribeChannelsAction;
import com.redhat.rhn.domain.action.channel.SubscribeChannelsActionDetails;
import com.redhat.rhn.domain.action.server.ServerAction;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactoryTest;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactory;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.MinionSummary;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.testing.JMockBaseTestCaseWithUser;
import com.redhat.rhn.testing.TestUtils;

import com.suse.cloud.TestCloudPaygManagerBuilder;
import com.suse.manager.webui.services.SaltServerActionService;
import com.suse.manager.webui.services.TestSaltApi;

import org.jmock.Expectations;
import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Test for SubscribeChannelsAction.
 */
public class SubscribeChannelsActionTest extends JMockBaseTestCaseWithUser {


    @BeforeEach
    public void setUp() throws Exception {
        setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
    }

    @Test
    public void testSubscribeChannelsMinions() throws Exception {
        Channel base = ChannelFactoryTest.createBaseChannel(user);
        Channel ch1 = ChannelFactoryTest.createTestChannel(user.getOrg());
        ch1.setParentChannel(base);
        ch1 = TestUtils.saveAndFlush(ch1);
        Channel ch2 = ChannelFactoryTest.createTestChannel(user.getOrg());
        ch2.setParentChannel(base);
        ch2 = TestUtils.saveAndFlush(ch2);
        ServerAction serverAction;
        long serverId = 0;

        final MinionServer server = MinionServerFactoryTest.createTestMinionServer(user);
        serverId = server.getId();
        SubscribeChannelsAction action = (SubscribeChannelsAction) ActionFactoryTest
                .createAction(user, ActionTypeEnum.TYPE_SUBSCRIBE_CHANNELS);
        serverAction = createChildServerAction(action, server, ServerAction::setStatusQueued);

        SubscribeChannelsActionDetails details = new SubscribeChannelsActionDetails();
        details.setBaseChannel(base);
        details.setChannels(Arrays.asList(ch1, ch2).stream().collect(Collectors.toSet()));
        action.setDetails(details);
        details.setParentAction(action);
        TestUtils.persist(details);

        SaltServerActionService saltServerActionService = mock(SaltServerActionService.class);
        JobExecutionContext ctx = mock(JobExecutionContext.class);
        JobDetail jobDetail = mock(JobDetail.class);
        context().checking(new Expectations() {{
            oneOf(saltServerActionService)
                    .execute(with(any(Action.class)), with(false), with(false), with(Optional.empty()),
                            with(Optional.empty()));

            allowing(ctx).getJobDetail();
            will(returnValue(jobDetail));

            allowing(ctx).getTrigger();

            JobDataMap dataMap = new JobDataMap();
            dataMap.putAsString("action_id", action.getId());
            dataMap.putAsString("user_id", user.getId());

            allowing(jobDetail).getJobDataMap();
            will(returnValue(dataMap));
        }});

        MinionActionExecutor executor = new MinionActionExecutor(saltServerActionService,
            new TestCloudPaygManagerBuilder().build());
        executor.execute(ctx);

        TestUtils.flushAndClearSession();

        MinionServer server2 = MinionServerFactory.lookupById(serverId).orElse(null);
        assertNotNull(server);
        assertTrue(serverAction.isStatusQueued());
        assertNull(serverAction.getResultCode());
        assertEquals(server2, serverAction.getServer());

        assertNull(server2.getBaseChannel());
        assertTrue(server2.getChannels().isEmpty());
    }

    @Test
    public void testReportDroppedChildChannels() throws Exception {
        Channel oldBase = ChannelFactoryTest.createBaseChannel(user);
        Channel custom = ChannelFactoryTest.createTestChannel(user.getOrg());
        custom.setParentChannel(oldBase);
        custom = TestUtils.saveAndFlush(custom);
        Channel newBase = ChannelFactoryTest.createBaseChannel(user);

        MinionServer server = MinionServerFactoryTest.createTestMinionServer(user);
        server.addChannel(oldBase);
        server.addChannel(custom);

        SubscribeChannelsAction action = (SubscribeChannelsAction) ActionFactoryTest
                .createAction(user, ActionTypeEnum.TYPE_SUBSCRIBE_CHANNELS);
        ServerAction serverAction = createChildServerAction(action, server, ServerAction::setStatusQueued);
        SubscribeChannelsActionDetails details = new SubscribeChannelsActionDetails();
        details.setBaseChannel(newBase);
        action.setDetails(details);
        details.setParentAction(action);
        TestUtils.persist(details);
        TestUtils.flushSession();

        action.setSaltApi(new TestSaltApi());
        action.getSaltCalls(List.of(new MinionSummary(server)));

        String message = "Child channels without an equivalent under the new base channel were unsubscribed: " +
                custom.getLabel();
        serverAction.setStatusCompleted();
        action.handleUpdateServerAction(serverAction, null, null);
        // Salt can return the same job twice
        action.handleUpdateServerAction(serverAction, null, null);
        assertEquals("Successfully applied state: channels\n" + message, serverAction.getResultMsg());

        TestUtils.flushAndClearSession();
        MinionServer reloaded = MinionServerFactory.lookupById(server.getId()).orElseThrow();
        assertEquals(Set.of(newBase), reloaded.getChannels());
    }

    private ServerAction createChildServerAction(Action action, Server server, Consumer<ServerAction> statusSetter) {
        ServerAction serverAction = ActionFactoryTest.createServerAction(server, action);
        statusSetter.accept(serverAction);
        serverAction.setRemainingTries(1L);
        action.setServerActions(Collections.singleton(serverAction));
        return serverAction;
    }

}
