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

package com.suse.manager.virtualhostmanager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.redhat.rhn.common.security.PermissionException;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.server.virtualhostmanager.VirtualHostManager;
import com.redhat.rhn.domain.server.virtualhostmanager.VirtualHostManagerFactory;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.EntityNotExistsException;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.UserTestUtils;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

public class VirtualHostManagerManagerTest extends BaseTestCaseWithUser {

    private static final String LABEL = "ec2-vhm";

    private final VirtualHostManagerManager virtualHostManagerManager = new VirtualHostManagerManager();

    @BeforeEach
    public void setUpOrgAdmin() {
        user.addPermanentRole(RoleFactory.ORG_ADMIN);
    }

    @Test
    public void testLookupByLabelWhenVhmInUserOrgExpectVhm() {
        VirtualHostManager vhm = createVhm();

        assertEquals(vhm, virtualHostManagerManager.lookupByLabel(user, LABEL));
    }

    @Test
    public void testLookupByLabelWhenVhmInOtherOrgExpectNotExists() {
        createVhm();
        User otherOrgUser = new UserTestUtils.UserBuilder().orgName("otherOrg").orgAdmin(true).build();

        assertThrows(EntityNotExistsException.class,
                () -> virtualHostManagerManager.lookupByLabel(otherOrgUser, LABEL));
    }

    @Test
    public void testLookupByLabelWhenNoMatchExpectNotExists() {
        assertThrows(EntityNotExistsException.class,
                () -> virtualHostManagerManager.lookupByLabel(user, "nonexistent"));
    }

    @Test
    public void testLookupByLabelWhenNotOrgAdminExpectPermissionException() {
        createVhm();
        User regularUser = new UserTestUtils.UserBuilder().orgId(user.getOrg().getId()).build();

        assertThrows(PermissionException.class, () -> virtualHostManagerManager.lookupByLabel(regularUser, LABEL));
    }

    private VirtualHostManager createVhm() {
        VirtualHostManagerFactory factory = VirtualHostManagerFactory.getInstance();
        VirtualHostManager vhm = factory.createVirtualHostManager(LABEL, user.getOrg(), "AmazonEC2",
                Map.of("access_key_id", "FAKEACCESSKEY", "secret_access_key", "FakeSecretKey"));
        factory.save(vhm);
        return vhm;
    }
}
