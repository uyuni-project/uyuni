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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.suse.manager.webui.services.SaltDirectoriesProvider;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceAccessMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.platform.commons.support.AnnotationSupport;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tests for {@link SaltTestCaseExtension}: the isolated roots, the directories created in them and the injection of
 * {@link IsolatedSaltPath} into fields and parameters.
 */
@UseIsolatedSaltDirectories
class SaltTestCaseExtensionTest {

    private static final Set<Path> ISOLATED_ROOTS = ConcurrentHashMap.newKeySet();

    @IsolatedSaltPath(directory = SaltDirectoryType.STATE_FILES)
    private Path stateFilesField;

    private Path stateFilesFromBeforeEach;

    @BeforeEach
    void setUp(@IsolatedSaltPath(directory = SaltDirectoryType.STATE_FILES) Path stateFiles) {
        stateFilesFromBeforeEach = stateFiles;
    }

    @AfterAll
    static void isolatedRootsAreDeleted() {
        assertFalse(ISOLATED_ROOTS.isEmpty());
        ISOLATED_ROOTS.forEach(root -> assertFalse(Files.exists(root), root + " has not been deleted"));
    }

    @Test
    void testFieldAndParametersReceiveThePathOfTheActiveRoot(
        @IsolatedSaltPath(directory = SaltDirectoryType.STATE_FILES) Path stateFiles
    ) {
        assertEquals(SaltDirectoriesProvider.getInstance().getStateFilesDirectory(), stateFiles);
        assertEquals(stateFiles, stateFilesField);
        assertEquals(stateFiles, stateFilesFromBeforeEach);
        assertFreshRoot(stateFiles);
    }

    @Test
    void testOnlyTheDefaultDirectoriesAreCreated(
        @IsolatedSaltPath(directory = SaltDirectoryType.TEMPORARY) Path temporary,
        @IsolatedSaltPath(directory = SaltDirectoryType.SSH) Path ssh
    ) {
        assertTrue(Files.isDirectory(stateFilesField));
        assertTrue(Files.isDirectory(temporary));
        assertFalse(Files.exists(ssh));
        assertFreshRoot(temporary);
    }

    @Test
    @UseIsolatedSaltDirectories(additionalDirectories = SaltDirectoryType.SSH)
    void testAdditionalDirectoriesAreCreatedBesidesTheDefaultOnes(
        @IsolatedSaltPath(directory = SaltDirectoryType.SSH) Path ssh,
        @IsolatedSaltPath(directory = SaltDirectoryType.TEMPORARY) Path temporary
    ) {
        assertTrue(Files.isDirectory(ssh));
        assertTrue(Files.isDirectory(stateFilesField));
        assertTrue(Files.isDirectory(temporary));
        assertFreshRoot(ssh);
    }

    @Nested
    @UseIsolatedSaltDirectories(additionalDirectories = SaltDirectoryType.IMAGE_PILLAR)
    class WithClassAnnotation {

        @Test
        void testClassAnnotationApplies(
            @IsolatedSaltPath(directory = SaltDirectoryType.IMAGE_PILLAR) Path imagePillar,
            @IsolatedSaltPath(directory = SaltDirectoryType.SSH) Path ssh
        ) {
            assertTrue(Files.isDirectory(imagePillar));
            assertTrue(Files.isDirectory(stateFilesField));
            assertFalse(Files.exists(ssh));
            assertFreshRoot(imagePillar);
        }

        @Test
        @UseIsolatedSaltDirectories(additionalDirectories = SaltDirectoryType.SSH)
        void testMethodAnnotationReplacesTheClassAnnotation(
            @IsolatedSaltPath(directory = SaltDirectoryType.IMAGE_PILLAR) Path imagePillar,
            @IsolatedSaltPath(directory = SaltDirectoryType.SSH) Path ssh
        ) {
            assertTrue(Files.isDirectory(ssh));
            assertTrue(Files.isDirectory(stateFilesField));
            assertFalse(Files.exists(imagePillar));
            assertFreshRoot(ssh);
        }

        @Nested
        class WithoutAnnotation {

            @Test
            void testEnclosingClassAnnotationApplies(
                @IsolatedSaltPath(directory = SaltDirectoryType.IMAGE_PILLAR) Path imagePillar
            ) {
                assertTrue(Files.isDirectory(imagePillar));
                assertTrue(Files.isDirectory(stateFilesField));
                assertFreshRoot(imagePillar);
            }
        }
    }

    private static void assertFreshRoot(Path directoryInRoot) {
        assertTrue(ISOLATED_ROOTS.add(directoryInRoot.getParent()), "The root has been used by another test");
    }

    /**
     * The active root is process-wide, so the tests that switch it must not run together with any other test when
     * the tests are executed in parallel. Nothing else would notice the lock being removed from the annotation.
     */
    @Test
    void testIsolatedTestsRunAloneWhenTestsAreExecutedInParallel() {
        boolean takesTheGlobalLockForWriting = AnnotationSupport
            .findRepeatableAnnotations(UseIsolatedSaltDirectories.class, ResourceLock.class)
            .stream()
            .anyMatch(lock -> Resources.GLOBAL.equals(lock.value()) && lock.mode() == ResourceAccessMode.READ_WRITE);

        assertTrue(takesTheGlobalLockForWriting);
    }
}
