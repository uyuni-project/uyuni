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

import com.redhat.rhn.common.conf.Config;

/**
 * Gives access to the {@link SaltDirectories} implementation used by the application.
 * <p>
 * The implementation is the one that returns the real system locations, unless the
 * {@code java.salt_directories_class} configuration property names a different one. The property exists for the unit
 * tests, which use it to redirect all the Salt paths to temporary directories. It is not meant to be set in a
 * production configuration. The configured class must implement {@link SaltDirectories} and have a public
 * no-argument constructor.
 * <p>
 * The implementation is resolved the first time it is requested and never changes afterward. If the configured class
 * cannot be instantiated, every request fails.
 */
public final class SaltDirectoriesProvider {

    private SaltDirectoriesProvider() {
        // Prevent instantiation
    }

    /**
     * @return the {@link SaltDirectories} implementation. The instance is the same for the lifetime of the JVM and can
     * be kept, but the paths it returns must not (see {@link SaltDirectories}).
     */
    public static SaltDirectories getInstance() {
        return SingletonHolder.INSTANCE;
    }

    private static final class SingletonHolder {

        private static final SaltDirectories INSTANCE = resolveInstance();

        private static SaltDirectories resolveInstance() {
            String className = Config.get().getString("java.salt_directories_class");
            if (className == null) {
                return new SystemSaltDirectories();
            }

            try {
                Class<? extends SaltDirectories> clazz = Class.forName(className).asSubclass(SaltDirectories.class);
                return clazz.getDeclaredConstructor().newInstance();
            }
            catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Unable to create SaltDirectories implementation " + className, ex);
            }
        }
    }
}
