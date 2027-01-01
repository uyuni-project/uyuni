/*
 * Copyright (c) 2009--2012 Red Hat, Inc.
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
package com.redhat.rhn.frontend.action.configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.redhat.rhn.common.db.datasource.DataResult;
import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.access.AccessGroupFactory;
import com.redhat.rhn.domain.config.ConfigChannel;
import com.redhat.rhn.domain.config.ConfigChannelType;
import com.redhat.rhn.domain.server.ManagedServerGroup;
import com.redhat.rhn.domain.server.ServerGroupFactory;
import com.redhat.rhn.domain.state.ServerGroupStateRevision;
import com.redhat.rhn.domain.state.StateFactory;
import com.redhat.rhn.domain.user.UserFactory;
import com.redhat.rhn.frontend.dto.SystemGroupOverview;
import com.redhat.rhn.frontend.struts.RequestContext;
import com.redhat.rhn.testing.ConfigTestUtils;
import com.redhat.rhn.testing.RhnMockStrutsTestCase;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import org.junit.jupiter.api.Test;

public class ChannelSystemsListSetupTest extends RhnMockStrutsTestCase {

    @Test
    public void testExecuteNoFiles() {
        UserTestUtils.addAccessGroup(user, AccessGroupFactory.getConfigAdmin());

        ConfigChannel cc = ConfigTestUtils.createConfigChannel(user.getOrg());
        long ccid = cc.getId();
        setRequestPathInfo("/configuration/channel/ChannelSystems");
        addRequestParameter("ccid", "" + ccid);
        actionPerform();
        assertNotNull(request.getAttribute(RequestContext.PAGE_LIST));
        DataResult dr = (DataResult)request.getAttribute(RequestContext.PAGE_LIST);
        assertEquals(0, dr.getTotalSize());
        assertNotNull(request.getAttribute("assignedGroups"));
        DataResult groups = (DataResult) request.getAttribute("assignedGroups");
        assertEquals(0, groups.getTotalSize());
    }

    @Test
    public void testExecuteWithAssignedGroups() {
        UserTestUtils.addAccessGroup(user, AccessGroupFactory.getConfigAdmin());
        UserTestUtils.addAccessGroup(user, AccessGroupFactory.getSystemGroupAdmin());

        ConfigChannel cc = ConfigTestUtils.createConfigChannel(user.getOrg(), ConfigChannelType.state());
        ManagedServerGroup group = ServerGroupFactory.create(
                "assigned-group-" + TestUtils.randomString(), "desc", user.getOrg());
        group.getAssociatedAdminsFor(user).add(user);
        ServerGroupFactory.save(group);
        ServerGroupStateRevision rev = new ServerGroupStateRevision();
        rev.setGroup(group);
        rev.setCreator(user);
        rev.getConfigChannels().add(cc);
        StateFactory.save(rev);
        HibernateFactory.getSession().flush();
        UserFactory.getInstance().syncServerGroupPerms(user);

        setRequestPathInfo("/configuration/channel/ChannelSystems");
        addRequestParameter("ccid", "" + cc.getId());
        actionPerform();

        assertNotNull(request.getAttribute("assignedGroups"));
        @SuppressWarnings("unchecked")
        DataResult<SystemGroupOverview> groups =
                (DataResult<SystemGroupOverview>) request.getAttribute("assignedGroups");
        assertEquals(1, groups.getTotalSize());
        assertEquals(group.getId(), groups.get(0).getId());
        assertEquals(group.getName(), groups.get(0).getName());
    }
}
