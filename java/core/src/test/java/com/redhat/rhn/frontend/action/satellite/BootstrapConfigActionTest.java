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
package com.redhat.rhn.frontend.action.satellite;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.redhat.rhn.common.conf.Config;
import com.redhat.rhn.common.conf.ConfigDefaults;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.frontend.action.satellite.util.CACertPathUtil;
import com.redhat.rhn.frontend.struts.RequestContext;
import com.redhat.rhn.testing.RhnPostMockStrutsTestCase;

import org.apache.struts.action.DynaActionForm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * BootstrapConfigActionTest
 */
public class BootstrapConfigActionTest extends RhnPostMockStrutsTestCase {

    /**
     * {@inheritDoc}
     */
    @BeforeEach
    public void setUp() throws Exception {
        user.getOrg().addRole(RoleFactory.SAT_ADMIN);
        user.addPermanentRole(RoleFactory.SAT_ADMIN);
        Config.get().setString("web.com.redhat.rhn.frontend." +
                "action.satellite.BootstrapConfigAction.command",
                TestConfigureBootstrapCommand.class.getName());
    }

    @Test
    public void testNonSubmitExecute() {
        String expectedHostname = ConfigDefaults.get().getHostname();

        addRequestParameter(RequestContext.SUBMITTED, Boolean.FALSE.toString());
        setRequestPathInfo("/admin/config/BootstrapConfig");
        actionPerform();
        DynaActionForm form = (DynaActionForm) getActionForm();
        assertEquals(expectedHostname,
                form.getString(BootstrapConfigAction.HOSTNAME));
        assertEquals(form.getString(BootstrapConfigAction.SSL_CERT),
                CACertPathUtil.processCACertPath());
        assertEquals(Boolean.TRUE,
                form.get(BootstrapConfigAction.ENABLE_GPG));
        assertEquals("", form.getString(BootstrapConfigAction.HTTP_PROXY));
        assertEquals("", form.getString(BootstrapConfigAction.HTTP_PROXY_USERNAME));
        assertEquals("", form.getString(BootstrapConfigAction.HTTP_PROXY_PASSWORD));
    }

    @Test
    public void testSubmitExecute() {
        addRequestParameter(RequestContext.SUBMITTED, Boolean.TRUE.toString());
        addRequestParameter(BootstrapConfigAction.HOSTNAME, "localhost");
        setRequestPathInfo("/admin/config/BootstrapConfig");
        actionPerform();
        testActionHasMessages(new String[]{"bootstrap.config.success"});
    }
}
