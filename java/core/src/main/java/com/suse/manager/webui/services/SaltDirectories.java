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
package com.suse.manager.webui.services;

import java.nio.file.Path;

/**
 * Provides the filesystem locations used by Salt and Uyuni.
 */
public interface SaltDirectories {

    /**
     * @return the root directory for Uyuni-managed Salt state files
     */
    Path getStateFilesDirectory();

    /**
     * @return the directory containing image pillar data
     */
    Path getImagePillarDirectory();

    /**
     * @return the directory used for temporary Salt-related files
     */
    Path getTemporaryDirectory();

    /**
     * @return the root of the Salt master's cache for files uploaded by minions
     */
    Path getMinionUploadCacheDirectory();

    /**
     * @return the Salt SSH directory
     */
    Path getSshDirectory();

    /**
     * Resolves path parts against the state files directory, normalizing and checking each result.
     * The check is lexical and does not resolve symbolic links.
     *
     * @param parts path parts to resolve; a null or empty array returns the root
     * @return the resolved path
     * @throws IllegalArgumentException if a resolved path is outside the state files directory
     * @throws NullPointerException if a path part is null
     */
    default Path resolveStateFile(String... parts) {
        Path root = getStateFilesDirectory();

        Path path = root;
        if (parts == null || parts.length == 0) {
            return path;
        }

        for (String part : parts) {
            path = path.resolve(part).normalize();
            if (!path.startsWith(root)) {
                throw new IllegalArgumentException("Path escapes boundary '" + root + "': " + path);
            }
        }

        return path;
    }

    /**
     * @return the Salt SSH private key path
     */
    default Path getSshPrivateKey() {
        return getSshDirectory().resolve("mgr_ssh_id");
    }

    /**
     * @return the Salt SSH public key path
     */
    default Path getSshPublicKey() {
        return getSshDirectory().resolve("mgr_ssh_id.pub");
    }

    /**
     * @return the Salt SSH public key path published in the state files directory
     */
    default Path getPublishedSshPublicKey() {
        return resolveStateFile(SaltConstants.SALT_SSH_KEY_STATE_DIR, "mgr_ssh_id.pub");
    }
}
