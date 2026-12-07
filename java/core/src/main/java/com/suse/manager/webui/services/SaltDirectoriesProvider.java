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

public final class SaltDirectoriesProvider {

    private SaltDirectoriesProvider() {
        // Prevent instantiation
    }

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
