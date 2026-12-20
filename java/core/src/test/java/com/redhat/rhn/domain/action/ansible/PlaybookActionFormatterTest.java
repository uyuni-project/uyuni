/*
 * Copyright (c) 2026 Neev Rambhia <neev.rambhia20may2008@gmail.com>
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
package com.redhat.rhn.domain.action.ansible;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.action.ActionFactory;
import com.redhat.rhn.domain.action.ActionTypeEnum;
import com.redhat.rhn.domain.action.server.ServerAction;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.testing.BaseTestCase;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserForTest;
import com.redhat.rhn.testing.UserForTestCaseExtension;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Tests for {@link PlaybookActionFormatter}.
 */
@ExtendWith(UserForTestCaseExtension.class)
public class PlaybookActionFormatterTest extends BaseTestCase {

    @UserForTest(useClassNameForOrg = true)
    protected User user;

    private PlaybookAction createPlaybookAction(String inventoryPath) {
        PlaybookAction action = (PlaybookAction) ActionFactory.createAction(ActionTypeEnum.TYPE_PLAYBOOK);
        PlaybookActionDetails details = new PlaybookActionDetails();
        details.setPlaybookPath("/root/lab/playbooks/twoplays.yml");
        details.setInventoryPath(inventoryPath);
        details.setParentAction(action);
        action.setDetails(details);
        return action;
    }

    private ServerAction createServerAction(Server controlNode, String resultMsg) {
        ServerAction sa = new ServerAction();
        sa.setServerWithCheck(controlNode);
        sa.setResultMsg(resultMsg);
        return sa;
    }

    @Test
    public void testGetTargetedSystemsRendersStatsForAllHosts() throws Exception {
        Server controlNode = ServerFactoryTest.createTestServer(user, true);
        Server target = ServerFactoryTest.createTestServer(user, true);
        target.addFqdn("target.example.test");
        ServerFactory.save(target);
        TestUtils.flushAndClearSession();

        String resultMsg = """
                ansible_|-run_|-ansible.playbooks:
                  changes:
                    ret:
                      stats:
                        target.example.test:
                          ok: 1.0
                          changed: 0.0
                          failures: 1.0
                          unreachable: 0.0
                        localhost:
                          ok: 1.0
                          changed: 0.0
                          failures: 0.0
                          unreachable: 0.0
                        unregistered-host:
                          ok: 1.0
                          changed: 2.0
                          failures: 0.0
                          unreachable: 1.0
                """;

        PlaybookAction action = createPlaybookAction("/root/lab/inventory.ini");
        ServerAction sa = createServerAction(controlNode, resultMsg);

        String output = new PlaybookActionFormatter(action).getTargetedSystems(sa, user);
        assertTrue(output.contains("<b>/root/lab/inventory.ini:</b>"));
        assertTrue(output.contains("<a href=\"/rhn/systems/details/Overview.do?sid=" + target.getId() + "\">"));
        assertTrue(output.contains("<td>localhost</td>"));
        assertTrue(output.contains("<td>unregistered-host</td>"));
        assertTrue(output.contains("<td>1</td><td>0</td><td>1</td><td>0</td>"));
        assertTrue(output.contains("<td>1</td><td>2</td><td>0</td><td>1</td>"));
    }

    @Test
    public void testGetTargetedSystemsReadsAllPlaysWhenStatsMissing() throws Exception {
        Server controlNode = ServerFactoryTest.createTestServer(user, true);
        Server target = ServerFactoryTest.createTestServer(user, true);
        target.addFqdn("target.example.test");
        ServerFactory.save(target);
        TestUtils.flushAndClearSession();

        String resultMsg = """
                ansible_|-run_|-ansible.playbooks:
                  changes:
                    ret:
                      plays:
                        - tasks:
                            - hosts:
                                localhost: {}
                        - tasks:
                            - hosts:
                                target.example.test: {}
                                unregistered-host: {}
                """;

        PlaybookAction action = createPlaybookAction("/root/lab/inventory.ini");
        ServerAction sa = createServerAction(controlNode, resultMsg);

        String output = new PlaybookActionFormatter(action).getTargetedSystems(sa, user);
        assertTrue(output.contains("<a href=\"/rhn/systems/details/Overview.do?sid=" + target.getId() + "\">"));
        assertTrue(output.contains("localhost"));
        assertTrue(output.contains("unregistered-host"));
    }

    @Test
    public void testGetTargetedSystemsToleratesEmptyChanges() throws Exception {
        Server controlNode = ServerFactoryTest.createTestServer(user, true);

        String resultMsg = """
                ansible_|-run_|-ansible.playbooks:
                  changes: {}
                  comment: Module function ansible.playbooks executed
                  result: false
                """;

        PlaybookAction action = createPlaybookAction("/root/lab/missing-inventory.ini");
        ServerAction sa = createServerAction(controlNode, resultMsg);

        String output = new PlaybookActionFormatter(action).getTargetedSystems(sa, user);
        assertEquals("", output);
        assertFalse(output.contains("NullPointerException"));
    }

    @Test
    public void testGetTargetedSystemsToleratesNonYamlReturn() throws Exception {
        Server controlNode = ServerFactoryTest.createTestServer(user, true);
        PlaybookAction action = createPlaybookAction("");
        ServerAction sa = createServerAction(controlNode, "ERROR! Syntax error in playbook");

        String output = new PlaybookActionFormatter(action).getTargetedSystems(sa, user);
        assertEquals("", output);
    }
}
