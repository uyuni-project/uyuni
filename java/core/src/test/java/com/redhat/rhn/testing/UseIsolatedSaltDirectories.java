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

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.ResourceAccessMode;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Gives the annotated test, or every test of the annotated class, its own isolated Salt directories.
 * <p>
 * By default all the tests share one temporary root for the Salt directories (see {@link TemporarySaltDirectories}),
 * where the files written by a test stay visible to the following ones. With this annotation each test runs on a
 * new root that holds the default directories (see {@link SaltDirectoryType#defaultDirectories()}) and the ones
 * listed in {@link #additionalDirectories()}, and that is deleted when the test ends. Use it for tests that assert on
 * the content of the Salt directories, or that need other directories to exist.
 * <p>
 * The closest annotation applies: the one on the test method, otherwise the one on its class, otherwise the one on
 * an enclosing class of a {@code @Nested} class. The annotations are not merged, and a class annotation is also
 * inherited by its subclasses. Fields and parameters of type {@link java.nio.file.Path} annotated with
 * {@link IsolatedSaltPath} receive the path of a directory of the isolated root; they are injected only on tests
 * that carry this annotation. Without it, a field is left {@code null} and a parameter fails to resolve.
 * <p>
 * The active root is process-wide, so the other tests would see the isolated root while it is active. When the tests
 * are executed in parallel, the annotation therefore takes the JUnit lock {@link Resources#GLOBAL} for writing: the
 * tests that use it run alone, and the rest of the tests wait for them.
 * <p>
 * The test configuration must select {@link TemporarySaltDirectories} with {@code java.salt_directories_class},
 * otherwise the isolation has no effect on the code under test.
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Inherited
@ExtendWith(SaltTestCaseExtension.class)
@ResourceLock(value = Resources.GLOBAL, mode = ResourceAccessMode.READ_WRITE)
public @interface UseIsolatedSaltDirectories {

    /**
     * The directories to create in the isolated root before the test runs, in addition to the default ones. The
     * remaining directories do not exist when the test starts, so code that expects them must create them.
     *
     * @return the directories to create in addition to the default ones, none by default
     */
    SaltDirectoryType[] additionalDirectories() default {};
}
