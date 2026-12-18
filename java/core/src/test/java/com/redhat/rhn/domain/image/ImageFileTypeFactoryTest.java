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
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */
package com.redhat.rhn.domain.image;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.common.hibernate.HibernateFactory;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.ImageTestUtils;
import com.redhat.rhn.testing.TestUtils;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

public class ImageFileTypeFactoryTest extends BaseTestCaseWithUser {

    private static final String BASENAME = "POS_Image.x86_64-1.0.0";

    private ImageStore defaultStore() {
        return ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow();
    }

    @Test
    public void testDefaultExtensionsAreEnabled() {
        Map<String, ImageFileType> types = ImageFileTypeFactory.lookupEnabledFileTypes(defaultStore());
        assertEquals(21, types.size());
        assertTrue(types.keySet().containsAll(List.of(".xz", ".kernel", ".initrd", ".vagrant.libvirt.box",
                ".spdx.json")));
        assertFalse(types.containsKey(".raw"));
    }

    @Test
    public void testDefaultFiletypes() {
        ImageStore store = defaultStore();
        assertEquals("kernel", ImageFileTypeFactory.lookupFileType(store, ".kernel").orElseThrow().getFiletype());
        assertEquals("initrd", ImageFileTypeFactory.lookupFileType(store, ".initrd").orElseThrow().getFiletype());
        assertEquals("sbom", ImageFileTypeFactory.lookupFileType(store, ".spdx.json").orElseThrow().getFiletype());
        assertFalse(ImageFileTypeFactory.lookupFileType(store, ".raw").orElseThrow().isEnabled());

        ImageFileType xz = ImageFileTypeFactory.lookupFileType(store, ".xz").orElseThrow();
        assertEquals("image", xz.getFiletype());
        assertTrue(xz.isEnabled());
    }

    @Test
    public void testFileTypesAreOrderedByExtension() {
        List<String> extensions = ImageFileTypeFactory.listFileTypes(defaultStore()).stream()
                .map(ImageFileType::getExtension)
                .toList();
        assertEquals(22, extensions.size());
        assertEquals(extensions.stream().sorted().toList(), extensions);
    }

    @Test
    public void testTemplateRowsAreNotUsedByFilter() {
        ImageStore store = defaultStore();

        ImageFileType template = new ImageFileType();
        template.setExtension(".templatetest");
        template.setFiletype("image");
        template.setComment("template only");
        template.setEnabled(true);
        HibernateFactory.getSession().persist(template);
        TestUtils.flushSession();

        assertTrue(ImageFileTypeFactory.lookupFileType(store, ".templatetest").isEmpty());
        assertFalse(ImageFileTypeFactory.lookupEnabledFileTypes(store).containsKey(".templatetest"));
        assertTrue(ImageFileTypeFactory.filterAllowedFiles(
                List.of(BASENAME + ".templatetest"), BASENAME, store).isEmpty());
    }

    @Test
    public void testFilterAllowedFiles() {
        List<String> files = List.of(
                "/var/lib/Kiwi/build1/images.build/" + BASENAME,
                "/var/lib/Kiwi/build1/images.build/" + BASENAME + ".xz",
                "/var/lib/Kiwi/build1/images.build/" + BASENAME + ".initrd.xz",
                "/var/lib/Kiwi/build1/images.build/" + BASENAME + "-5.14.21-default.kernel",
                "/var/lib/Kiwi/build1/images.build/" + BASENAME + ".md5",
                "/var/lib/Kiwi/build1/images.build/" + BASENAME + ".sha256",
                "/var/lib/Kiwi/build1/images.build/" + BASENAME + ".packages",
                "/var/lib/Kiwi/build1/images.build/" + BASENAME + ".raw",
                "/var/lib/Kiwi/build1/images.build/" + BASENAME + ".vagrant.libvirt.box",
                "/var/lib/Kiwi/build1/images.build/" + BASENAME + ".spdx.json");

        Map<String, String> allowed = ImageFileTypeFactory.filterAllowedFiles(files, BASENAME, defaultStore());

        // the bare basename is the uncompressed image, metadata and disabled extensions are not collected
        assertEquals(List.of(files.get(0), files.get(1), files.get(2), files.get(3), files.get(8), files.get(9)),
                List.copyOf(allowed.keySet()));
        // the filetype of the matched extension is kept, the inspection refines it
        assertEquals("image", allowed.get(files.get(0)));
        assertEquals("image", allowed.get(files.get(1)));
        assertEquals("image", allowed.get(files.get(2)));
        assertEquals("kernel", allowed.get(files.get(3)));
        assertEquals("image", allowed.get(files.get(8)));
        assertEquals("sbom", allowed.get(files.get(9)));
    }

    @Test
    public void testFilterAcceptsFileNamesAndExtensions() {
        assertEquals(Map.of(BASENAME + ".qcow2", "image", ".iso", "image"),
                ImageFileTypeFactory.filterAllowedFiles(
                        List.of(BASENAME + ".qcow2", BASENAME + ".txt", ".iso"), BASENAME, defaultStore()));
    }

    @Test
    public void testCustomStoreCopiesDefaultFileTypes() {
        ImageStore custom = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        List<String> customExtensions = ImageFileTypeFactory.listFileTypes(custom).stream()
                .map(ImageFileType::getExtension)
                .toList();
        List<String> defaultExtensions = ImageFileTypeFactory.listFileTypes(defaultStore()).stream()
                .map(ImageFileType::getExtension)
                .toList();
        assertEquals(defaultExtensions, customExtensions);

        ImageFileType raw = ImageFileTypeFactory.lookupFileType(custom, ".raw").orElseThrow();
        assertEquals(custom, raw.getStore());
        assertFalse(raw.isEnabled());
    }

    @Test
    public void testDisablingInCustomStoreDoesNotAffectDefaultStore() {
        ImageStore store = defaultStore();
        ImageStore custom = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        ImageFileTypeFactory.setEnabled(custom, ".xz", false);
        TestUtils.flushSession();

        assertFalse(ImageFileTypeFactory.lookupFileType(custom, ".xz").orElseThrow().isEnabled());
        assertTrue(ImageFileTypeFactory.lookupFileType(store, ".xz").orElseThrow().isEnabled());
        assertFalse(ImageFileTypeFactory.lookupEnabledFileTypes(custom).containsKey(".xz"));
        assertTrue(ImageFileTypeFactory.lookupEnabledFileTypes(store).containsKey(".xz"));

        assertEquals(List.of(BASENAME + ".gz"), List.copyOf(ImageFileTypeFactory
                .filterAllowedFiles(List.of(BASENAME + ".xz", BASENAME + ".gz"), BASENAME, custom).keySet()));
        assertEquals(List.of(BASENAME + ".xz", BASENAME + ".gz"), List.copyOf(ImageFileTypeFactory
                .filterAllowedFiles(List.of(BASENAME + ".xz", BASENAME + ".gz"), BASENAME, store).keySet()));
    }

    @Test
    public void testLongestMatchPerStore() {
        ImageStore store = defaultStore();
        ImageStore custom = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        ImageFileTypeFactory.setEnabled(custom, ".tar.xz", false);
        ImageFileTypeFactory.setEnabled(custom, ".install.iso", false);
        TestUtils.flushSession();

        List<String> files = List.of(BASENAME + ".xz", BASENAME + ".tar.xz",
                BASENAME + ".iso", BASENAME + ".install.iso");

        // the disabled longer extensions keep their files excluded despite the enabled shorter ones
        assertEquals(List.of(files.get(0), files.get(2)), List.copyOf(
                ImageFileTypeFactory.filterAllowedFiles(files, BASENAME, custom).keySet()));
        // the default store is not affected and collects all four files
        assertEquals(files, List.copyOf(
                ImageFileTypeFactory.filterAllowedFiles(files, BASENAME, store).keySet()));
    }

    @Test
    public void testAddFileType() {
        ImageStore custom = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        ImageFileType added = ImageFileTypeFactory.addFileType(
                custom, ".myext", "image", "my extension", true);
        TestUtils.flushSession();

        assertNotNull(added);
        ImageFileType found = ImageFileTypeFactory.lookupFileType(custom, ".myext").orElseThrow();
        assertEquals(custom, found.getStore());
        assertEquals("image", found.getFiletype());
        assertEquals("my extension", found.getComment());
        assertTrue(found.isEnabled());
    }

    @Test
    public void testAddFileTypeValidation() {
        ImageStore custom = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        assertThrows(IllegalArgumentException.class,
                () -> ImageFileTypeFactory.addFileType(custom, "no-dot", "image", null, true));
        assertThrows(IllegalArgumentException.class,
                () -> ImageFileTypeFactory.addFileType(custom, ".bad/ext", "image", null, true));
        assertThrows(IllegalArgumentException.class,
                () -> ImageFileTypeFactory.addFileType(custom, "..x", "image", null, true));
        assertThrows(IllegalArgumentException.class,
                () -> ImageFileTypeFactory.addFileType(custom, "._x", "image", null, true));
        assertThrows(IllegalArgumentException.class,
                () -> ImageFileTypeFactory.addFileType(custom, ".", "image", null, true));
        assertThrows(IllegalArgumentException.class,
                () -> ImageFileTypeFactory.addFileType(custom, ".valid", "bogus", null, true));
        assertThrows(IllegalArgumentException.class,
                () -> ImageFileTypeFactory.addFileType(custom, ".xz", "image", null, true));

        ImageStore registry = ImageTestUtils.createImageStore("registry", user, ImageStoreFactory.TYPE_REGISTRY);
        assertThrows(IllegalArgumentException.class,
                () -> ImageFileTypeFactory.addFileType(registry, ".valid", "image", null, true));
    }

    @Test
    public void testRemoveFileType() {
        ImageStore store = defaultStore();
        ImageStore custom = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        TestUtils.flushSession();

        assertThrows(IllegalArgumentException.class,
                () -> ImageFileTypeFactory.removeFileType(store, ".xz"));
        assertThrows(IllegalArgumentException.class,
                () -> ImageFileTypeFactory.removeFileType(custom, ".nonexistent"));

        ImageFileTypeFactory.removeFileType(custom, ".raw");
        TestUtils.flushSession();

        assertTrue(ImageFileTypeFactory.lookupFileType(custom, ".raw").isEmpty());
        assertEquals(21, ImageFileTypeFactory.listFileTypes(custom).size());
        // the default store is untouched
        assertTrue(ImageFileTypeFactory.lookupFileType(store, ".raw").isPresent());
    }
}
