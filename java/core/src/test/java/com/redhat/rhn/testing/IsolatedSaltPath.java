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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a field, or a parameter, of type {@link java.nio.file.Path} that is filled with the path of a Salt directory
 * of the isolated root.
 * <p>
 * A field can have any visibility, can be declared in a superclass of the test and is injected before each test.
 * A parameter is resolved when its method is invoked and is supported in test methods, {@code @BeforeEach} and
 * {@code @AfterEach} methods. It is rejected in constructors and in {@code @BeforeAll} and {@code @AfterAll}
 * methods, where the isolated root is not active. A test can have several annotated fields and parameters, for
 * example one for each directory.
 * <p>
 * The value is the path of the directory in the root of the current test, so it is different for every test. The
 * directory exists only if it is listed in {@link UseIsolatedSaltDirectories#additionalDirectories()}. The injection
 * only happens on tests carrying {@link UseIsolatedSaltDirectories}, which is what registers the extension: without
 * it a field is left {@code null} and a parameter fails to resolve.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface IsolatedSaltPath {

    /**
     * The Salt directory to inject.
     *
     * @return the type of Salt directory whose path is injected
     */
    SaltDirectoryType directory();
}
