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

class SystemSaltDirectories implements SaltDirectories {

    private static final Path STATE_FILES_DIRECTORY = Path.of("/srv/susemanager/salt");

    private static final Path IMAGE_PILLAR_DIRECTORY = Path.of("/srv/susemanager/pillar_data/images");

    private static final Path TEMPORARY_DIRECTORY = Path.of("/srv/susemanager/tmp");

    private static final Path MINION_UPLOAD_CACHE_DIRECTORY = Path.of("/var/cache/salt/master/minions/");

    private static final Path SSH_DIRECTORY = Path.of("/var/lib/salt/.ssh");

    @Override
    public Path getStateFilesDirectory() {
        return STATE_FILES_DIRECTORY;
    }

    @Override
    public Path getImagePillarDirectory() {
        return IMAGE_PILLAR_DIRECTORY;
    }

    @Override
    public Path getTemporaryDirectory() {
        return TEMPORARY_DIRECTORY;
    }

    @Override
    public Path getMinionUploadCacheDirectory() {
        return MINION_UPLOAD_CACHE_DIRECTORY;
    }

    @Override
    public Path getSshDirectory() {
        return SSH_DIRECTORY;
    }
}
