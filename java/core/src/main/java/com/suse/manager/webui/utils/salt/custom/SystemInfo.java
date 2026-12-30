/*
 * Copyright (c) 2019 SUSE LLC
 *
 * This software is licensed to you under the GNU General Public License,
 * version 2 (GPLv2). There is NO WARRANTY for this software, express or
 * implied, including the implied warranties of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. You should have received a copy of GPLv2
 * along with this software; if not, see
 * http://www.gnu.org/licenses/old-licenses/gpl-2.0.txt.
 *
 * SPDX-License-Identifier: GPL-2.0-only
 *
 * Red Hat trademarks are not licensed under GPLv2. No permission is
 * granted to use or replicate Red Hat trademarks that are incorporated
 * in this software or its documentation.
 */

package com.suse.manager.webui.utils.salt.custom;

import com.suse.manager.reactor.utils.ValueMap;
import com.suse.salt.netapi.results.Ret;
import com.suse.salt.netapi.results.StateApplyResult;

import com.google.gson.annotations.SerializedName;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Represent grains data of a minion
 */
public class SystemInfo {

    @SerializedName("module_|-status_uptime_|-status.uptime_|-run")
    private StateApplyResult<Ret<Map<String, Object>>> upTime;
    // support both grains.item and grains.items
    @SerializedName("module_|-grains_update_|-grains.item_|-run")
    private StateApplyResult<Ret<Map<String, Object>>> grains;
    @SerializedName("module_|-grains_update_|-grains.items_|-run")
    private StateApplyResult<Ret<Map<String, Object>>> grainsFull;
    @SerializedName("module_|-kernel_live_version_|-sumautil.get_kernel_live_version_|-run")
    private StateApplyResult<Ret<KernelLiveVersionInfo>> kernelLiveVersion;

    /**
     * Gets grains in key/value pair.
     *
     * @return the grains
     */
    public ValueMap getGrains() {
        if (grainsFull != null) {
            return new ValueMap(grainsFull.getChanges().getRet());
        }
        if (grains != null) {
            return new ValueMap(grains.getChanges().getRet());
        }
        return new ValueMap(new HashMap<>());
    }

    /**
     * Gets the transactional grain when it is a boolean.
     *
     * @return the transactional grain
     */
    public Optional<Boolean> getTransactional() {
        return getGrains().getOptionalAsBoolean("transactional");
    }

    /**
     * Gets the uptime of minion in seconds returned by status.uptime modules
     *
     * @return the grains
     */
    public Optional<Number> getUptimeSeconds() {
        if (upTime != null && upTime.getChanges().getRet() != null) {
            return Optional.of((Number)upTime.getChanges().getRet().get("seconds"));
        }
        else {
            return Optional.empty();
        }
    }

    /**
     * Get the kernelrelease grain
     * @return kernelrelease grain
     */
    public Optional<String> getKerneRelese() {
       return getGrains().getOptionalAsString("kernelrelease");
    }

    /**
     * Get the kernel live patch version, if exists
     *
     * @return the kernel live patch version
     */
    public Optional<String> getKernelLiveVersion() {
        return Optional.ofNullable(kernelLiveVersion)
                .map(StateApplyResult::getChanges)
                .map(Ret::getRet)
                .map(KernelLiveVersionInfo::getKernelLiveVersion);
    }

    /**
     * @return whether the Salt response contains the live patch state
     */
    public boolean hasKernelLiveVersionResult() {
        return kernelLiveVersion != null;
    }

    /**
     * Get the master grain
     * @return master grain
     */
    public Optional<String> getMaster() {
       return getGrains().getOptionalAsString("master");
    }
}
