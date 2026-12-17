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

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The kinds of Salt directories provided by {@link TemporarySaltDirectories}. Each constant matches one directory
 * getter of {@link SaltDirectories}.
 * <p>
 * Tests use the constants to choose which directories to create in addition to the default ones with
 * {@link UseIsolatedSaltDirectories}, and which directory to inject into a field or a parameter with
 * {@link IsolatedSaltPath}.
 */
public enum SaltDirectoryType {

    /**
     * The directory returned by {@link SaltDirectories#getStateFilesDirectory()}. It exists by default, because
     * some code creates a sub-directory in it without creating the parents.
     */
    STATE_FILES(true),

    /** The directory returned by {@link SaltDirectories#getImagePillarDirectory()}. */
    IMAGE_PILLAR(false),

    /**
     * The directory returned by {@link SaltDirectories#getTemporaryDirectory()}. It exists by default, because the
     * code creates temporary files in it without creating it first.
     */
    TEMPORARY(true),

    /** The directory returned by {@link SaltDirectories#getMinionUploadCacheDirectory()}. */
    MINIONS_UPLOAD_CACHE(false),

    /**
     * The directory returned by {@link SaltDirectories#getSshDirectory()}. It does not exist by default, because the
     * bootstrap checks the ownership of {@code known_hosts} with an external command only when the directory exists.
     */
    SSH(false);

    private static final Set<SaltDirectoryType> DEFAULT_DIRECTORIES = Collections.unmodifiableSet(
        Arrays.stream(values())
            .filter(type -> type.existsByDefault)
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(SaltDirectoryType.class)))
    );

    private final boolean existsByDefault;

    SaltDirectoryType(boolean existsByDefaultIn) {
        existsByDefault = existsByDefaultIn;
    }

    /**
     * @return the name of the folder that holds this directory below a temporary root: the constant name in lower
     * case, for example {@code state_files} for {@link #STATE_FILES}
     */
    public String directoryName() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * @return an unmodifiable set with the directories that exist by default in every root, as they do in production:
     * the ones that the code under test expects to find without creating them
     */
    public static Set<SaltDirectoryType> defaultDirectories() {
        return DEFAULT_DIRECTORIES;
    }
}
