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

import com.redhat.rhn.domain.action.Action;

import com.suse.manager.webui.services.iface.SaltApi;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;

/**
 * Removes the content of an OS image store before the store itself is deleted. This is the replaceable
 * handler for that operation.
 * <p>
 * Deletion is refused while an image of the store has a build or inspect action that has not finished.
 * The image files are removed by {@link ImageInfoFactory#delete(ImageInfo, SaltApi)} while the database
 * entries are deleted, so the operation is not atomic with respect to the surrounding transaction.
 * The store directory itself is intentionally left on disk because {@link SaltApi} cannot remove
 * directories; reusing the same store label later may expose any files left behind.
 * </p>
 */
public class OSImageStoreContentRemover {

    private static final Logger LOG = LogManager.getLogger(OSImageStoreContentRemover.class);

    private OSImageStoreContentRemover() { }

    /**
     * Check that no image of an OS image store has a running build or inspect action.
     *
     * @param store the OS image store to check
     * @throws IllegalStateException if an image of the store has a running build or inspect action
     */
    public static void assertRemovable(ImageStore store) {
        assertNoRunningActions(store, ImageInfoFactory.listImageInfosByStore(store));
    }

    /**
     * Remove all images and their files from an OS image store.
     *
     * @param store the OS image store whose content is removed
     * @param saltApi the SaltApi used to remove the files
     * @throws IllegalStateException if an image of the store has a running build or inspect action
     */
    public static void removeContent(ImageStore store, SaltApi saltApi) {
        List<ImageInfo> images = ImageInfoFactory.listImageInfosByStore(store);
        assertNoRunningActions(store, images);

        for (ImageInfo image : images) {
            ImageInfoFactory.delete(image, saltApi);
        }
        LOG.info("Removed {} images from OS image store '{}'. The now empty store directory is intentionally " +
                "left in place because SaltApi cannot remove directories.", images.size(), store.getLabel());
    }

    private static void assertNoRunningActions(ImageStore store, List<ImageInfo> images) {
        for (ImageInfo image : images) {
            if (hasRunningAction(image)) {
                throw new IllegalStateException("Cannot delete OS image store '" + store.getLabel() +
                        "' while image '" + image.getName() + "' has a running build or inspect action");
            }
        }
    }

    static boolean hasRunningAction(ImageInfo image) {
        return isActionRunning(image.getBuildAction()) || isActionRunning(image.getInspectAction());
    }

    private static boolean isActionRunning(Action action) {
        return action != null && !action.allServersFinished();
    }
}
