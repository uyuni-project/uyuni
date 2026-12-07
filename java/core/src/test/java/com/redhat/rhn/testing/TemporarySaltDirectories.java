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
package com.redhat.rhn.testing;

import com.suse.manager.webui.services.SaltDirectories;

import org.junit.jupiter.api.Assertions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class TemporarySaltDirectories implements SaltDirectories {

    private static Path basePath = null;

    public static void configure(Path basePathIn, SaltDirectory[] directoriesToCreate) throws IOException {
        for (SaltDirectory directory : directoriesToCreate) {
            Path fullPath = basePathIn.resolve(directory.directoryName());
            Files.createDirectories(fullPath);
        }

        basePath = basePathIn;
    }

    public static void clearConfiguration() {
        basePath = null;
    }

    /**
     * Retrieves the path corresponding to the given {@link SaltDirectory}
     * @param directory the salt directory
     * @return the temporary path for the specified salt directory
     */
    public Path get(SaltDirectory directory) {
        return switch(directory) {
            case STATE_FILES -> getStateFilesDirectory();
            case IMAGE_PILLAR -> getImagePillarDirectory();
            case MINIONS_UPLOAD_CACHE -> getMinionUploadCacheDirectory();
            case SSH -> getSshDirectory();
            case TEMPORARY -> getTemporaryDirectory();
        };
    }

    @Override
    public Path getStateFilesDirectory() {
        return requiresBasePath().resolve(SaltDirectory.STATE_FILES.directoryName());
    }

    @Override
    public Path getImagePillarDirectory() {
        return requiresBasePath().resolve(SaltDirectory.IMAGE_PILLAR.directoryName());
    }

    @Override
    public Path getTemporaryDirectory() {
        return requiresBasePath().resolve(SaltDirectory.TEMPORARY.directoryName());
    }

    @Override
    public Path getMinionUploadCacheDirectory() {
        return requiresBasePath().resolve(SaltDirectory.MINIONS_UPLOAD_CACHE.directoryName());
    }

    @Override
    public Path getSshDirectory() {
        return requiresBasePath().resolve(SaltDirectory.SSH.directoryName());
    }

    private static Path requiresBasePath() {
        if (basePath == null) {
            Assertions.fail("basePath is not set in TemporarySaltDirectories. " +
                "Ensure you are using the " + SaltTestCaseExtension.class.getSimpleName() + " annotation on the test");
        }

        return basePath;
    }

}
