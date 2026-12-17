/*
 * Copyright (c) 2016 SUSE LLC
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
package com.suse.manager.reactor.messaging;

import static com.suse.manager.webui.services.SaltConstants.SALT_CONFIG_STATES_DIR;
import static com.suse.manager.webui.services.SaltConstants.SALT_SERVER_STATE_FILE_PREFIX;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.org.OrgFactory;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.ServerGroup;
import com.redhat.rhn.domain.server.ServerGroupFactory;
import com.redhat.rhn.domain.state.ServerStateRevision;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.IsolatedSaltPath;
import com.redhat.rhn.testing.SaltDirectoryType;
import com.redhat.rhn.testing.ServerGroupTestUtils;
import com.redhat.rhn.testing.UseIsolatedSaltDirectories;

import com.suse.manager.webui.services.SaltStateGeneratorService;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Test for {@link RefreshGeneratedSaltFilesEventMessageAction}
 */
@UseIsolatedSaltDirectories
public class RefreshGeneratedSaltFilesEventMessageActionTest extends BaseTestCaseWithUser {

    @IsolatedSaltPath(directory = SaltDirectoryType.STATE_FILES)
    protected Path stateFilesPath;

    @IsolatedSaltPath(directory = SaltDirectoryType.TEMPORARY)
    protected Path temporaryPath;

    @Test
    public void testDoExecute() throws Exception {
        MinionServer server = MinionServerFactoryTest.createTestMinionServer(user);
        // create a group to make sure we have at least one
        ServerGroupTestUtils.createManaged(user);

        ServerStateRevision serverRev = new ServerStateRevision();
        serverRev.setServer(server);
        SaltStateGeneratorService.INSTANCE.generateConfigState(serverRev);

        assertTrue(Files.exists(stateFilesPath.resolve(SALT_CONFIG_STATES_DIR)
                .resolve(SALT_SERVER_STATE_FILE_PREFIX + server.getMachineId() + ".sls")));

        RefreshGeneratedSaltFilesEventMessageAction action = new RefreshGeneratedSaltFilesEventMessageAction();
        action.execute(new RefreshGeneratedSaltFilesEventMessage());

        Path customPath = stateFilesPath.resolve(SALT_CONFIG_STATES_DIR);
        assertTrue(Files.exists(customPath.resolve(
                SALT_SERVER_STATE_FILE_PREFIX + server.getMachineId() + ".sls")));

        checkAssertions();
    }

    @Test
    public void testDoExecuteNoCustomDir() throws Exception {
        // no /srv/susemanager/salt/custom
        Files.deleteIfExists(stateFilesPath.resolve(SALT_CONFIG_STATES_DIR));
        assertFalse(Files.exists(stateFilesPath.resolve(SALT_CONFIG_STATES_DIR)));

        RefreshGeneratedSaltFilesEventMessageAction action = new RefreshGeneratedSaltFilesEventMessageAction();
        action.execute(new RefreshGeneratedSaltFilesEventMessage());

        checkAssertions();
    }

    private void checkAssertions() throws IOException {

        Path customPath = stateFilesPath.resolve(SALT_CONFIG_STATES_DIR);
        for (Org org : OrgFactory.lookupAllOrgs()) {
            assertTrue(Files.exists(customPath.resolve(
                    "org_" + user.getOrg().getId() + ".sls")));

            for (ServerGroup group : ServerGroupFactory.listManagedGroups(org)) {
                assertTrue(Files.exists(customPath.resolve(
                        "group_" + group.getId() + ".sls")));
            }
        }

        assertFalse(Files.newDirectoryStream(temporaryPath).iterator().hasNext());
    }

}
