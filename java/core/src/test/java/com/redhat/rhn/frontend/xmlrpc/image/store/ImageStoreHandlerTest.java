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
package com.redhat.rhn.frontend.xmlrpc.image.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.redhat.rhn.domain.image.ImageFileType;
import com.redhat.rhn.domain.image.ImageStore;
import com.redhat.rhn.domain.image.ImageStoreFactory;
import com.redhat.rhn.domain.image.ImageStoreType;
import com.redhat.rhn.frontend.xmlrpc.BaseHandlerTestCase;
import com.redhat.rhn.frontend.xmlrpc.InvalidParameterException;
import com.redhat.rhn.frontend.xmlrpc.NoSuchImageStoreException;
import com.redhat.rhn.testing.TestUtils;

import com.suse.manager.webui.services.TestSaltApi;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;


public class ImageStoreHandlerTest extends BaseHandlerTestCase {

    private ImageStoreHandler handler = new ImageStoreHandler(new TestSaltApi());

    @Test
    public void testListImageStoreTypes() {
        List<ImageStoreType> types = handler.listImageStoreTypes(admin);
        assertFalse(types.isEmpty(), "No image store types found");
        assertTrue(types.stream().anyMatch(t -> t.equals(ImageStoreFactory.TYPE_REGISTRY)));
        assertTrue(types.stream().anyMatch(t -> t.equals(ImageStoreFactory.TYPE_OS_IMAGE)));
    }

    @Test
    public void testCreateImageStore() {
        int ret = handler.create(admin, "registry.mgr", "registry.domain.top",
                ImageStoreFactory.TYPE_REGISTRY.getLabel(), null);
        assertEquals(1, ret);

        handler.listImageStores(admin);
        ImageStore store = handler.getDetails(admin, "registry.mgr");
        assertEquals("registry.mgr", store.getLabel());
        assertEquals("registry.domain.top", store.getUri());
        assertEquals(ImageStoreFactory.TYPE_REGISTRY, store.getStoreType());
        assertNull(store.getCreds(), "no credentials expected");
    }

    @Test
    public void testGetImageStore() {
        int ret = handler.create(admin, "registry.mgr", "registry.domain.top",
                ImageStoreFactory.TYPE_REGISTRY.getLabel(), null);
        assertEquals(1, ret);

        // Try with no label
        try {
            handler.getDetails(admin, "");
            fail("Should throw InvalidParameterException.");
        }
        catch (InvalidParameterException e) {
            assertEquals("Label cannot be empty.", e.getMessage());
        }

        ImageStore store = handler.getDetails(admin, "registry.mgr");
        assertEquals("registry.mgr", store.getLabel());
        assertEquals("registry.domain.top", store.getUri());
        assertEquals(ImageStoreFactory.TYPE_REGISTRY, store.getStoreType());
        assertNull(store.getCreds(), "no credentials expected");
    }

    @Test
    public void testDeleteImageStore() {
        int ret = handler.create(admin, "registry.mgr", "registry.domain.top",
                ImageStoreFactory.TYPE_REGISTRY.getLabel(), null);
        assertEquals(1, ret);

        ret = handler.delete(admin, "registry.mgr");
        assertEquals(1, ret);

        try {
            handler.getDetails(admin, "registry.mgr");
            fail("Should throw NoSuchImageStoreException.");
        }
        catch (NoSuchImageStoreException e) {
            TestUtils.assertContains(e.getMessage(), "registry.mgr");
            return;
        }
        fail();
    }

    @Test
    public void testSetImageStore() {
        Map<String, String> params = new HashMap<>();
        params.put("username", "admin");
        params.put("password", "secret");
        int ret = handler.create(admin, "registry.mgr", "portus.domain.top",
                ImageStoreFactory.TYPE_REGISTRY.getLabel(), params);
        assertEquals(1, ret);

        ImageStore store = handler.getDetails(admin, "registry.mgr");
        assertEquals("registry.mgr", store.getLabel());
        assertEquals("portus.domain.top", store.getUri());
        assertEquals(ImageStoreFactory.TYPE_REGISTRY, store.getStoreType());
        assertNotNull(store.getCreds(), "credentials expected");

        Map<String, String> details = new HashMap<>();
        details.put("uri", "registry.domain.top");
        details.put("username", "");
        ret = handler.setDetails(admin, "registry.mgr", details);
        assertEquals(1, ret);

        store = handler.getDetails(admin, "registry.mgr");
        assertEquals("registry.mgr", store.getLabel());
        assertEquals("registry.domain.top", store.getUri());
        assertEquals(ImageStoreFactory.TYPE_REGISTRY, store.getStoreType());
        assertNull(store.getCreds(), "no credentials expected");

        details = new HashMap<>();
        details.put("username", "root");
        details.put("password", "verysecret");
        ret = handler.setDetails(admin, "registry.mgr", details);
        assertEquals(1, ret);

        store = handler.getDetails(admin, "registry.mgr");
        assertEquals("registry.mgr", store.getLabel());
        assertEquals("registry.domain.top", store.getUri());
        assertEquals(ImageStoreFactory.TYPE_REGISTRY, store.getStoreType());
        assertEquals("root", store.getCreds().getUsername());
        assertEquals("verysecret", store.getCreds().getPassword());
    }

    @Test
    public void testCreateOSImageStore() {
        ImageStore store = createCustomOSImageStore("myos");

        assertEquals(ImageStoreFactory.TYPE_OS_IMAGE, store.getStoreType());
        assertEquals(admin.getOrg().getId() + "-myos/", store.getUri());
    }

    @Test
    public void testSetDetailsRejectedForOSImageStore() {
        createCustomOSImageStore("myos");

        Map<String, String> details = new HashMap<>();
        details.put("uri", "somewhere");
        assertThrows(InvalidParameterException.class, () -> handler.setDetails(admin, "myos", details));
    }

    @Test
    public void testDeleteDefaultOSImageStoreRejected() {
        assertThrows(InvalidParameterException.class,
                () -> handler.delete(admin, ImageStoreFactory.DEFAULT_OS_IMAGE_STORE_LABEL));
    }

    @Test
    public void testDeleteCustomOSImageStore() {
        createCustomOSImageStore("myos");

        assertEquals(1, handler.delete(admin, "myos"));
        assertThrows(NoSuchImageStoreException.class, () -> handler.getDetails(admin, "myos"));
    }

    @Test
    public void testListFileTypes() {
        createCustomOSImageStore("myos");

        assertEquals(22, handler.listFileTypes(admin, "myos").size());
    }

    @Test
    public void testAddSetAndRemoveFileType() {
        createCustomOSImageStore("myos");

        assertEquals(1, handler.addFileType(admin, "myos", ".myext", "image", "custom", true));
        assertTrue(containsExtension(handler.listFileTypes(admin, "myos"), ".myext"));

        assertEquals(1, handler.setFileTypeEnabled(admin, "myos", ".myext", false));
        ImageFileType added = handler.listFileTypes(admin, "myos").stream()
                .filter(type -> ".myext".equals(type.getExtension()))
                .findFirst()
                .orElseThrow();
        assertFalse(added.isEnabled());

        assertEquals(1, handler.removeFileType(admin, "myos", ".myext"));
        assertFalse(containsExtension(handler.listFileTypes(admin, "myos"), ".myext"));
    }

    @Test
    public void testSetFileTypeEnabledRequiresFlag() {
        createCustomOSImageStore("myos");
        assertThrows(InvalidParameterException.class,
                () -> handler.setFileTypeEnabled(admin, "myos", ".xz", null));
    }

    @Test
    public void testRemoveFileTypeFromDefaultStoreRejected() {
        assertThrows(InvalidParameterException.class,
                () -> handler.removeFileType(admin, ImageStoreFactory.DEFAULT_OS_IMAGE_STORE_LABEL, ".xz"));
    }

    @Test
    public void testFileTypesRejectedForRegistryStore() {
        handler.create(admin, "registry.mgr", "registry.domain.top",
                ImageStoreFactory.TYPE_REGISTRY.getLabel(), null);

        assertThrows(InvalidParameterException.class, () -> handler.listFileTypes(admin, "registry.mgr"));
        assertThrows(InvalidParameterException.class,
                () -> handler.addFileType(admin, "registry.mgr", ".myext", "image", "custom", true));
        assertThrows(InvalidParameterException.class,
                () -> handler.setFileTypeEnabled(admin, "registry.mgr", ".xz", false));
        assertThrows(InvalidParameterException.class,
                () -> handler.removeFileType(admin, "registry.mgr", ".xz"));
    }

    @Test
    public void testFileTypesUnknownStore() {
        assertThrows(NoSuchImageStoreException.class, () -> handler.listFileTypes(admin, "unknown"));
        assertThrows(NoSuchImageStoreException.class,
                () -> handler.addFileType(admin, "unknown", ".myext", "image", "custom", true));
    }

    @Test
    public void testAddFileTypeValidation() {
        createCustomOSImageStore("myos");
        handler.addFileType(admin, "myos", ".myext", "image", "first", true);

        assertThrows(InvalidParameterException.class,
                () -> handler.addFileType(admin, "myos", ".myext", "image", "duplicate", true));
        assertThrows(InvalidParameterException.class,
                () -> handler.addFileType(admin, "myos", ".otherext", "invalid", "custom", true));
        assertThrows(InvalidParameterException.class,
                () -> handler.setFileTypeEnabled(admin, "myos", ".missing", true));
        assertThrows(InvalidParameterException.class,
                () -> handler.removeFileType(admin, "myos", ".missing"));
    }

    private ImageStore createCustomOSImageStore(String label) {
        assertEquals(1, handler.create(admin, label, "", ImageStoreFactory.TYPE_OS_IMAGE.getLabel(), null));
        return handler.getDetails(admin, label);
    }

    private boolean containsExtension(List<ImageFileType> fileTypes, String extension) {
        return fileTypes.stream().anyMatch(type -> extension.equals(type.getExtension()));
    }
}
