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
import com.suse.manager.webui.services.SaltDirectoriesProvider;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ExtensionContext.Namespace;
import org.junit.jupiter.api.extension.ExtensionContext.Store.CloseableResource;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.ParameterResolver;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * JUnit extension behind {@link UseIsolatedSaltDirectories}: it gives each annotated test its own Salt directories.
 * <p>
 * Before each test it creates a temporary root, makes {@link TemporarySaltDirectories} use it and creates below it the
 * default directories (see {@link SaltDirectoryType#defaultDirectories()}) and the additional ones requested by the
 * annotation. The closest annotation applies: the one on the test method, otherwise the one on its class, otherwise
 * the one on an enclosing class of a {@code @Nested} class. Fields and method parameters annotated with
 * {@link IsolatedSaltPath} receive the path of the directory they select. Parameters are supported in test methods,
 * {@code @BeforeEach} and {@code @AfterEach} methods only, because the isolated root is not active in constructors
 * and in {@code @BeforeAll} and {@code @AfterAll} methods. The root is a resource of the test's context store, so
 * JUnit closes it when the context ends: the default root of {@link TemporarySaltDirectories} becomes active again
 * and the temporary root is deleted.
 * <p>
 * The active root is process-wide, so {@link UseIsolatedSaltDirectories} makes the tests that use this extension run
 * alone when the tests are executed in parallel, with a JUnit resource lock. The extension relies on it and must not
 * be registered in any other way. The test configuration must select {@link TemporarySaltDirectories} with
 * {@code java.salt_directories_class}. Otherwise the isolation has no effect on the code under test, and injecting a
 * path fails.
 */
public class SaltTestCaseExtension extends TestCaseExtension implements BeforeEachCallback, ParameterResolver {

    private static final Namespace SALT_NAMESPACE = Namespace.create(SaltTestCaseExtension.class);

    private static final String SALT_ROOT_KEY = "saltRoot";

    @Override
    public void beforeEach(ExtensionContext context) throws Exception {
        var saltRoot = context.getStore(SALT_NAMESPACE)
            .getOrComputeIfAbsent(SALT_ROOT_KEY, k -> new TemporarySaltRoot(), TemporarySaltRoot.class);

        Set<SaltDirectoryType> additionalDirectories = EnumSet.noneOf(SaltDirectoryType.class);
        findAnnotation(context, UseIsolatedSaltDirectories.class)
            .ifPresent(annotation -> Collections.addAll(additionalDirectories, annotation.additionalDirectories()));

        saltRoot.create(additionalDirectories);

        injectAnnotatedFields(context, IsolatedSaltPath.class, Path.class, true, true);
    }

    @Override
    protected Object resolveFieldValue(ExtensionContext extensionContext, Annotation annotation, Field targetField) {
        if (annotation instanceof IsolatedSaltPath isolatedSaltPath) {
            return resolveSaltPath(isolatedSaltPath);
        }

        throw new IllegalArgumentException("Unsupported annotation " + annotation.getClass().getName());
    }

    @Override
    public boolean supportsParameter(ParameterContext parameterContext, ExtensionContext extensionContext) {
        return parameterContext.isAnnotated(IsolatedSaltPath.class);
    }

    @Override
    public Object resolveParameter(ParameterContext parameterContext, ExtensionContext extensionContext)
        throws ParameterResolutionException {
        if (!Path.class.equals(parameterContext.getParameter().getType())) {
            throw new ParameterResolutionException(
                "Only parameters of type Path can be annotated with @" + IsolatedSaltPath.class.getSimpleName()
            );
        }

        // The isolated root is installed before each test, so it is not active in these executables
        var executable = parameterContext.getDeclaringExecutable();
        if (executable.isAnnotationPresent(BeforeAll.class) || executable.isAnnotationPresent(AfterAll.class) ||
                executable instanceof Constructor<?>) {
            throw new ParameterResolutionException(
                "@" + IsolatedSaltPath.class.getSimpleName() +
                    " parameters are only supported in test methods, @BeforeEach, and @AfterEach"
            );
        }

        return resolveSaltPath(parameterContext.findAnnotation(IsolatedSaltPath.class).orElseThrow());
    }

    private static Path resolveSaltPath(IsolatedSaltPath annotation) {
        SaltDirectories saltDirectories = SaltDirectoriesProvider.getInstance();
        if (!(saltDirectories instanceof TemporarySaltDirectories temporarySaltDirectories)) {
            throw new IllegalStateException("Unexpected instance " + saltDirectories.getClass().getName());
        }

        return temporarySaltDirectories.get(annotation.directory());
    }

    private class TemporarySaltRoot implements AutoCloseable, CloseableResource {

        private final Path saltRoot;

        /** Whether this root has been created and made the active one. */
        private boolean configured;

        private TemporarySaltRoot() {
            try {
                saltRoot = Files.createTempDirectory("salt");
                configured = false;
            }
            catch (IOException ex) {
                throw new UncheckedIOException("Unable to create temporary salt root", ex);
            }
        }

        /**
         * Makes {@link TemporarySaltDirectories} use this root, after creating below it the default directories and
         * the additional ones.
         *
         * <p>Repeated calls on this resource are no-ops after setup completes.
         *
         * @param additionalDirectories the directories to create below the root, in addition to the default ones
         * @throws IOException if a directory cannot be created
         */
        public synchronized void create(Set<SaltDirectoryType> additionalDirectories) throws IOException {
            if (configured) {
                return;
            }

            TemporarySaltDirectories.configurePath(saltRoot, additionalDirectories);
            configured = true;
        }

        /**
         * Makes the default root of {@link TemporarySaltDirectories} active again, if this root was the active one,
         * and deletes this temporary root.
         * <p>
         * JUnit invokes this method when the extension context's store is closed. The deletion is best-effort: files
         * that cannot be deleted are left behind without any report.
         */
        @Override
        public synchronized void close() throws Exception {
            if (configured) {
                TemporarySaltDirectories.restoreDefaultPath();
                configured = false;
            }

            FileUtils.deleteQuietly(saltRoot.toFile());
        }
    }
}
