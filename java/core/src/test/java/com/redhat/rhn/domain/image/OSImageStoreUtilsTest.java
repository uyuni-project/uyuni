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

import static com.redhat.rhn.testing.ImageTestUtils.createImageInfo;
import static com.redhat.rhn.testing.ImageTestUtils.createImageStore;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.redhat.rhn.testing.BaseTestCaseWithUser;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.TreeMap;

public class OSImageStoreUtilsTest extends BaseTestCaseWithUser {

    private static final String BASE_PATH = "/srv/www/test-os-images/";

    private String originalOsImageStorePath;

    @BeforeEach
    public void setUpOsImageStorePath() {
        originalOsImageStorePath = OSImageStoreUtils.getOsImageStorePath();
        OSImageStoreUtils.setOsImageStorePath(BASE_PATH);
    }

    @AfterEach
    public void restoreOsImageStorePath() {
        OSImageStoreUtils.setOsImageStorePath(originalOsImageStorePath);
    }

    private ImageStore defaultStore() {
        return ImageStoreFactory.lookupDefaultOSImageStore(user.getOrg()).orElseThrow();
    }

    @Test
    public void testDefaultStorePathAndUri() {
        ImageStore store = defaultStore();
        String orgDirectory = user.getOrg().getId() + "/";

        assertEquals(BASE_PATH + orgDirectory, OSImageStoreUtils.getOSImageStorePathForStore(store));
        assertEquals(OSImageStoreUtils.getOSImageStoreURI() + orgDirectory,
                OSImageStoreUtils.getOSImageStoreURIForStore(store));

        // the org based variants are kept for fallback and tests
        assertEquals(BASE_PATH + orgDirectory,
                OSImageStoreUtils.getOSImageStorePathForOrg(user.getOrg()));
        assertEquals(OSImageStoreUtils.getOSImageStoreURI() + orgDirectory,
                OSImageStoreUtils.getOSImageStoreURIForOrg(user.getOrg()));
    }

    @Test
    public void testCustomStorePathAndUri() {
        ImageStore store = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        String storeDirectory = user.getOrg().getId() + "-custom/";

        assertEquals(BASE_PATH + storeDirectory, OSImageStoreUtils.getOSImageStorePathForStore(store));
        assertEquals(OSImageStoreUtils.getOSImageStoreURI() + storeDirectory,
                OSImageStoreUtils.getOSImageStoreURIForStore(store));
    }

    @Test
    public void testNonOSStoreIsRejected() {
        ImageStore store = createImageStore("registry", user);

        assertThrows(IllegalArgumentException.class,
                () -> OSImageStoreUtils.getOSImageStorePathForStore(store));
        assertThrows(IllegalArgumentException.class,
                () -> OSImageStoreUtils.getOSImageStoreURIForStore(store));
    }

    @Test
    public void testImageFilePaths() {
        ImageStore store = defaultStore();
        ImageInfo image = createImageInfo("test", "1.0.0", store, user);

        ImageFile file = new ImageFile();
        file.setFile("dir/test-1.0.0.tgz");
        file.setImageInfo(image);

        String storeDirectory = BASE_PATH + user.getOrg().getId() + "/";
        assertEquals(storeDirectory, OSImageStoreUtils.getOSImageStorePathForImage(image));
        assertEquals(storeDirectory + "dir/test-1.0.0.tgz", OSImageStoreUtils.getOSImageFilePath(file));
        assertEquals(OSImageStoreUtils.getOSImageStoreURI() + user.getOrg().getId() + "/dir/test-1.0.0.tgz",
                OSImageStoreUtils.getOSImageFileURI(file));
    }

    @Test
    public void testCustomStoreImageFilePath() {
        ImageStore store = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        ImageInfo image = createImageInfo("test", "1.0.0", store, user);

        ImageFile file = new ImageFile();
        file.setFile("test-1.0.0.tgz");
        file.setImageInfo(image);

        String storeDirectory = BASE_PATH + user.getOrg().getId() + "-custom/";
        assertEquals(storeDirectory, OSImageStoreUtils.getOSImageStorePathForImage(image));
        assertEquals(storeDirectory + "test-1.0.0.tgz", OSImageStoreUtils.getOSImageFilePath(file));
    }

    @Test
    public void testExternalFile() {
        ImageInfo image = createImageInfo("test", "1.0.0", defaultStore(), user);

        ImageFile file = new ImageFile();
        file.setFile("https://example.com/test.tgz");
        file.setImageInfo(image);
        file.setExternal(true);

        assertThrows(IllegalArgumentException.class, () -> OSImageStoreUtils.getOSImageFilePath(file));
        assertEquals("https://example.com/test.tgz", OSImageStoreUtils.getOSImageFileURI(file));
    }

    @Test
    public void testDeltaImageFilePath() {
        ImageStore store = defaultStore();
        ImageInfo source = createImageInfo("source", "1.0.0", store, user);
        ImageInfo target = createImageInfo("target", "1.0.0", store, user);
        DeltaImageInfo delta = ImageInfoFactory.createDeltaImageInfo(
                source, target, "delta.tgz", new TreeMap<String, Object>());

        assertEquals(BASE_PATH + user.getOrg().getId() + "/delta.tgz",
                OSImageStoreUtils.getDeltaImageFilePath(delta));
    }

    @Test
    public void testFallbackToDefaultStoreWhenImageStoreIsNull() {
        ImageInfo image = new ImageInfo();
        image.setOrg(user.getOrg());

        ImageFile file = new ImageFile();
        file.setFile("test-1.0.0.tgz");
        file.setImageInfo(image);

        String storeDirectory = BASE_PATH + user.getOrg().getId() + "/";
        assertEquals(storeDirectory, OSImageStoreUtils.getOSImageStorePathForImage(image));
        assertEquals(storeDirectory + "test-1.0.0.tgz", OSImageStoreUtils.getOSImageFilePath(file));
        assertEquals(OSImageStoreUtils.getOSImageStoreURI() + user.getOrg().getId() + "/test-1.0.0.tgz",
                OSImageStoreUtils.getOSImageFileURI(file));
    }
}
