/*
 * Copyright (c) 2009--2014 Red Hat, Inc.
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
package com.redhat.rhn.frontend.listview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.db.datasource.DataResult;
import com.redhat.rhn.common.db.datasource.ModeFactory;
import com.redhat.rhn.common.db.datasource.SelectMode;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.dto.UserOverview;
import com.redhat.rhn.testing.BaseTestCase;
import com.redhat.rhn.testing.UserTestUtils;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ListControlTest
 */
public class ListControlTest extends BaseTestCase {

    /**
     * Test the basic functionality of PageControl
     */
    @Test
    public void testPageControl() {
        ListControl lc = new PageControl();
        lc.setFilterColumn("TestFilterColumn");
        lc.setFilterData("TestFilterData");
        lc.setIndexData(true);

        assertEquals(lc.getFilterColumn(), "TestFilterColumn");
        assertEquals(lc.getFilterData(), "TestFilterData");
        assertTrue(lc.hasIndex());
    }

    /**
     * Test the createIndex method of PageControl
     */
    @Test
    public void testCreateIndex() {
        PageControl pc = new PageControl();
        pc.setIndexData(true);
        pc.setFilterColumn("login");

        User user = UserTestUtils.createUser("zbeeblebrox", "H2G2");
        Long orgId = user.getOrg().getId();
        UserTestUtils.createUser("adent", orgId);
        UserTestUtils.createUser("fprefect", orgId);
        UserTestUtils.createUser("ffffffff", orgId);

        SelectMode m = ModeFactory.getMode("User_queries", "users_in_org");
        Map<String, Object> params = new HashMap<>();
        params.put("org_id", orgId);
        DataResult dr = m.execute(params);
        dr.setIndex(pc.createIndex(dr));

        Map<Character, Integer> cs1 = dr.getIndex();

        // We can't ensure that the characterSets are the same, because in a
        // satellite case they may not be.  This code should be uncommented
        // once we can delete users from the Org (because then the test can just
        // loop through deleting users before the test is run).
        //Map<Character, Integer> cs2 = new HashMap<Character, Integer>();
        //cs2.put('A', 1);
        //cs2.put('F', 2);
        //cs2.put('Z', 4);

        assertNotNull(cs1);

    }

    /**
     * Test that createIndex keeps the position of the first row for each character
     */
    @Test
    public void testCreateIndexKeepsFirstPosition() {
        ListControl lc = new ListControl();
        lc.setFilterColumn("login");

        List<UserOverview> rows = new ArrayList<>();
        for (String login : new String[] {"adent", null, "fprefect", "ffffffff", "zbeeblebrox"}) {
            UserOverview row = new UserOverview();
            row.setLogin(login);
            rows.add(row);
        }

        // Rows without a value are not indexed, but still count for the position
        assertEquals(Map.of('A', 1, 'F', 3, 'Z', 5), lc.createIndex(new DataResult<>(rows)));
    }
}
