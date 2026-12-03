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
package com.redhat.rhn.manager.action.chaintemplate;

import com.redhat.rhn.domain.action.Action;
import com.redhat.rhn.domain.action.ActionChain;
import com.redhat.rhn.domain.action.ActionTypeEnum;
import com.redhat.rhn.domain.rhnpackage.PackageArch;
import com.redhat.rhn.domain.rhnpackage.PackageEvrFactory;
import com.redhat.rhn.domain.rhnpackage.PackageFactory;
import com.redhat.rhn.domain.rhnpackage.PackageType;
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.action.ActionChainManager;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import com.suse.manager.webui.services.SaltParameters;

import org.apache.commons.lang3.StringUtils;

import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Step installing, removing or updating packages. Installing and removing take a package name and optionally
 * an architecture and a version (with release and epoch); without them the package is installed or removed as
 * it is, whatever its architecture or version. The latest mode takes names and an optional architecture only.
 * @param mode whether the packages are installed, removed or brought to their latest version
 * @param packages the packages, at least one
 */
public record PackagesPayload(Mode mode, List<PackageItem> packages) implements StepPayload {

    public static final String TYPE = "packages";

    private static final String DEB_SUFFIX = "-deb";
    private static final String DUMMY_RELEASE = "X";

    /**
     * What the step does with the packages.
     */
    public enum Mode {
        INSTALLED,
        REMOVED,
        LATEST
    }

    /**
     * A package. The architecture and the version are optional; the latest mode takes no version.
     * @param name the package name
     * @param arch the architecture label, e.g. x86_64 or amd64 (or amd64-deb), null for any
     * @param epoch the epoch, null for none; needs a version
     * @param version the version, null for any version
     * @param release the release, null for none; needs a version
     */
    public record PackageItem(String name, String arch, String epoch, String version, String release) {

        /**
         * Validating constructor.
         * @param name the package name
         * @param arch the architecture label, null or empty for none
         * @param epoch the epoch, null or empty for none
         * @param version the version, null or empty for none
         * @param release the release, null or empty for none
         */
        public PackageItem {
            if (StringUtils.isBlank(name)) {
                throw new IllegalArgumentException("The name of a package is required");
            }
            arch = StringUtils.isBlank(arch) ? null : arch;
            epoch = StringUtils.isBlank(epoch) ? null : epoch;
            version = StringUtils.isBlank(version) ? null : version;
            release = StringUtils.isBlank(release) ? null : release;
        }

        private void requireConsistentVersion() {
            if (version == null && (epoch != null || release != null)) {
                throw new IllegalArgumentException("The epoch and the release of a package need a version");
            }
        }

        private void requireVersionForSaltMinion() {
            // Installing a package that is there changes nothing, so only a concrete version can be an upgrade,
            // which action chains handle in a chunk of its own.
            if (version == null && SaltParameters.SALT_MINION_PACKAGES.contains(name)) {
                throw new IllegalArgumentException("The package " + name + " needs a version to be installed");
            }
        }

        private void requireNoVersion() {
            if (epoch != null || version != null || release != null) {
                throw new IllegalArgumentException("Packages of a latest step must not have epoch, version or release");
            }
        }

        private Map<String, Long> toLatestPackageMap() {
            Map<String, Long> packageMap = new HashMap<>();
            packageMap.put("name_id", PackageFactory.lookupOrCreatePackageByName(name).getId());
            if (arch != null) {
                packageMap.put("arch_id", lookupArch().getId());
            }
            return packageMap;
        }

        private PackageArch lookupArch() {
            PackageArch packageArch = PackageFactory.lookupPackageArchByLabel(arch);
            if (packageArch == null) {
                // Debian architectures are stored with a -deb suffix, but Salt and users write amd64
                packageArch = PackageFactory.lookupPackageArchByLabel(arch + DEB_SUFFIX);
            }
            if (packageArch == null) {
                throw new IllegalArgumentException("Unknown package architecture: " + arch);
            }
            return packageArch;
        }

        private Map<String, Long> toPackageMap() {
            Map<String, Long> packageMap = new HashMap<>();
            packageMap.put("name_id", PackageFactory.lookupOrCreatePackageByName(name).getId());
            PackageArch packageArch = arch == null ? null : lookupArch();
            if (packageArch != null) {
                packageMap.put("arch_id", packageArch.getId());
            }
            if (version != null) {
                // The package type is known from the architecture only; without it the version is looked up as
                // an RPM version, which has the same epoch, version and release fields.
                PackageType type = packageArch == null ? PackageType.RPM : packageArch.getArchType().getPackageType();
                // a missing release is stored as the dummy release X, which is not sent to the minion
                packageMap.put("evr_id", PackageEvrFactory.lookupOrCreatePackageEvr(epoch, version,
                        release == null ? DUMMY_RELEASE : release, type).getId());
            }
            return packageMap;
        }
    }

    /**
     * Validating constructor.
     * @param mode whether the packages are installed, removed or brought to their latest version
     * @param packages the packages, at least one
     */
    public PackagesPayload {
        if (mode == null) {
            throw new IllegalArgumentException("The mode of a package step is required");
        }
        if (packages == null || packages.isEmpty()) {
            throw new IllegalArgumentException("A package step needs at least one package");
        }
        packages = List.copyOf(packages);
        packages.forEach(mode == Mode.LATEST ? PackageItem::requireNoVersion : PackageItem::requireConsistentVersion);
        if (mode == Mode.INSTALLED) {
            packages.forEach(PackageItem::requireVersionForSaltMinion);
        }
    }

    @Override
    public String stepType() {
        return TYPE;
    }

    @Override
    public ActionTypeEnum actionType() {
        return switch (mode) {
            case INSTALLED -> ActionTypeEnum.TYPE_PACKAGES_UPDATE;
            case REMOVED -> ActionTypeEnum.TYPE_PACKAGES_REMOVE;
            case LATEST -> ActionTypeEnum.TYPE_APPLY_STATES;
        };
    }

    @Override
    public void validateReferences() {
        packages.stream().filter(item -> item.arch() != null).forEach(PackageItem::lookupArch);
        if (mode == Mode.LATEST) {
            packages.forEach(item -> ActionChainManager.validateLatestPackageName(item.name()));
        }
    }

    @Override
    public Collection<Action> schedule(User user, List<Long> serverIds, Date earliest, ActionChain chain)
            throws TaskomaticApiException {
        return switch (mode) {
            case INSTALLED -> ActionChainManager.schedulePackageInstalls(user, serverIds,
                    packages.stream().map(PackageItem::toPackageMap).toList(), earliest, chain);
            case REMOVED -> ActionChainManager.schedulePackageRemovals(user, serverIds,
                    packages.stream().map(PackageItem::toPackageMap).toList(), earliest, chain);
            case LATEST -> ActionChainManager.schedulePackageLatest(user, serverIds,
                    packages.stream().map(PackageItem::toLatestPackageMap).toList(), earliest, chain);
        };
    }
}
