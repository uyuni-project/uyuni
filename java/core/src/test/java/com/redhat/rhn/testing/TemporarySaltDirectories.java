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

import org.apache.commons.io.FileUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/**
 * {@link SaltDirectories} implementation for the unit tests. It is selected by the
 * {@code java.salt_directories_class} property of the test configuration and keeps every Salt directory below a
 * temporary root, so the tests never touch the real system locations.
 * <p>
 * There are two kinds of root, and exactly one is active at any time:
 * <ul>
 *   <li>The default root is shared by all the tests of the JVM. It is created when this class is loaded, with the
 *   default directories (see {@link SaltDirectoryType#defaultDirectories()}) and nothing else, and it is deleted when
 *   the JVM exits. It keeps whatever the code under test writes, so files can leak from one test to the next.</li>
 *   <li>An isolated root is installed for a single test by {@link SaltTestCaseExtension}, when the test is annotated
 *   with {@link UseIsolatedSaltDirectories}. The default directories and the additional ones requested by the
 *   annotation already exist in it, and nothing else does. The default root is restored, and the isolated one
 *   deleted, when the test ends.</li>
 * </ul>
 * Tests that assert on the content of the Salt directories, or that need other directories to exist, must use an
 * isolated root. The active root is process-wide state: the paths returned by this class change when the root
 * changes, so they must not be cached (see {@link SaltDirectories}). For the same reason, when the tests are executed
 * in parallel, the tests that use an isolated root run alone (see {@link UseIsolatedSaltDirectories}).
 */
public class TemporarySaltDirectories implements SaltDirectories {

    private static final Path DEFAULT_BASE_PATH = initializeDefaultBasePath();

    private static volatile Path basePath = DEFAULT_BASE_PATH;

    /**
     * Makes the given root the active one, after creating below it the default directories (see
     * {@link SaltDirectoryType#defaultDirectories()}) and the additional ones. If a directory cannot be created the
     * active root is not changed.
     *
     * @param basePathIn the root to activate
     * @param additionalDirectories the directories to create below the root, in addition to the default ones
     * @throws IOException if a directory cannot be created
     */
    public static void configurePath(Path basePathIn, Set<SaltDirectoryType> additionalDirectories)
        throws IOException {
        createSubdirectories(basePathIn, SaltDirectoryType.defaultDirectories());
        createSubdirectories(basePathIn, additionalDirectories);

        basePath = basePathIn;
    }

    /**
     * Makes the default root, shared by all the tests, the active one again.
     */
    public static void restoreDefaultPath() {
        basePath = DEFAULT_BASE_PATH;
    }

    /**
     * Retrieves the path of the given {@link SaltDirectoryType} below the active root. The directory is not created.
     *
     * @param directory the type of Salt directory
     * @return the path of the directory below the active root
     */
    public Path get(SaltDirectoryType directory) {
        return basePath.resolve(directory.directoryName());
    }

    @Override
    public Path getStateFilesDirectory() {
        return get(SaltDirectoryType.STATE_FILES);
    }

    @Override
    public Path getImagePillarDirectory() {
        return get(SaltDirectoryType.IMAGE_PILLAR);
    }

    @Override
    public Path getTemporaryDirectory() {
        return get(SaltDirectoryType.TEMPORARY);
    }

    @Override
    public Path getMinionUploadCacheDirectory() {
        return get(SaltDirectoryType.MINIONS_UPLOAD_CACHE);
    }

    @Override
    public Path getSshDirectory() {
        return get(SaltDirectoryType.SSH);
    }

    private static Path initializeDefaultBasePath() {
        try {
            Path defaultPath = Files.createTempDirectory(TemporarySaltDirectories.class.getSimpleName());
            createSubdirectories(defaultPath, SaltDirectoryType.defaultDirectories());

            // Set up a hook to remove the default root when the JVM exits
            Runtime.getRuntime().addShutdownHook(new Thread(
                () -> FileUtils.deleteQuietly(defaultPath.toFile()),
                "temporary-folder-cleanup")
            );
            return defaultPath;
        }
        catch (IOException ex) {
            throw new IllegalStateException("Unable to create temporary folder for salt files", ex);
        }
    }

    private static void createSubdirectories(Path basePathIn, Iterable<SaltDirectoryType> directoriesToCreate)
        throws IOException {
        for (SaltDirectoryType directory : directoriesToCreate) {
            Path fullPath = basePathIn.resolve(directory.directoryName());
            Files.createDirectories(fullPath);
        }
    }
}
