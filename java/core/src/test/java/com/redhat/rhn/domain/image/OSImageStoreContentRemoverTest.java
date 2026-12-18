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

import static com.redhat.rhn.testing.ImageTestUtils.createImageFile;
import static com.redhat.rhn.testing.ImageTestUtils.createImageInfo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.redhat.rhn.domain.action.salt.build.ImageBuildAction;
import com.redhat.rhn.domain.kickstart.KickstartTestUtils;
import com.redhat.rhn.testing.BaseTestCaseWithUser;
import com.redhat.rhn.testing.TestUtils;

import com.suse.manager.webui.services.TestSaltApi;
import com.suse.manager.webui.services.iface.SaltApi;

import org.jmock.Expectations;
import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.jmock.junit5.JUnit5Mockery;
import org.jmock.lib.concurrent.Synchroniser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

@ExtendWith(JUnit5Mockery.class)
public class OSImageStoreContentRemoverTest extends BaseTestCaseWithUser {

    @RegisterExtension
    protected final JUnit5Mockery context = new JUnit5Mockery() {{
        setThreadingPolicy(new Synchroniser());
    }};

    private SaltApi saltApiMock;

    @BeforeEach
    public void setUp() throws Exception {
        context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
        saltApiMock = context.mock(TestSaltApi.class);
        KickstartTestUtils.setupTestConfiguration(user);
    }

    @Test
    public void testListImageInfosByStore() {
        ImageStore store = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        ImageStore otherStore = ImageStoreFactory.createOSImageStore("other", user.getOrg());
        ImageInfo image = createImageInfo("image", "1.0.0", store, user);
        createImageInfo("other", "1.0.0", otherStore, user);
        TestUtils.flushSession();

        List<ImageInfo> images = ImageInfoFactory.listImageInfosByStore(store);
        assertEquals(List.of(image), images);
    }

    @Test
    public void testHasRunningAction() {
        ImageInfo image = context.mock(ImageInfo.class);
        ImageBuildAction buildAction = context.mock(ImageBuildAction.class);
        context.checking(new Expectations() {{
            allowing(image).getBuildAction();
            will(returnValue(buildAction));
            allowing(image).getInspectAction();
            will(returnValue(null));
            allowing(buildAction).allServersFinished();
            will(returnValue(false));
        }});

        assertTrue(OSImageStoreContentRemover.hasRunningAction(image));
    }

    @Test
    public void testHasNoRunningActionWhenActionIsFinished() {
        ImageInfo image = context.mock(ImageInfo.class);
        ImageBuildAction buildAction = context.mock(ImageBuildAction.class);
        context.checking(new Expectations() {{
            allowing(image).getBuildAction();
            will(returnValue(buildAction));
            allowing(image).getInspectAction();
            will(returnValue(null));
            allowing(buildAction).allServersFinished();
            will(returnValue(true));
        }});

        assertFalse(OSImageStoreContentRemover.hasRunningAction(image));
    }

    @Test
    public void testRemoveContentDeletesOnlyImagesOfTheStore() {
        ImageStore store = ImageStoreFactory.createOSImageStore("custom", user.getOrg());
        ImageStore otherStore = ImageStoreFactory.createOSImageStore("other", user.getOrg());
        ImageInfo image = createImageInfo("image", "1.0.0", store, user);
        ImageInfo otherImage = createImageInfo("other", "1.0.0", otherStore, user);
        createImageFile(image, "image-1.0.0.tgz", "image");
        createImageFile(otherImage, "other-1.0.0.tgz", "image");
        ImageInfoFactory.save(image);
        ImageInfoFactory.save(otherImage);
        TestUtils.flushSession();

        // only the file of the image in the deleted store is removed
        context.checking(new Expectations() {{
            oneOf(saltApiMock).removeFile(with(any(Path.class)));
            will(returnValue(Optional.of(true)));
        }});

        OSImageStoreContentRemover.removeContent(store, saltApiMock);
        TestUtils.flushSession();

        assertFalse(ImageInfoFactory.lookupById(image.getId()).isPresent());
        assertTrue(ImageInfoFactory.lookupById(otherImage.getId()).isPresent());
    }
}
