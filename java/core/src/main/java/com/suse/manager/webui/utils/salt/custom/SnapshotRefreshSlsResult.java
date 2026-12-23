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
package com.suse.manager.webui.utils.salt.custom;

import com.suse.salt.netapi.results.CmdResult;
import com.suse.salt.netapi.results.StateApplyResult;

import com.google.gson.annotations.SerializedName;

import java.util.Optional;

/**
 * Object representation of snapshot command results returned by state.apply.
 */
public class SnapshotRefreshSlsResult {

    public static final String SNAPPER_LIST_SNAPSHOTS =
            "cmd_|-snapper-list-snapshots_|-snapper --json --no-dbus list_|-run";
    public static final String PACKAGE_SNAPPER_LIST_SNAPSHOTS =
            "cmd_|-package-profile-snapper-list-snapshots_|-snapper --json --no-dbus list_|-run";

    @SerializedName(SNAPPER_LIST_SNAPSHOTS)
    private Optional<StateApplyResult<CmdResult>> snapperSnapshots = Optional.empty();

    @SerializedName(PACKAGE_SNAPPER_LIST_SNAPSHOTS)
    private Optional<StateApplyResult<CmdResult>> packageSnapperSnapshots = Optional.empty();

    /**
     * Get the raw stdout from {@code snapper --json --no-dbus list}.
     * @return raw snapper JSON output, or empty
     */
    public Optional<String> getSnapperRawStdout() {
        return getRawStdout(snapperSnapshots);
    }

    /**
     * Get the raw stdout from the package profile update snapshot command.
     * @return raw snapper JSON output, or empty
     */
    public Optional<String> getPackageRefreshSnapperRawStdout() {
        return getRawStdout(packageSnapperSnapshots);
    }

    private Optional<String> getRawStdout(Optional<StateApplyResult<CmdResult>> result) {
        return result
                .map(StateApplyResult::getChanges)
                .map(CmdResult::getStdout)
                .filter(out -> !out.isBlank());
    }
}
