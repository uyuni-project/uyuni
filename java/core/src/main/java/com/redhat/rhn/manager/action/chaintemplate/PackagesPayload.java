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
import com.redhat.rhn.domain.user.User;
import com.redhat.rhn.manager.action.ActionChainManager;
import com.redhat.rhn.taskomatic.TaskomaticApiException;

import org.apache.commons.lang3.StringUtils;

import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Step installing, removing or updating packages. Installing and removing use concrete package versions: the
 * Salt package states need name, architecture and version of every package. The latest mode takes names and an
 * optional architecture only.
 * @param mode whether the packages are installed, removed or brought to their latest version
 * @param packages the packages, at least one
 */
public record PackagesPayload(Mode mode, List<PackageItem> packages) implements StepPayload {

    public static final String TYPE = "packages";

    /**
     * What the step does with the packages.
     */
    public enum Mode {
        INSTALLED,
        REMOVED,
        LATEST
    }

    /**
     * A package, with a concrete version unless the step brings packages to their latest version.
     * @param name the package name
     * @param arch the architecture label, e.g. x86_64 or amd64-deb; optional for the latest mode
     * @param epoch the epoch, null for none
     * @param version the version, null for the latest mode
     * @param release the release, null for the latest mode
     */
    public record PackageItem(String name, String arch, String epoch, String version, String release) {

        /**
         * Validating constructor.
         * @param name the package name
         * @param arch the architecture label, null or empty for none
         * @param epoch the epoch, null or empty for none
         * @param version the version
         * @param release the release
         */
        public PackageItem {
            if (StringUtils.isBlank(name)) {
                throw new IllegalArgumentException("The name of a package is required");
            }
            arch = StringUtils.isBlank(arch) ? null : arch;
            epoch = StringUtils.isBlank(epoch) ? null : epoch;
        }

        private void requireVersion() {
            if (arch == null || StringUtils.isBlank(version) || release == null) {
                throw new IllegalArgumentException("Name, architecture, version and release of a package are required");
            }
        }

        private void requireNoVersion() {
            if (epoch != null || StringUtils.isNotBlank(version) || StringUtils.isNotBlank(release)) {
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
                throw new IllegalArgumentException("Unknown package architecture: " + arch);
            }
            return packageArch;
        }

        private Map<String, Long> toPackageMap() {
            PackageArch packageArch = lookupArch();
            return Map.of(
                    "name_id", PackageFactory.lookupOrCreatePackageByName(name).getId(),
                    "evr_id", PackageEvrFactory.lookupOrCreatePackageEvr(epoch, version, release,
                            packageArch.getArchType().getPackageType()).getId(),
                    "arch_id", packageArch.getId());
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
        packages.forEach(mode == Mode.LATEST ? PackageItem::requireNoVersion : PackageItem::requireVersion);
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
