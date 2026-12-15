/*
 * Copyright (c) 2020 SUSE LLC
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

package com.suse.manager.webui.controllers.utils;

import static java.util.Optional.of;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.conf.ConfigDefaults;
import com.redhat.rhn.domain.role.RoleFactory;
import com.redhat.rhn.domain.server.Server;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.server.ServerFactoryTest;
import com.redhat.rhn.domain.token.ActivationKey;
import com.redhat.rhn.domain.token.ActivationKeyTest;
import com.redhat.rhn.manager.token.ActivationKeyManager;
import com.redhat.rhn.testing.TestUtils;

import com.suse.manager.webui.controllers.bootstrap.BootstrapResult;
import com.suse.manager.webui.controllers.bootstrap.RegularMinionBootstrapper;
import com.suse.manager.webui.services.impl.SaltSSHService;
import com.suse.manager.webui.services.impl.SaltService.KeyStatus;
import com.suse.manager.webui.services.impl.runner.MgrUtilRunner;
import com.suse.manager.webui.utils.gson.BootstrapHostsJson;
import com.suse.manager.webui.utils.gson.BootstrapParameters;
import com.suse.salt.netapi.calls.wheel.Key;
import com.suse.salt.netapi.errors.JsonParsingError;
import com.suse.salt.netapi.errors.SaltError;
import com.suse.salt.netapi.results.Result;
import com.suse.salt.netapi.utils.Xor;

import com.google.gson.JsonPrimitive;

import org.jmock.Expectations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Tests for bootstrapping regular minions.
 */
public class RegularMinionBootstrapperTest extends AbstractMinionBootstrapperTestBase {

    @BeforeEach
    public void setUp() throws Exception {
        bootstrapper = new RegularMinionBootstrapper(saltServiceMock, saltServiceMock, paygManager, attestationManager);
    }

    /**
     * This test verifies that bootstrap fails and keys are deleted when the low-level
     * method that daes bootstrapping fails.
     *
     * @throws Exception if something goes wrong
     */
    @Test
    public void testKeysDeletedAfterFailure() throws Exception {
        BootstrapHostsJson input = mockStandardInput();
        setEmptyActivationKeys(input);

        Key.Pair keyPair = mockKeyPair();

        context().checking(new Expectations() {{
            allowing(saltServiceMock).keyExists("myhost", KeyStatus.ACCEPTED, KeyStatus.DENIED, KeyStatus.REJECTED);
            will(returnValue(false));
            allowing(saltServiceMock).keyExists("myhost", KeyStatus.UNACCEPTED);
            will(returnValue(false));

            allowing(saltServiceMock).generateKeysAndAccept("myhost", false);
            will(returnValue(keyPair));

            MgrUtilRunner.ExecResult mockResult = new MgrUtilRunner.SshKeygenResult("key", "pubkey");
            allowing(saltServiceMock).generateSSHKey(SaltSSHService.SSH_KEY_PATH, SaltSSHService.SUMA_SSH_PUB_KEY);
            will(returnValue(of(mockResult)));

            List<String> bootstrapMods = bootstrapMods();
            Map<String, Object> pillarData = createPillarData(Optional.empty(), Optional.empty());

            // return failure when calling low-level bootstrap
            allowing(saltServiceMock).bootstrapMinion(with(any(BootstrapParameters.class)),
                    with(bootstrapMods), with(pillarData));
            will(returnValue(new Result<>(Xor.left(createGenericSaltError()))));

            // we expect the key to be deleted
            exactly(1).of(saltServiceMock).deleteKey("myhost");
        }});

        BootstrapParameters params = bootstrapper.createBootstrapParams(input);
        BootstrapResult bootstrap = bootstrapper.bootstrap(params, user, getDefaultContactMethod());
        assertFalse(bootstrap.isSuccess());
    }

    /**
     * A system that is re-registered with a reactivation key, for instance after it has been reinstalled or
     * migrated, still has a salt key on the master. Bootstrap must not be refused in that case, and the stale
     * key has to be dropped so that a fresh key pair is generated and handed to the minion. Otherwise
     * generateKeysAndAccept() finds the accepted key and returns nothing, and the reinstalled minion keeps
     * its own key, which the master then denies.
     *
     * @throws Exception if something goes wrong
     */
    @Test
    public void testStaleKeyDeletedWhenReactivating() throws Exception {
        user.addPermanentRole(RoleFactory.ORG_ADMIN);
        ActivationKey reactKey = ActivationKeyTest.createTestActivationKey(user);

        BootstrapHostsJson input = mockStandardInput();
        setNoActivationKeyAndReactivationKey(input, reactKey);
        Key.Pair keyPair = mockKeyPair();

        context().checking(new Expectations() {{
            // a key for this host is already present on the master
            allowing(saltServiceMock).keyExists("myhost", KeyStatus.ACCEPTED, KeyStatus.DENIED, KeyStatus.REJECTED);
            will(returnValue(true));
            allowing(saltServiceMock).keyExists("myhost", KeyStatus.UNACCEPTED);
            will(returnValue(false));

            allowing(saltServiceMock).generateKeysAndAccept("myhost", false);
            will(returnValue(keyPair));

            MgrUtilRunner.ExecResult mockResult = new MgrUtilRunner.SshKeygenResult("key", "pubkey");
            allowing(saltServiceMock).generateSSHKey(SaltSSHService.SSH_KEY_PATH, SaltSSHService.SUMA_SSH_PUB_KEY);
            will(returnValue(of(mockResult)));

            List<String> bootstrapMods = bootstrapMods();
            Map<String, Object> pillarData = createPillarData(Optional.empty(), Optional.of(reactKey));
            allowing(saltServiceMock).bootstrapMinion(with(any(BootstrapParameters.class)),
                    with(bootstrapMods), with(pillarData));
            Object sshResult = createSuccessResult();
            will(returnValue(new Result<>(Xor.right(sshResult))));

            // we expect the stale key to be deleted before the new one is generated
            exactly(1).of(saltServiceMock).deleteKey("myhost");
        }});

        BootstrapParameters params = bootstrapper.createBootstrapParams(input);
        assertTrue(bootstrapper.bootstrap(params, user, getDefaultContactMethod()).isSuccess());
    }

    /**
     * Reactivating a system that has no salt key on the master must leave the keys alone.
     *
     * @throws Exception if something goes wrong
     */
    @Test
    public void testNoKeyDeletedWhenReactivatingWithoutExistingKey() throws Exception {
        user.addPermanentRole(RoleFactory.ORG_ADMIN);
        ActivationKey reactKey = ActivationKeyTest.createTestActivationKey(user);

        BootstrapHostsJson input = mockStandardInput();
        setNoActivationKeyAndReactivationKey(input, reactKey);
        Key.Pair keyPair = mockKeyPair();

        context().checking(new Expectations() {{
            allowing(saltServiceMock).keyExists("myhost", KeyStatus.ACCEPTED, KeyStatus.DENIED, KeyStatus.REJECTED);
            will(returnValue(false));
            allowing(saltServiceMock).keyExists("myhost", KeyStatus.UNACCEPTED);
            will(returnValue(false));

            allowing(saltServiceMock).generateKeysAndAccept("myhost", false);
            will(returnValue(keyPair));

            MgrUtilRunner.ExecResult mockResult = new MgrUtilRunner.SshKeygenResult("key", "pubkey");
            allowing(saltServiceMock).generateSSHKey(SaltSSHService.SSH_KEY_PATH, SaltSSHService.SUMA_SSH_PUB_KEY);
            will(returnValue(of(mockResult)));

            List<String> bootstrapMods = bootstrapMods();
            Map<String, Object> pillarData = createPillarData(Optional.empty(), Optional.of(reactKey));
            allowing(saltServiceMock).bootstrapMinion(with(any(BootstrapParameters.class)),
                    with(bootstrapMods), with(pillarData));
            Object sshResult = createSuccessResult();
            will(returnValue(new Result<>(Xor.right(sshResult))));

            // we expect no key to be deleted
            atMost(0).of(saltServiceMock).deleteKey("myhost");
        }});

        BootstrapParameters params = bootstrapper.createBootstrapParams(input);
        assertTrue(bootstrapper.bootstrap(params, user, getDefaultContactMethod()).isSuccess());
    }

    @Test
    public void testIncompatibleActivationKeys() throws Exception {
        ActivationKey key = ActivationKeyTest.createTestActivationKey(user);
        key.setContactMethod(ServerFactory.findContactMethodByLabel("ssh-push"));
        super.testIncompatibleActivationKeysBase(key);
    }

    @Test
    public void testIncompatibleActivationKeysTunnel() throws Exception {
        ActivationKey key = ActivationKeyTest.createTestActivationKey(user);
        key.setContactMethod(ServerFactory.findContactMethodByLabel("ssh-push-tunnel"));
        super.testIncompatibleActivationKeysBase(key);
    }

    @Test
    public void testCompatibleActivationKeys() throws Exception {
        ActivationKey key = ActivationKeyTest.createTestActivationKey(user);
        key.setContactMethod(ServerFactory.findContactMethodByLabel("default"));
        super.testCompatibleActivationKeysBase(key);
    }

    @Test
    public void testCompatibleActivationKeysAndReactivation() throws Exception {
        user.addPermanentRole(RoleFactory.ORG_ADMIN);
        ServerFactoryTest.createTestServer(user);
        ActivationKey key = ActivationKeyManager.getInstance().createNewActivationKey(user, "");
        ActivationKey reactkey = ActivationKeyTest.createTestActivationKey(user);

        key.setContactMethod(ServerFactory.findContactMethodByLabel("default"));
        super.testCompatibleActivationKeysBase(key, reactkey);
    }

    @Override
    protected List<String> bootstrapMods() {
        return Arrays.asList("certs", "bootstrap");
    }

    /**
     * Tests that the bootstrap succeeds when the given proxy FQDN is a registered FQDN of
     * the selected proxy.
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBootstrapSucceedsWithMatchingProxyFqdn() throws Exception {
        Server proxy = ServerFactoryTest.createTestProxyServer(user, true);
        String proxyFqdn = "parent-" + TestUtils.randomString() + ".example.com";
        proxy.addFqdn(proxyFqdn);
        ServerFactory.save(proxy);

        mockSuccessfulBootstrap();

        BootstrapParameters params = new BootstrapParameters("myhost", Optional.of(6022), "myuser",
                Optional.of("mypassword"), Collections.emptyList(), Optional.empty(), true,
                Optional.of(proxy.getId()));
        params.setProxyFqdn(of(proxyFqdn));

        assertTrue(bootstrapper.bootstrap(params, user, getDefaultContactMethod()).isSuccess());
    }

    /**
     * Tests that the bootstrap succeeds when a direct connection (proxy id 0) is combined
     * with the Uyuni server's own FQDN.
     * @throws Exception if anything goes wrong
     */
    @Test
    public void testBootstrapSucceedsWithServerFqdnForDirectConnection() throws Exception {
        mockSuccessfulBootstrap();

        BootstrapParameters params = new BootstrapParameters("myhost", Optional.of(6022), "myuser",
                Optional.of("mypassword"), Collections.emptyList(), Optional.empty(), true,
                Optional.of(0L));
        params.setProxyFqdn(of(ConfigDefaults.get().getJavaHostname()));

        assertTrue(bootstrapper.bootstrap(params, user, getDefaultContactMethod()).isSuccess());
    }

    /**
     * Mock the salt interactions of a successful bootstrap.
     * @throws Exception if mocking fails
     */
    private void mockSuccessfulBootstrap() throws Exception {
        Key.Pair keyPair = mockKeyPair();
        context().checking(new Expectations() {{
            allowing(saltServiceMock).keyExists("myhost", KeyStatus.ACCEPTED, KeyStatus.DENIED, KeyStatus.REJECTED);
            will(returnValue(false));
            allowing(saltServiceMock).keyExists("myhost", KeyStatus.UNACCEPTED);
            will(returnValue(false));

            allowing(saltServiceMock).generateKeysAndAccept("myhost", false);
            will(returnValue(keyPair));

            MgrUtilRunner.ExecResult mockResult = new MgrUtilRunner.SshKeygenResult("key", "pubkey");
            allowing(saltServiceMock).generateSSHKey(SaltSSHService.SSH_KEY_PATH, SaltSSHService.SUMA_SSH_PUB_KEY);
            will(returnValue(of(mockResult)));

            allowing(saltServiceMock).bootstrapMinion(with(any(BootstrapParameters.class)),
                    with(bootstrapMods()), with(any(Map.class)));
            will(returnValue(new Result<>(Xor.right(createSuccessResult()))));

            atMost(0).of(saltServiceMock).deleteKey("myhost");
        }});
    }

    @Override
    protected String getDefaultContactMethod() {
        return ContactMethodUtil.getRegularMinionDefault();
    }

    @Override
    protected Map<String, Object> createPillarData(Optional<ActivationKey> key, Optional<ActivationKey> reactKey) {
        Map<String, Object> pillarData = new HashMap<>();
        key.ifPresent(k -> ActivationKeyManager.getInstance().findAll(user)
        .stream()
        .filter(ak -> k.getKey().equals(ak.getKey()))
        .findFirst()
        .ifPresent(ak -> pillarData.put("activation_key", ak.getKey())));
        pillarData.put("mgr_server", ConfigDefaults.get().getJavaHostname());
        pillarData.put("mgr_origin_server", ConfigDefaults.get().getJavaHostname());
        pillarData.put("contact_method", key
                .map(k -> k.getContactMethod().getLabel())
                .orElse(getDefaultContactMethod()));
        pillarData.put("minion_id", "myhost");
        pillarData.put("minion_pub", "pubKey");
        pillarData.put("minion_pem", "privKey");
        pillarData.put("mgr_sudo_user", "root");
        reactKey.ifPresent(k -> pillarData.put("management_key", k.getKey()));
        return pillarData;
    }

    private void setNoActivationKeyAndReactivationKey(BootstrapHostsJson input, ActivationKey reactKey) {
        context().checking(new Expectations() {{
            allowing(input).getActivationKeys();
            will(returnValue(Collections.emptyList()));
            allowing(input).getFirstActivationKey();
            will(returnValue(Optional.empty()));
            allowing(input).maybeGetReactivationKey();
            will(returnValue(Optional.of(reactKey.getKey())));
        }});
    }

    private SaltError createGenericSaltError() {
        return new JsonParsingError(
                new JsonPrimitive("salt error."),
                new Exception("exception causing the error."));
    }
}
