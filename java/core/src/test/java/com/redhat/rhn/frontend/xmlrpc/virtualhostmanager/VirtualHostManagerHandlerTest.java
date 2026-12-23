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

import static org.junit.jupiter.api.Assertions.assertThrows;

import com.redhat.rhn.frontend.xmlrpc.BaseHandlerTestCase;
import com.redhat.rhn.frontend.xmlrpc.InvalidParameterException;
import com.redhat.rhn.frontend.xmlrpc.PermissionCheckFailureException;

import org.junit.jupiter.api.Test;

public class VirtualHostManagerHandlerTest extends BaseHandlerTestCase {

    private final VirtualHostManagerHandler handler = new VirtualHostManagerHandler();

    @Test
    public void testGetDetailWhenNoMatchExpectInvalidParameter() {
        assertThrows(InvalidParameterException.class, () -> handler.getDetail(admin, "nonexistent"));
    }

    @Test
    public void testGetDetailWhenNotOrgAdminExpectPermissionCheckFailure() {
        assertThrows(PermissionCheckFailureException.class, () -> handler.getDetail(regular, "nonexistent"));
    }
}
