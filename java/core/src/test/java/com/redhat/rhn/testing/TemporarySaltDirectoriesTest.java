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

import com.suse.manager.webui.services.SaltDirectories;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tests for {@link TemporarySaltDirectories}.
 */
class TemporarySaltDirectoriesTest {

    private final TemporarySaltDirectories directories = new TemporarySaltDirectories();

    /**
     * Guards against the drift between {@link SaltDirectories} and {@link SaltDirectoryType}: a directory getter
     * without a type, a type without a getter, or a getter wired to the wrong type must fail this test.
     */
    @Test
    void testEverySaltDirectoryTypeIsExposedByExactlyOneGetter() throws Exception {
        List<Method> getters = Arrays.stream(SaltDirectories.class.getMethods())
            .filter(method -> Modifier.isAbstract(method.getModifiers()))
            .filter(method -> method.getParameterCount() == 0 && method.getReturnType() == Path.class)
            .toList();

        Set<Path> pathsFromGetters = new HashSet<>();
        for (Method getter : getters) {
            pathsFromGetters.add((Path) getter.invoke(directories));
        }

        Set<Path> pathsFromTypes = Arrays.stream(SaltDirectoryType.values())
            .map(directories::get)
            .collect(Collectors.toSet());

        assertEquals(SaltDirectoryType.values().length, getters.size());
        assertEquals(pathsFromTypes, pathsFromGetters);
    }
}
