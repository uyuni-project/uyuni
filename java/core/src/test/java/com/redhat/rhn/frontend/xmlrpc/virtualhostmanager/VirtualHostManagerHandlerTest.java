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

package com.redhat.rhn.frontend.xmlrpc.virtualhostmanager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.redhat.rhn.domain.server.virtualhostmanager.VirtualHostManager;
import com.redhat.rhn.domain.server.virtualhostmanager.VirtualHostManagerFactory;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.frontend.xmlrpc.BaseHandlerTestCase;
import com.redhat.rhn.frontend.xmlrpc.InvalidParameterException;
import com.redhat.rhn.testing.UserTestUtils;

import org.junit.jupiter.api.Test;

import java.util.Map;

public class VirtualHostManagerHandlerTest extends BaseHandlerTestCase {

    private static final String LABEL = "ec2-vhm";

    private final VirtualHostManagerHandler handler = new VirtualHostManagerHandler();

    @Test
    public void testGetDetailWhenVhmInOtherOrgExpectNotFound() {
        VirtualHostManagerFactory factory = VirtualHostManagerFactory.getInstance();
        VirtualHostManager vhm = factory.createVirtualHostManager(LABEL, admin.getOrg(), "AmazonEC2",
                Map.of("access_key_id", "FAKEACCESSKEY", "secret_access_key", "FakeSecretKey"));
        factory.save(vhm);

        assertEquals(vhm, handler.getDetail(admin, LABEL));

        User otherOrgAdmin = new UserTestUtils.UserBuilder()
                .orgName("dummyOrg")
                .orgAdmin(true)
                .build();

        assertThrows(InvalidParameterException.class, () -> handler.getDetail(otherOrgAdmin, LABEL));
    }

    @Test
    public void testGetDetailWhenNoMatchesExpectNotFound() {
        assertThrows(InvalidParameterException.class, () -> handler.getDetail(admin, "nonexistent"));
    }
}
