/*
 * Copyright (c) 2017 SUSE LLC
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
package com.redhat.rhn.frontend.xmlrpc.image;

import static com.redhat.rhn.testing.ImageTestUtils.createActivationKey;
import static com.redhat.rhn.testing.ImageTestUtils.createImageInfo;
import static com.redhat.rhn.testing.ImageTestUtils.createImageInfoCustomDataValue;
import static com.redhat.rhn.testing.ImageTestUtils.createImagePackage;
import static com.redhat.rhn.testing.ImageTestUtils.createImageProfile;
import static com.redhat.rhn.testing.ImageTestUtils.createImageStore;
import static com.redhat.rhn.testing.ImageTestUtils.createKiwiImageProfile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.redhat.rhn.common.conf.Config;
import com.redhat.rhn.common.conf.ConfigDefaults;
import com.redhat.rhn.common.db.datasource.DataResult;
import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.channel.Channel;
import com.redhat.rhn.domain.channel.ChannelFactoryTest;
import com.redhat.rhn.domain.errata.Errata;
import com.redhat.rhn.domain.errata.ErrataFactory;
import com.redhat.rhn.domain.errata.ErrataFactoryTest;
import com.redhat.rhn.domain.image.ImageInfo;
import com.redhat.rhn.domain.image.ImageInfoFactory;
import com.redhat.rhn.domain.image.ImageOverview;
import com.redhat.rhn.domain.image.ImageProfile;
import com.redhat.rhn.domain.image.ImageStore;
import com.redhat.rhn.domain.image.ImageStoreFactory;
import com.redhat.rhn.domain.org.CustomDataKey;
import com.redhat.rhn.domain.org.CustomDataKeyTest;
import com.redhat.rhn.domain.rhnpackage.Package;
import com.redhat.rhn.domain.rhnpackage.PackageTest;
import com.redhat.rhn.domain.server.MinionServer;
import com.redhat.rhn.domain.server.MinionServerFactoryTest;
import com.redhat.rhn.domain.server.ServerFactory;
import com.redhat.rhn.domain.token.ActivationKey;
import com.redhat.rhn.domain.user.UserFactory;
import com.redhat.rhn.frontend.dto.ErrataOverview;
import com.redhat.rhn.frontend.dto.ScheduledAction;
import com.redhat.rhn.frontend.xmlrpc.BaseHandlerTestCase;
import com.redhat.rhn.frontend.xmlrpc.EntityExistsFaultException;
import com.redhat.rhn.frontend.xmlrpc.EntityNotExistsFaultException;
import com.redhat.rhn.frontend.xmlrpc.InvalidParameterException;
import com.redhat.rhn.manager.action.ActionManager;
import com.redhat.rhn.manager.entitlement.EntitlementManager;
import com.redhat.rhn.manager.errata.cache.ErrataCacheManager;
import com.redhat.rhn.manager.system.entitling.SystemEntitlementManager;
import com.redhat.rhn.manager.system.entitling.SystemEntitler;
import com.redhat.rhn.manager.system.entitling.SystemUnentitler;
import com.redhat.rhn.taskomatic.TaskomaticApi;
import com.redhat.rhn.taskomatic.TaskomaticApiException;
import com.redhat.rhn.testing.ImageTestUtils;
import com.redhat.rhn.testing.TestUtils;

import com.suse.manager.webui.services.impl.SaltSSHService;
import com.suse.manager.webui.services.impl.SaltService;
import com.suse.manager.webui.services.impl.runner.MgrUtilRunner;
import com.suse.salt.netapi.datatypes.target.MinionList;

import org.jmock.Expectations;
import org.jmock.Mockery;
import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.jmock.junit5.JUnit5Mockery;
import org.jmock.lib.concurrent.Synchroniser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@ExtendWith(JUnit5Mockery.class)
public class ImageInfoHandlerTest extends BaseHandlerTestCase {

    private ImageInfoHandler handler;

    @RegisterExtension
    protected final Mockery context = new JUnit5Mockery() {{
        setThreadingPolicy(new Synchroniser());
    }};

    private static TaskomaticApi taskomaticApi;
    private SaltService saltServiceMock;
    private SystemEntitlementManager systemEntitlementManager;

    @BeforeEach
    public void setUp() throws Exception {
        context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
        Config.get().setBoolean(ConfigDefaults.KIWI_OS_IMAGE_BUILDING_ENABLED, "true");
        saltServiceMock = context.mock(SaltService.class);
        systemEntitlementManager = new SystemEntitlementManager(
                new SystemUnentitler(saltServiceMock), new SystemEntitler(saltServiceMock)
        );
        handler = new ImageInfoHandler(saltServiceMock);
        context.checking(new Expectations() {{
            allowing(saltServiceMock).refreshPillar(with(any(MinionList.class)));
            allowing(saltServiceMock).removeFile(
                with(equal(Paths.get(String.format("/srv/www/os-images/%d/testimg.tgz", admin.getOrg().getId())))));
            will(returnValue(Optional.of(true)));
        }});
    }

    @Test
    public final void testimportContainerImage() throws Exception {
        ImageInfoFactory.setTaskomaticApi(getTaskomaticApi());

        MinionServer server = ImageTestUtils.createBuildHost(systemEntitlementManager, admin);
        ImageStore store = createImageStore("registry.reg", admin);
        ActivationKey ak = createActivationKey(admin);

        DataResult<ScheduledAction> dr = ActionManager.recentlyScheduledActions(admin, null, 30);
        int preScheduleSize = dr.size();

        long ret = handler.importContainerImage(admin, "my-external-image", "1.0",
                server.getId().intValue(), store.getLabel(), ak.getKey(), TestUtils.getNow());
        assertTrue(ret > 0);

        Optional<ImageInfo> info = ImageInfoFactory
                .lookupByName("my-external-image", "1.0", store);
        assertTrue(info.isPresent());

        dr = ActionManager.recentlyScheduledActions(admin, null, 30);
        assertEquals(1, dr.size() - preScheduleSize);
        assertEquals("Inspect an Image", dr.get(0).getTypeName());

        try {
            handler.importContainerImage(admin, "my-external-image", "1.0",
                    server.getId().intValue(), store.getLabel(), ak.getKey(), TestUtils.getNow());
            fail("Overwriting image.");
        }
        catch (IllegalArgumentException e) {
            assertEquals("Image already exists.", e.getMessage());
        }

        ImageInfoFactory.delete(info.get(), saltServiceMock);
        ret = handler.importContainerImage(admin, "my-external-image", "1.0",
                server.getId().intValue(), store.getLabel(), "", TestUtils.getNow());
        assertTrue(ret > 0);
    }

    @Test
    public final void testScheduleContainerImageBuild() throws Exception {
        ImageInfoFactory.setTaskomaticApi(getTaskomaticApi());

        MinionServer server = MinionServerFactoryTest.createTestMinionServer(admin);
        systemEntitlementManager.addEntitlementToServer(server, EntitlementManager.CONTAINER_BUILD_HOST);
        ImageStore store = createImageStore("registry.reg", admin);
        ActivationKey ak = createActivationKey(admin);
        ImageProfile prof = createImageProfile("myprofile", store, ak, admin);

        DataResult<ScheduledAction> dr = ActionManager.recentlyScheduledActions(admin, null, 30);
        int preScheduleSize = dr.size();

        long ret = handler.scheduleImageBuild(admin, prof.getLabel(), "1.0.0",
                server.getId().intValue(), TestUtils.getNow());
        assertTrue(ret > 0);

        dr = ActionManager.recentlyScheduledActions(admin, null, 30);
        assertEquals(1, dr.size() - preScheduleSize);
        assertEquals("Build an Image Profile", dr.get(0).getTypeName());
    }

    @Test
    public final void testScheduleOSImageBuild() throws Exception {
        ImageInfoFactory.setTaskomaticApi(getTaskomaticApi());
        MgrUtilRunner.ExecResult mockResult = new MgrUtilRunner.ExecResult();
        context.checking(new Expectations() {{
                allowing(saltServiceMock).generateSSHKey(with(equal(SaltSSHService.SSH_KEY_PATH)),
                        with(equal(SaltSSHService.SUMA_SSH_PUB_KEY)));
                will(returnValue(Optional.of(mockResult)));
        }});

        MinionServer server = MinionServerFactoryTest.createTestMinionServer(admin);
        server.setServerArch(ServerFactory.lookupServerArchByLabel("x86_64-redhat-linux"));
        ServerFactory.save(server);
        systemEntitlementManager.addEntitlementToServer(server, EntitlementManager.OSIMAGE_BUILD_HOST);
        ActivationKey ak = createActivationKey(admin);
        ImageProfile prof = createKiwiImageProfile("myprofile", ak, admin);

        DataResult<ScheduledAction> dr = ActionManager.recentlyScheduledActions(admin, null, 30);
        int preScheduleSize = dr.size();

        long ret = handler.scheduleImageBuild(admin, prof.getLabel(), "1.0.0",
                server.getId().intValue(), TestUtils.getNow());
        assertTrue(ret > 0);

        dr = ActionManager.recentlyScheduledActions(admin, null, 30);
        assertEquals(1, dr.size() - preScheduleSize);
        assertEquals("Build an Image Profile", dr.get(0).getTypeName());
    }

    @Test
    public final void testListImages() {
        ImageStore store = createImageStore("registry.reg", admin);
        createImageInfo("myimage", "1.0.0", store, admin);
        createImageInfo("myimage", "2.0.0", store, admin);

        List<ImageInfo> listInfo = handler.listImages(admin);
        assertEquals(2, listInfo.size());
    }

    @Test
    public final void testGetImageDetails() {
        ImageStore store = createImageStore("registry.reg", admin);
        ImageInfo inf1 = createImageInfo("myimage", "1.0.0", store, admin);

        ImageOverview imageOverview = handler.getDetails(admin, inf1.getId().intValue());
        assertEquals(inf1.getVersion(), imageOverview.getVersion());
    }

    @Test
    public final void testGetRelevantErrata() throws Exception {
        Channel channel1 = ChannelFactoryTest.createTestChannel(admin);
        Set<Channel> errataChannels = new HashSet<>();
        errataChannels.add(channel1);

        ImageStore store = createImageStore("registry.reg", admin);

        Errata e = ErrataFactoryTest.createTestErrata(admin.getOrg().getId());
        e.setAdvisoryType(ErrataFactory.ERRATA_TYPE_BUG);
        // Use channel.addErrata() instead of setChannels() to maintain owning side
        channel1.addErrata(e);

        ImageInfo inf1 = createImageInfo("myimage", "1.0.0", store, admin);
        UserFactory.save(admin);

        Package p = e.getPackages().iterator().next();
        ErrataCacheManager.insertImageNeededErrataCache(inf1.getId(), e.getId(), p.getId());

        TestUtils.flushAndClearSession();

        List<ErrataOverview> array = handler.getRelevantErrata(admin, inf1.getId().intValue());
        assertEquals(1, array.size());
        ErrataOverview errata = array.get(0);
        assertEquals(e.getId().intValue(), errata.getId().intValue());
    }

    @Test
    public final void testGetPackages() throws Exception {
        ImageStore store = createImageStore("registry.reg", admin);
        ImageInfo inf1 = createImageInfo("myimage", "1.0.0", store, admin);

        createImagePackage(PackageTest.createTestPackage(admin.getOrg()), inf1);
        createImagePackage(PackageTest.createTestPackage(admin.getOrg()), inf1);

        List<Map<String, Object>> result = handler.listPackages(admin, inf1.getId().intValue());
        assertEquals(2, result.size());
    }

    @Test
    public final void testGetCustomValues() {
        ImageStore store = createImageStore("registry.reg", admin);
        ImageInfo inf1 = createImageInfo("myimage", "1.0.0", store, admin);

        // Create custom data keys for the organization
        CustomDataKey orgKey1 = CustomDataKeyTest.createTestCustomDataKey(admin);
        CustomDataKey orgKey2 = CustomDataKeyTest.createTestCustomDataKey(admin);
        admin.getOrg().addCustomDataKey(orgKey1);
        admin.getOrg().addCustomDataKey(orgKey2);

        createImageInfoCustomDataValue("newvalue1", orgKey1, inf1, admin);
        createImageInfoCustomDataValue("newvalue2", orgKey2, inf1, admin);

        Map<String, String> result = handler.getCustomValues(admin,
                inf1.getId().intValue());
        assertEquals(2, result.size());
        assertEquals("newvalue2", result.get(orgKey2.getLabel()));
        assertEquals("newvalue1", result.get(orgKey1.getLabel()));
    }

    @Test
    public final void testImportOSImage() {
        Integer id1 = handler.importOSImage(admin, "testimg", "1.0.0", "x86_64-redhat-linux").intValue();
        handler.setPillar(admin, id1, Map.of("name1", "val1", "name2", "val2", "size", "10000000000"));
        handler.addImageFile(admin, id1, "testimg.tgz", "bundle", false);

        try {
            handler.addImageFile(admin, id1, "testimg.tgz", "bundle", false);
            fail("Add existing file.");
        }
        catch (EntityExistsFaultException e) {
            assertEquals("Entity already exists: testimg.tgz", e.getMessage());
        }

        Integer id2 = handler.importOSImage(admin, "testimg", "1.0.0", "x86_64-redhat-linux").intValue();

        ImageOverview details1 = handler.getDetails(admin, id1);
        assertEquals("testimg.tgz", details1.getImageFiles().iterator().next().getFile());
        assertEquals(1, (int)details1.getCurrRevisionNum());

        Map<String, Object> pillar1 = handler.getPillar(admin, id1);
        assertEquals("val1", pillar1.get("name1"));
        assertEquals("10000000000", pillar1.get("size"));

        // image size is stored as Long, but sent through the xml-rpc API as String
        Optional<ImageInfo> info = ImageInfoFactory.lookupById(id1.longValue());
        assertEquals(10000000000L, info.get().getPillar().getPillar().get("size"));


        ImageOverview details2 = handler.getDetails(admin, id2);
        System.out.println("details" + details2.getCurrRevisionNum());
        assertEquals(2, (int)details2.getCurrRevisionNum());

        Map<String, Object> pillar2 = handler.getPillar(admin, id2);
        assertTrue(pillar2.isEmpty());

        try {
            handler.deleteImageFile(admin, id2, "testimg.tgz");
            fail("Delete file attached to different image.");
        }
        catch (EntityNotExistsFaultException e) {
            assertEquals("testimg.tgz", e.getMessage());
        }

        handler.deleteImageFile(admin, id1, "testimg.tgz");

        try {
            handler.deleteImageFile(admin, id1, "testimg.tgz");
            fail("Delete file second time.");
        }
        catch (EntityNotExistsFaultException e) {
            assertEquals("testimg.tgz", e.getMessage());
        }


    }


    @Test
    public final void testImportOSImageToCustomStore() {
        ImageStore store = ImageStoreFactory.createOSImageStore("custom", admin.getOrg());
        TestUtils.flushSession();

        Integer id = handler.importOSImage(admin, "customimg", "1.0.0", "x86_64-redhat-linux", "custom")
                .intValue();

        ImageInfo info = ImageInfoFactory.lookupById(id.longValue()).orElseThrow();
        assertEquals(store, info.getStore());
    }

    @Test
    public final void testImageFilesAreScopedToStore() {
        ImageStoreFactory.createOSImageStore("store1", admin.getOrg());
        ImageStoreFactory.createOSImageStore("store2", admin.getOrg());
        TestUtils.flushSession();

        Integer id1 = handler.importOSImage(admin, "img1", "1.0.0", "x86_64-redhat-linux", "store1")
                .intValue();
        Integer id2 = handler.importOSImage(admin, "img2", "1.0.0", "x86_64-redhat-linux", "store2")
                .intValue();

        context.checking(new Expectations() {{
            allowing(saltServiceMock).removeFile(with(any(Path.class)));
            will(returnValue(Optional.of(true)));
        }});

        handler.addImageFile(admin, id1, "same.tgz", "bundle", false);
        // the same file name is free in another store
        handler.addImageFile(admin, id2, "same.tgz", "bundle", false);
        // but not twice in the same store
        assertThrows(EntityExistsFaultException.class,
                () -> handler.addImageFile(admin, id2, "same.tgz", "bundle", false));

        handler.deleteImageFile(admin, id2, "same.tgz");

        ImageInfo image1 = ImageInfoFactory.lookupById(id1.longValue()).orElseThrow();
        ImageInfo image2 = ImageInfoFactory.lookupById(id2.longValue()).orElseThrow();
        assertTrue(image1.getImageFiles().stream().anyMatch(f -> "same.tgz".equals(f.getFile())));
        assertTrue(image2.getImageFiles().isEmpty());
    }

    @Test
    public final void testAddImageFileRejectsImageWithoutOSStore() {
        ImageInfo image = createImageInfo("noStoreImg", "1.0.0", admin);
        image.setStore(null);
        TestUtils.flushSession();

        assertThrows(InvalidParameterException.class,
                () -> handler.addImageFile(admin, image.getId().intValue(), "x.tgz", "bundle", false));
    }

    @Test
    public final void testImportOSImageRejectsRegistryStore() {
        ImageStore store = createImageStore("registry.reg", admin);

        assertThrows(InvalidParameterException.class, () -> handler.importOSImage(admin, "customimg",
                "1.0.0", "x86_64-redhat-linux", store.getLabel()));
    }

    @Test
    public final void testImportOSImageUsesDefaultStore() {
        Integer id = handler.importOSImage(admin, "defaultimg", "1.0.0", "x86_64-redhat-linux")
                .intValue();

        ImageStore defaultStore = ImageStoreFactory.lookupDefaultOSImageStore(admin.getOrg()).orElseThrow();
        ImageInfo info = ImageInfoFactory.lookupById(id.longValue()).orElseThrow();
        assertEquals(defaultStore, info.getStore());
    }


    private TaskomaticApi getTaskomaticApi() throws TaskomaticApiException {
        if (taskomaticApi == null) {
            taskomaticApi = context.mock(TaskomaticApi.class);
            context.checking(new Expectations() {
                {
                    allowing(taskomaticApi)
                            .scheduleActionExecution(with(any(Action.class)));
                }
            });
        }

        return taskomaticApi;
    }
}
