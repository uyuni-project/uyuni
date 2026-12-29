/*
 * Copyright (c) 2018--2026 SUSE LLC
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
import com.redhat.rhn.testing.ChannelTestUtils;
import com.redhat.rhn.testing.JMockBaseTestCaseWithUser;
import com.redhat.rhn.testing.ServerTestUtils;
import com.redhat.rhn.testing.TestUtils;

import com.suse.cloud.TestCloudPaygManagerBuilder;
import com.suse.manager.webui.services.SaltServerActionService;
import com.suse.manager.webui.services.impl.SaltService;
import com.suse.salt.netapi.calls.LocalCall;
import com.suse.salt.netapi.datatypes.target.MinionList;

import org.jmock.Expectations;
import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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

    private ServerAction createChildServerAction(Action action, Server server, Consumer<ServerAction> statusSetter) {
        ServerAction serverAction = ActionFactoryTest.createServerAction(server, action);
        statusSetter.accept(serverAction);
        serverAction.setRemainingTries(1L);
        action.setServerActions(Collections.singleton(serverAction));
        return serverAction;
    }

    @Nested
    class GetSaltCalls {

        private SaltService saltService;

        @BeforeEach
        void setUpSaltService() {
            saltService = mock(SaltService.class);
        }

        @Test
        void testChangesTheChannelsOfEveryMinion() throws Exception {
            Channel oldBase = ChannelFactoryTest.createBaseChannel(user);
            List<Channel> oldChildren = ChannelTestUtils.createChildChannels(user, oldBase, 2);

            Channel newBase = ChannelFactoryTest.createBaseChannel(user);
            List<Channel> newChildren = ChannelTestUtils.createChildChannels(user, newBase, 3);

            List<MinionServer> minions = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
                minion.addChannel(oldBase);
                oldChildren.forEach(minion::addChannel);
                minions.add(minion);
            }

            SubscribeChannelsAction action = createAction(newBase, newChildren);
            TestUtils.flushSession();

            context().checking(new Expectations() {{
                exactly(minions.size()).of(saltService).refreshPillar(with(any(MinionList.class)));
            }});

            List<MinionSummary> summaries = minions.stream().map(MinionSummary::new).collect(Collectors.toList());
            Map<LocalCall<?>, List<MinionSummary>> calls = action.getSaltCalls(summaries);
            TestUtils.flushSession();

            Set<Long> expected = new HashSet<>();
            expected.add(newBase.getId());
            newChildren.forEach(c -> expected.add(c.getId()));

            for (MinionServer minion : minions) {
                assertEquals(expected, ServerTestUtils.subscribedChannelIds(minion),
                        "Unexpected channels for " + minion.getMinionId());
            }

            assertEquals(1, calls.size(), "A single state.apply call is expected for all the minions");
            assertEquals(summaries, calls.values().iterator().next());
        }

        @Test
        void testCanUnsubscribeFromAllTheChannels() throws Exception {
            Channel base = ChannelFactoryTest.createBaseChannel(user);
            List<Channel> children = ChannelTestUtils.createChildChannels(user, base, 2);

            MinionServer minion = MinionServerFactoryTest.createTestMinionServer(user);
            minion.addChannel(base);
            children.forEach(minion::addChannel);

            SubscribeChannelsAction action = createAction(null, List.of());
            TestUtils.flushSession();

            context().checking(new Expectations() {{
                oneOf(saltService).refreshPillar(with(any(MinionList.class)));
            }});

            action.getSaltCalls(List.of(new MinionSummary(minion)));
            TestUtils.flushSession();

            assertTrue(ServerTestUtils.subscribedChannelIds(minion).isEmpty());
            assertNull(minion.getBaseChannel());
        }

        private SubscribeChannelsAction createAction(Channel base, List<Channel> children) throws Exception {
            SubscribeChannelsAction action = (SubscribeChannelsAction) ActionFactoryTest
                    .createAction(user, ActionTypeEnum.TYPE_SUBSCRIBE_CHANNELS);
            action.setSaltApi(saltService);

            SubscribeChannelsActionDetails details = new SubscribeChannelsActionDetails();
            details.setBaseChannel(base);
            details.setChannels(new HashSet<>(children));
            details.setParentAction(action);
            action.setDetails(details);
            TestUtils.persist(details);
            return action;
        }
    }

}
