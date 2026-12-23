/*
 * Copyright (c) 2017--2021 SUSE LLC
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
package com.redhat.rhn.domain.image;

import static com.redhat.rhn.testing.ImageTestUtils.createCredentials;
import static com.redhat.rhn.testing.ImageTestUtils.createImageFile;
import static com.redhat.rhn.testing.ImageTestUtils.createImageInfo;
import static com.redhat.rhn.testing.ImageTestUtils.createImageStore;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.domain.credentials.RegistryCredentials;
import com.redhat.rhn.domain.kickstart.KickstartTestUtils;
import com.redhat.rhn.domain.org.Org;
import com.redhat.rhn.domain.org.OrgFactory;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.TestUtils;
import com.redhat.rhn.testing.UserTestUtils;

import com.suse.manager.webui.services.TestSaltApi;
import com.suse.manager.webui.services.iface.SaltApi;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class ImageStoreFactoryTest extends BaseTestCaseWithUser {

    @BeforeEach
    public void setUp() throws Exception {
        KickstartTestUtils.setupTestConfiguration(user);
    }

    @Test
    public void testPermanentOsImageStoreExists() {
        Optional<ImageStore> osImgStoreOpt = ImageStoreFactory
                .lookupBylabelAndOrg(ImageStoreFactory.DEFAULT_OS_IMAGE_STORE_LABEL, user.getOrg());

        assertTrue(osImgStoreOpt.isPresent());
        ImageStore osImgStore = osImgStoreOpt.get();

        assertEquals(ImageStoreFactory.TYPE_OS_IMAGE, osImgStore.getStoreType());
        assertEquals(user.getOrg().getId() + "/", osImgStore.getUri());
        assertTrue(ImageStoreFactory.isDefaultOSImageStore(osImgStore));
        assertEquals(osImgStore, ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow());

        Org newOrg = UserTestUtils.createOrg("My New Org");

        osImgStoreOpt = ImageStoreFactory
                .lookupBylabelAndOrg(ImageStoreFactory.DEFAULT_OS_IMAGE_STORE_LABEL, newOrg);

        assertTrue(osImgStoreOpt.isPresent());
        osImgStore = osImgStoreOpt.get();

        assertEquals(ImageStoreFactory.TYPE_OS_IMAGE, osImgStore.getStoreType());
        assertEquals(newOrg.getId() + "/", osImgStore.getUri());

        // Try to update store (not allowed)
        try {
            ImageStoreFactory.save(osImgStore);
            fail("Updating the default OS Image store should not be allowed.");
        }
        catch (IllegalArgumentException e) {
            assertEquals("Cannot update the default OS Image store", e.getMessage());
        }
    }

    @Test
    public void testIsDefaultOSImageStore() {
        ImageStore defaultStore = ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow();
        assertTrue(ImageStoreFactory.isDefaultOSImageStore(defaultStore));

        ImageStore custom = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        assertFalse(ImageStoreFactory.isDefaultOSImageStore(custom));

        ImageStore registry = createImageStore("mystore", user);
        assertFalse(ImageStoreFactory.isDefaultOSImageStore(registry));

        // Detection is based on the uri, not on the label
        ImageStore defaultLabelCustomUri = new ImageStore();
        defaultLabelCustomUri.setLabel(ImageStoreFactory.DEFAULT_OS_IMAGE_STORE_LABEL);
        defaultLabelCustomUri.setStoreType(ImageStoreFactory.TYPE_OS_IMAGE);
        defaultLabelCustomUri.setOrg(user.getOrg());
        defaultLabelCustomUri.setUri(user.getOrg().getId() + "-custom/");
        assertFalse(ImageStoreFactory.isDefaultOSImageStore(defaultLabelCustomUri));

        ImageStore customLabelDefaultUri = new ImageStore();
        customLabelDefaultUri.setLabel("custom-label");
        customLabelDefaultUri.setStoreType(ImageStoreFactory.TYPE_OS_IMAGE);
        customLabelDefaultUri.setOrg(user.getOrg());
        customLabelDefaultUri.setUri(user.getOrg().getId() + "/");
        assertTrue(ImageStoreFactory.isDefaultOSImageStore(customLabelDefaultUri));

        assertFalse(ImageStoreFactory.isDefaultOSImageStore(null));
    }

    @Test
    public void testLookupDefaultOSImageStoreDoesNotUseLabel() {
        ImageStore defaultStore = ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow();
        defaultStore.setLabel("renamed-default");
        TestUtils.flushSession();

        assertEquals(defaultStore, ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow());
    }

    @Test
    public void testCreateOSImageStore() {
        ImageStore defaultStore = ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow();
        ImageStore store = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        assertEquals("custom", store.getLabel());
        assertEquals(ImageStoreFactory.TYPE_OS_IMAGE, store.getStoreType());
        assertEquals(user.getOrg().getId() + "-custom/", store.getUri());
        assertEquals(user.getOrg(), store.getOrg());
        assertTrue(ImageStoreFactory.lookupBylabelAndOrg("custom", user.getOrg()).isPresent());

        List<String> defaultExtensions = ImageFileTypeFactory.listFileTypes(defaultStore).stream()
                .map(ImageFileType::getExtension)
                .toList();
        List<String> customExtensions = ImageFileTypeFactory.listFileTypes(store).stream()
                .map(ImageFileType::getExtension)
                .toList();
        assertEquals(defaultExtensions, customExtensions);

        ImageFileType raw = ImageFileTypeFactory.lookupFileType(store, ".raw").orElseThrow();
        assertEquals(store, raw.getStore());
        assertFalse(raw.isEnabled());
    }

    @Test
    public void testCreateOSImageStoreCopiesTemplateFileTypes() {
        ImageStore defaultStore = ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow();
        ImageFileType xz = ImageFileTypeFactory.lookupFileType(defaultStore, ".xz").orElseThrow();
        xz.setEnabled(false);
        TestUtils.flushSession();

        ImageStore store = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        assertEquals(22, ImageFileTypeFactory.listFileTypes(store).size());
        assertTrue(ImageFileTypeFactory.lookupFileType(store, ".xz").orElseThrow().isEnabled());
        assertFalse(ImageFileTypeFactory.lookupFileType(defaultStore, ".xz").orElseThrow().isEnabled());
    }

    @Test
    public void testCreateOSImageStoreWithoutDefaultStore() {
        ImageStore defaultStore = ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow();
        HibernateFactory.getSession().remove(defaultStore);
        TestUtils.flushSession();
        assertTrue(ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).isEmpty());

        ImageStore store = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        assertEquals(22, ImageFileTypeFactory.listFileTypes(store).size());
    }

    @Test
    public void testCreateOSImageStoreInvalidLabel() {
        for (String label : List.of("../x", "a/b", "a b", ".hidden", "")) {
            assertThrows(IllegalArgumentException.class,
                    () -> ImageStoreFactory.createOSImageStore(label, user.getOrg()));
        }
        assertThrows(IllegalArgumentException.class,
                () -> ImageStoreFactory.createOSImageStore(null, user.getOrg()));
    }

    @Test
    public void testCreateOSImageStoreDuplicateLabel() {
        ImageStoreFactory.createOSImageStore("duplicate", user.getOrg());
        TestUtils.flushSession();

        assertThrows(IllegalArgumentException.class,
                () -> ImageStoreFactory.createOSImageStore("duplicate", user.getOrg()));
    }

    @Test
    public void testLookupStoreType() {
        ImageStoreType stype = ImageStoreFactory.lookupStoreTypeByLabel("registry").get();
        assertEquals(ImageStoreFactory.TYPE_REGISTRY, stype);

        stype = ImageStoreFactory.lookupStoreTypeByLabel("os_image").get();
        assertEquals(ImageStoreFactory.TYPE_OS_IMAGE, stype);

        assertFalse(ImageStoreFactory.lookupStoreTypeByLabel("non-existent-label").isPresent());
    }

    @Test
    public void testListImageStore() {
        ImageStore store = createImageStore("mystore", user);
        ImageStore osStore = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        List<ImageStore> list = ImageStoreFactory.listImageStores(user.getOrg());

        assertEquals(3, list.size());
        // Permanent OS Image store should always be present
        assertTrue(list.stream().filter(s -> s.getStoreType().equals(ImageStoreFactory.TYPE_OS_IMAGE)).findFirst()
                .isPresent());
        assertTrue(list.stream().filter(s -> s.equals(store)).findFirst().isPresent());
        assertTrue(list.stream().filter(s -> s.equals(osStore)).findFirst().isPresent());
        assertNull(list.stream().filter(s -> s.equals(store)).findFirst().get().getCreds());

        RegistryCredentials creds = createCredentials();
        ImageStore storeWithCreds = createImageStore("mystorewithcreds", creds, user);

        list = ImageStoreFactory.listImageStores(user.getOrg());
        assertEquals(4, list.size());
        ImageStore resultStore = list.stream().filter(s -> s.equals(storeWithCreds)).findFirst().get();
        assertEquals(creds, resultStore.getCreds());
    }

    @Test
    public void testListByTypeLabelAndOrg() throws Exception {
        RegistryCredentials creds = createCredentials();
        ImageStore store = createImageStore("mystore", creds, user);

        assertEquals(ImageStoreFactory.TYPE_REGISTRY, store.getStoreType());
        List<ImageStore> iList =
                ImageStoreFactory.listByTypeLabelAndOrg(ImageStoreFactory.TYPE_REGISTRY.getLabel(), user.getOrg());

        assertEquals(1, iList.size());
        assertEquals(store, iList.get(0));
        assertEquals(creds, iList.get(0).getCreds());

        iList = ImageStoreFactory.listByTypeLabelAndOrg(ImageStoreFactory.TYPE_OS_IMAGE.getLabel(), user.getOrg());
        assertEquals(1, iList.size());

        iList = ImageStoreFactory.listByTypeLabelAndOrg("non-existent-type", user.getOrg());
        assertEquals(0, iList.size());


        Org org = UserTestUtils.createOrg("foreign org");

        iList = ImageStoreFactory.listByTypeLabelAndOrg(ImageStoreFactory.TYPE_REGISTRY.getLabel(), org);
        assertEquals(0, iList.size());

        iList = ImageStoreFactory.listByTypeLabelAndOrg(ImageStoreFactory.TYPE_OS_IMAGE.getLabel(), org);
        assertEquals(1, iList.size());
    }

    @Test
    public void testLookupById() {
        ImageStore store = createImageStore("mystore", user);

        assertNotNull(store.getId());

        Optional<ImageStore> lookup = ImageStoreFactory.lookupById(store.getId());
        assertTrue(lookup.isPresent());
        assertEquals(store, lookup.get());

        lookup = ImageStoreFactory.lookupById(-1);
        assertFalse(lookup.isPresent());
    }

    @Test
    public void testLookupByIdAndOrg() {
        ImageStore store = createImageStore("mystore", user);

        assertNotNull(store.getId());

        Optional<ImageStore> lookup =
                ImageStoreFactory.lookupByIdAndOrg(store.getId(), user.getOrg());
        assertTrue(lookup.isPresent());
        assertEquals(store, lookup.get());

        Org org = OrgFactory.createOrg();
        org.setName("foreign org");
        org = OrgFactory.save(org);

        lookup = ImageStoreFactory.lookupByIdAndOrg(store.getId(), org);
        assertFalse(lookup.isPresent());
    }

    @Test
    public void testLookupByIdsAndOrg() {
        ImageStore store1 = createImageStore("mystore1", user);
        ImageStore store2 = createImageStore("mystore2", user);
        ImageStore store3 = createImageStore("mystore3", user);

        List<Long> ids = new ArrayList<>();
        ids.add(store1.getId());
        ids.add(store2.getId());

        List<ImageStore> lookup =
                ImageStoreFactory.lookupByIdsAndOrg(ids, user.getOrg());
        assertEquals(2, lookup.size());
        assertTrue(lookup.stream().filter(store1::equals).findFirst().isPresent());
        assertTrue(lookup.stream().filter(store2::equals).findFirst().isPresent());
        assertFalse(lookup.stream().filter(store3::equals).findFirst().isPresent());

        Org org = OrgFactory.createOrg();
        org.setName("foreign org");
        org = OrgFactory.save(org);

        lookup = ImageStoreFactory.lookupByIdsAndOrg(ids, org);
        assertEquals(0, lookup.size());

        ids.clear();
        ids.add(store1.getId());
        ids.add(100L);
        assertFalse(ImageStoreFactory.lookupById(100L).isPresent());
        lookup = ImageStoreFactory.lookupByIdsAndOrg(ids, user.getOrg());
        assertEquals(1, lookup.size());
        assertEquals(store1, lookup.get(0));
    }

    @Test
    public void testLookupImageStore() {
        ImageStore store = createImageStore("mystore", user);

        ImageStore i =
                ImageStoreFactory.lookupBylabelAndOrg("mystore", user.getOrg()).get();

        assertEquals(store, i);
        assertNull(i.getCreds());

        Org org = OrgFactory.createOrg();
        org.setName("foreign org");
        org = OrgFactory.save(org);

        assertFalse(ImageStoreFactory.lookupBylabelAndOrg("myregistry", org).isPresent());
    }

    @Test
    public void testDelete() {
        createImageStore("mystore", user);
        assertTrue(ImageStoreFactory.lookupBylabelAndOrg("mystore", user.getOrg())
                .isPresent());

        ImageStore i =
                ImageStoreFactory.lookupBylabelAndOrg("mystore", user.getOrg()).get();

        ImageStoreFactory.delete(i);
        assertFalse(ImageStoreFactory.lookupBylabelAndOrg("mystore", user.getOrg())
                .isPresent());

        // Should not be able to delete the permanent OS Image store
        try {
            ImageStoreFactory.delete(ImageStoreFactory
                    .lookupBylabelAndOrg(ImageStoreFactory.DEFAULT_OS_IMAGE_STORE_LABEL, user.getOrg()).get());
            fail("Deleting OS Image store should not be allowed.");
        }
        catch (IllegalArgumentException e) {
            assertEquals("Cannot delete the default OS Image store", e.getMessage());
        }

        // A custom OS Image store cannot be deleted without removing its content
        ImageStore custom = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();
        try {
            ImageStoreFactory.delete(custom);
            fail("Deleting an OS Image store without its content should not be allowed.");
        }
        catch (IllegalArgumentException e) {
            assertEquals("Cannot delete an OS Image store without removing its content", e.getMessage());
        }
        assertTrue(ImageStoreFactory.lookupBylabelAndOrg("custom", user.getOrg()).isPresent());

        ImageStoreFactory.delete(custom, new TestSaltApi());
        assertFalse(ImageStoreFactory.lookupBylabelAndOrg("custom", user.getOrg()).isPresent());
    }

    @Test
    public void testDeleteCustomOSImageStoreRemovesContent() {
        ImageStore store = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        ImageInfo image = createImageInfo("image", "1.0.0", store, user);
        createImageFile(image, "image-1.0.0.tgz", "image");
        ImageInfoFactory.save(image);
        TestUtils.flushSession();

        SaltApi saltApi = new TestSaltApi() {
            @Override
            public Optional<Boolean> removeFile(Path path) {
                return Optional.of(true);
            }
        };

        Long storeId = store.getId();
        ImageStoreFactory.delete(store, saltApi);
        TestUtils.flushSession();

        assertFalse(ImageStoreFactory.lookupById(storeId).isPresent());
        assertFalse(ImageInfoFactory.lookupById(image.getId()).isPresent());
        // the database cascades the file types of the deleted store
        assertTrue(HibernateFactory.getSession()
                .createQuery("FROM ImageFileType WHERE store.id = :id", ImageFileType.class)
                .setParameter("id", storeId)
                .getResultList().isEmpty());
    }

    @Test
    public void testDeleteDefaultOSImageStoreWithSaltApiIsRejected() {
        ImageStore defaultStore = ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow();
        assertThrows(IllegalArgumentException.class,
                () -> ImageStoreFactory.delete(defaultStore, new TestSaltApi()));
    }
}
