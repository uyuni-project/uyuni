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

import static com.suse.manager.webui.services.SaltConstants.SALT_CONFIG_STATES_DIR;
import static com.suse.manager.webui.services.SaltConstants.SCRIPTS_DIR;
import static com.suse.manager.webui.services.SaltConstants.SUMA_STATE_FILES_ROOT_PATH;

import com.redhat.rhn.GlobalInstanceHolder;

import com.suse.manager.webui.services.ConfigChannelSaltManager;
import com.suse.manager.webui.services.SaltStateGeneratorService;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.ExtensionContext.Store.CloseableResource;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.concurrent.Semaphore;
import java.util.stream.Stream;

/**
 * Provides tests with a temporary Salt root and restores the default Salt configuration afterward.
 * <p>
 * A {@link TemporarySaltRoot} is stored in the current test context's store. Fields annotated with
 * {@link SaltTestRootPath} receive its path, and JUnit closes the resource when the context ends. Salt configuration
 * is process-wide, so the extension serializes tests that use it until their temporary configuration is restored.
 */
public class SaltTestCaseExtension extends TestCaseExtension implements BeforeEachCallback {

    private static final Logger LOGGER = LogManager.getLogger(SaltTestCaseExtension.class);

    private static final Namespace SALT_NAMESPACE = Namespace.create(SaltTestCaseExtension.class);

    private static final String SALT_ROOT_KEY = "saltRoot";

    @Override
    public void beforeEach(ExtensionContext extensionContext) throws Exception {
        var saltRoot = extensionContext.getStore(SALT_NAMESPACE)
            .getOrComputeIfAbsent(SALT_ROOT_KEY, k -> new TemporarySaltRoot(), TemporarySaltRoot.class);

        saltRoot.create();

        injectAnnotatedFields(extensionContext, SaltTestRootPath.class, Path.class);
    }

    @Override
    protected Object resolveFieldValue(ExtensionContext extensionContext, Annotation annotation, Field targetField) {
        if (annotation instanceof SaltTestRootPath) {
            var saltRoot = extensionContext.getStore(SALT_NAMESPACE).get(SALT_ROOT_KEY, TemporarySaltRoot.class);
            if (saltRoot == null) {
                throw new IllegalStateException("Unable to retrieve the saltRoot resource from JUnit Extension Store");
            }

            return saltRoot.saltRoot();
        }

        throw new IllegalArgumentException("Unsupported annotation " + annotation.getClass().getName());
    }

    private class TemporarySaltRoot implements AutoCloseable, CloseableResource {

        /** Serializes access to Salt's process-wide configuration across test resources. */
        private static final Semaphore SALT_CONFIG_LOCK = new Semaphore(1, true);

        private final Path saltRoot;

        /** Whether this resource currently owns a permit from {@link #SALT_CONFIG_LOCK}. */
        private boolean lockAcquired;

        /** Whether the temporary Salt directories and configuration have been set up. */
        private boolean configured;

        private TemporarySaltRoot() {
            try {
                saltRoot = Files.createTempDirectory("salt");
                lockAcquired = false;
                configured = false;
            }
            catch (IOException ex) {
                throw new UncheckedIOException("Unable to create temporary salt root", ex);
            }
        }

        /**
         * Configure Salt-related classes to use this temporary root and avoid unauthorized operations during tests.
         *
         * <p>This method acquires the process-wide Salt configuration lock and holds it until {@link #close()}.
         * Repeated calls on this resource are no-ops after setup completes.
         *
         * @throws IOException if salt root creation fails
         */
        public synchronized void create() throws IOException {
            if (configured) {
                return;
            }

            if (!lockAcquired) {
                SALT_CONFIG_LOCK.acquireUninterruptibly();
                lockAcquired = true;
            }

            createSaltRoot();
            setupTemporaryConfiguration();
            configured = true;
        }

        public Path saltRoot() {
            return saltRoot;
        }

        /**
         * Restore the default Salt configuration and remove this temporary root.
         * <p>
         * JUnit invokes this method when the extension context's store is closed. The configuration lock is released
         * even if restoration or deletion fails; failed temporary-file deletion is logged and may leave files behind.
         */
        @Override
        public synchronized void close() throws Exception {
            if (!lockAcquired) {
                return;
            }

            try {
                restoreDefaultConfiguration();
                deleteSaltRoot();
            }
            finally {
                configured = false;
                if (lockAcquired) {
                    SALT_CONFIG_LOCK.release();
                    lockAcquired = false;
                }
            }
        }

        private void createSaltRoot() throws IOException {
            // Using createDirectories to ensure the creation does not fail if the directory already exists
            Files.createDirectories(saltRoot.resolve(SALT_CONFIG_STATES_DIR));
        }

        private void setupTemporaryConfiguration() {
            SaltStateGeneratorService.INSTANCE.setSkipSetOwner(true);
            SaltStateGeneratorService.INSTANCE.setSuseManagerStatesFilesRoot(saltRoot.toAbsolutePath());
            ConfigChannelSaltManager.getInstance().setBaseDirPath(saltRoot.toAbsolutePath().toString());
            GlobalInstanceHolder.SALT_UTILS.setScriptsDir(saltRoot.resolve(SCRIPTS_DIR));
        }

        // Remove the temporary Salt root; log failures and leave remaining files.
        private void deleteSaltRoot() {
            if (saltRoot == null) {
                return;
            }

            // Remove any created files
            try (Stream<Path> fileStream = Files.walk(saltRoot)) {
                fileStream.sorted(Comparator.reverseOrder())
                        .map(Path::toFile)
                        .forEach(File::delete);
            }
            catch (IOException ex) {
                LOGGER.warn("Unable to walk path {}. Temporary files haven't been deleted.", saltRoot, ex);
            }
        }

        private static void restoreDefaultConfiguration() {
            SaltStateGeneratorService.INSTANCE.setSkipSetOwner(false);
            SaltStateGeneratorService.INSTANCE.setSuseManagerStatesFilesRoot(Paths.get(SUMA_STATE_FILES_ROOT_PATH));
            ConfigChannelSaltManager.getInstance().setBaseDirPath(SUMA_STATE_FILES_ROOT_PATH);
            GlobalInstanceHolder.SALT_UTILS.setScriptsDir(Paths.get(SUMA_STATE_FILES_ROOT_PATH, SCRIPTS_DIR));
        }
    }
}
