# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""Manage the Btrfs root filesystem snapshots through Snapper."""

import csv
import json
import logging

from salt.exceptions import CommandExecutionError

__salt__ = {}
__grains__ = {}
_LOG = logging.getLogger(__name__)
_SNAPPER = ["snapper", "--no-dbus", "--config", "root"]


# pylint: disable-next=invalid-name
def __virtual__():
    """Load on Linux systems."""
    if __grains__.get("kernel") == "Linux":
        return True
    return False, "The snapshots module requires Linux."


def _run(command):
    result = __salt__["cmd.run_all"](command, python_shell=False)
    if result["retcode"]:
        raise CommandExecutionError(
            result.get("stderr") or result.get("stdout") or f"{command[0]} failed"
        )
    return result["stdout"]


def _require_btrfs_root():
    filesystem = _run(
        [
            "findmnt",
            "--noheadings",
            "--first-only",
            "--output",
            "FSTYPE",
            "--target",
            "/",
        ]
    )
    if filesystem.strip() != "btrfs":
        raise CommandExecutionError("The root filesystem is not Btrfs.")

    configs = _run(
        [
            "snapper",
            "--no-dbus",
            "--csvout",
            "list-configs",
            "--columns",
            "config,subvolume",
        ]
    )
    if ["root", "/"] not in csv.reader(configs.splitlines()):
        raise CommandExecutionError(
            "Snapper is not configured for the root filesystem."
        )


def _list_snapshots():
    return _run([*_SNAPPER, "--json", "list"])


def _updated_inventory():
    # A failed inventory refresh must not cause an already completed change to be retried.
    try:
        return _list_snapshots()
    except CommandExecutionError as error:
        _LOG.warning("Could not refresh Btrfs snapshots: %s", error)
        return ""


def inventory():
    """Return the optional Snapper inventory for the package profile."""
    try:
        _require_btrfs_root()
        return _list_snapshots()
    except CommandExecutionError as error:
        _LOG.debug("Snapper inventory is unavailable: %s", error)
        return ""


def create(description=""):
    """Create a single root snapshot without changing the boot default."""
    if (
        not isinstance(description, str)
        or len(description) > 255
        or "\x00" in description
    ):
        raise CommandExecutionError("Invalid snapshot description.")

    _require_btrfs_root()
    command = [*_SNAPPER, "create", "--type", "single", "--print-number"]
    if description.strip():
        command.extend(["--description", description.strip()])
    number = _run(command).strip()
    return {"number": number, "snapshots": _updated_inventory()}


def delete(number=None):
    """Delete a root snapshot after checking its current boot status."""
    # Uyuni rereads scheduled action pillars as an untyped JSON map.
    if isinstance(number, float) and number.is_integer():
        number = int(number)
    if (
        isinstance(number, bool)
        or not isinstance(number, int)
        or not 0 < number <= 0xFFFFFFFF
    ):
        raise CommandExecutionError("A valid positive snapshot number is required.")

    _require_btrfs_root()
    inventory_json = _list_snapshots()
    try:
        entries = json.loads(inventory_json)["root"]
        if not isinstance(entries, list):
            raise TypeError("expected a list of root snapshots")
        snapshots = {}
        for entry in entries:
            if not isinstance(entry, dict):
                raise TypeError("invalid snapshot in root inventory")
            entry_number = entry["number"]
            if isinstance(entry_number, bool) or not isinstance(entry_number, int):
                raise TypeError("invalid snapshot number in root inventory")
            snapshots[entry_number] = entry
    except (ValueError, TypeError, KeyError) as error:
        raise CommandExecutionError("Could not read the Snapper inventory.") from error

    snapshot = snapshots.get(number)
    if snapshot is None:
        return {"number": number, "snapshots": inventory_json}
    if snapshot.get("active") or snapshot.get("default"):
        raise CommandExecutionError(
            f"Snapshot {number} is active or the next boot default."
        )

    _run([*_SNAPPER, "delete", str(number)])
    return {"number": number, "snapshots": _updated_inventory()}
