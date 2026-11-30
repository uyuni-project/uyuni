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
import java.util.List;
import java.util.Map;

/**
 * Step installing or removing packages. The first version supports concrete package versions only:
 * the Salt package states need name, architecture and version of every package.
 * @param mode whether the packages are installed or removed
 * @param packages the packages, at least one
 */
public record PackagesPayload(Mode mode, List<PackageItem> packages) implements StepPayload {

    public static final String TYPE = "packages";

    /**
     * What the step does with the packages.
     */
    public enum Mode {
        INSTALLED,
        REMOVED
    }

    /**
     * A package with a concrete version.
     * @param name the package name
     * @param arch the architecture label, e.g. x86_64 or amd64-deb
     * @param epoch the epoch, null for none
     * @param version the version
     * @param release the release
     */
    public record PackageItem(String name, String arch, String epoch, String version, String release) {

        /**
         * Validating constructor.
         * @param name the package name
         * @param arch the architecture label
         * @param epoch the epoch, null or empty for none
         * @param version the version
         * @param release the release
         */
        public PackageItem {
            if (StringUtils.isAnyBlank(name, arch, version) || release == null) {
                throw new IllegalArgumentException("Name, architecture, version and release of a package are required");
            }
            epoch = StringUtils.isBlank(epoch) ? null : epoch;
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
     * @param mode whether the packages are installed or removed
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
    }

    @Override
    public String stepType() {
        return TYPE;
    }

    @Override
    public ActionTypeEnum actionType() {
        return mode == Mode.INSTALLED ? ActionTypeEnum.TYPE_PACKAGES_UPDATE : ActionTypeEnum.TYPE_PACKAGES_REMOVE;
    }

    @Override
    public void validateReferences() {
        packages.forEach(PackageItem::lookupArch);
    }

    @Override
    public Collection<Action> schedule(User user, List<Long> serverIds, Date earliest, ActionChain chain)
            throws TaskomaticApiException {
        List<Map<String, Long>> packageMaps = packages.stream().map(PackageItem::toPackageMap).toList();
        return switch (mode) {
            case INSTALLED -> ActionChainManager.schedulePackageInstalls(user, serverIds, packageMaps, earliest,
                    chain);
            case REMOVED -> ActionChainManager.schedulePackageRemovals(user, serverIds, packageMaps, earliest,
                    chain);
        };
    }
}
