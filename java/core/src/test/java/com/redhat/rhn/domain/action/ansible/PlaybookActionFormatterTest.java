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
package com.redhat.rhn.domain.action.ansible;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.redhat.rhn.domain.action.ActionFactoryTest;
import com.redhat.rhn.domain.action.ActionTypeEnum;
import com.redhat.rhn.domain.action.server.ServerAction;
import com.redhat.rhn.domain.action.server.ServerActionTest;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.testing.BaseTestCaseWithUser;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Comparator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tests for {@link PlaybookActionFormatter}.
 */
public class PlaybookActionFormatterTest extends BaseTestCaseWithUser {

    private static final String INVENTORY = "/root/inventory.ini";
    private static final String STATE_ID = "module_|-run_ansible_playbook_|-ansible.playbooks_|-run:\n";

    private PlaybookActionFormatter formatter;
    private ServerAction serverAction;

    @BeforeEach
    public void setUp() throws Exception {
        PlaybookAction action = (PlaybookAction) ActionFactoryTest.createAction(user, ActionTypeEnum.TYPE_PLAYBOOK);
        PlaybookActionDetails details = new PlaybookActionDetails();
        details.setInventoryPath(INVENTORY);
        details.setPlaybookPath("/root/playbook.yml");
        action.setDetails(details);
        serverAction = ServerActionTest.createServerAction(ServerFactoryTest.createTestServer(user, true), action);
        formatter = new PlaybookActionFormatter(action);
    }

    /**
     * A playbook scheduled in test mode, or one whose module call failed, stores no playbook return.
     */
    @Test
    public void testGetTargetedSystemsWithoutPlaybookReturn() {
        serverAction.setResultMsg(STATE_ID +
                "  name: ansible.playbooks\n" +
                "  changes: {}\n" +
                "  comment: Module function ansible.playbooks is set to execute\n" +
                "  result: null\n");

        assertEquals("<b>" + INVENTORY + ":</b>", formatter.getTargetedSystems(serverAction, user));
    }

    /**
     * Hosts are read from every play, not only from the first one.
     */
    @Test
    public void testGetTargetedSystemsFromAllPlays() {
        Server first = createServerWithFqdn("first.example.test");
        Server second = createServerWithFqdn("second.example.test");
        serverAction.setResultMsg(STATE_ID +
                "  name: ansible.playbooks\n" +
                "  changes:\n" +
                "    ret:\n" +
                "      plays:\n" +
                "      - play: {name: first play}\n" +
                "        tasks:\n" +
                "        - task: {name: ping}\n" +
                "          hosts: {first.example.test: {}, localhost: {}}\n" +
                "      - play: {name: second play}\n" +
                "        tasks:\n" +
                "        - task: {name: ping}\n" +
                "          hosts: {second.example.test: {}}\n" +
                "  result: true\n");

        String expected = Stream.of(first, second)
                .sorted(Comparator.comparing(Server::getName))
                .map(s -> "<a href=\"/rhn/systems/details/Overview.do?sid=" + s.getId() + "\">" + s.getName() + "</a>")
                .collect(Collectors.joining("</br>", "<b>" + INVENTORY + ":</b></br>", ""));
        assertEquals(expected, formatter.getTargetedSystems(serverAction, user));
    }

    private Server createServerWithFqdn(String fqdn) {
        Server server = ServerFactoryTest.createTestServer(user, true);
        server.addFqdn(fqdn);
        ServerFactory.save(server);
        return server;
    }
}
