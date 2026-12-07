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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

/**
 * Tests for the path resolution of {@link SaltDirectories}. The resolution is lexical, so no file system is involved.
 */
class SaltDirectoriesTest {

    private static final Path STATE_FILES = Path.of("/srv/test/salt");

    private final SaltDirectories directories = new FixedStateFilesDirectories();

    @Test
    void testNoPartsReturnTheStateFilesDirectory() {
        assertEquals(STATE_FILES, directories.resolveStateFile());
        assertEquals(STATE_FILES, directories.resolveStateFile(new String[0]));
        assertEquals(STATE_FILES, directories.resolveStateFile((String[]) null));
    }

    @Test
    void testPartsAreResolvedInOrder() {
        assertEquals(STATE_FILES.resolve("custom").resolve("custom_1.sls"),
            directories.resolveStateFile("custom", "custom_1.sls"));
        assertEquals(STATE_FILES.resolve("a").resolve("b").resolve("c.sls"),
            directories.resolveStateFile("a/b", "c.sls"));
    }

    @Test
    void testResultIsNormalizedWhenItStaysInsideTheStateFilesDirectory() {
        assertEquals(STATE_FILES.resolve("scripts").resolve("script_1.sh"),
            directories.resolveStateFile("custom", "../scripts", "script_1.sh"));
    }

    @Test
    void testPartsLeavingTheStateFilesDirectoryAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> directories.resolveStateFile(".."));
        assertThrows(IllegalArgumentException.class, () -> directories.resolveStateFile("custom", "../../etc"));
        assertThrows(IllegalArgumentException.class, () -> directories.resolveStateFile("/etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> directories.resolveStateFile("custom", "/etc/passwd"));
    }

    @Test
    void testSiblingDirectoryWithTheSamePrefixIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> directories.resolveStateFile("../salt-other"));
    }

    @Test
    void testNullPartIsRejected() {
        assertThrows(NullPointerException.class, () -> directories.resolveStateFile("custom", null));
    }

    /**
     * Only the state files directory is needed to resolve state files.
     */
    private static final class FixedStateFilesDirectories implements SaltDirectories {

        @Override
        public Path getStateFilesDirectory() {
            return STATE_FILES;
        }

        @Override
        public Path getImagePillarDirectory() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Path getTemporaryDirectory() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Path getMinionUploadCacheDirectory() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Path getSshDirectory() {
            throw new UnsupportedOperationException();
        }
    }
}
