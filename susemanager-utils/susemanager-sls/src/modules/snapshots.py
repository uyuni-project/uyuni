# SPDX-FileCopyrightText: 2026 Jamal Raza Ansari <asjamalraza@gmail.com>
#
# SPDX-License-Identifier: Apache-2.0

"""Manage the Btrfs root filesystem snapshots through Snapper."""

import json
import logging
from datetime import datetime

from salt.exceptions import CommandExecutionError

try:
    import dbus
except ImportError:
    dbus = None

__salt__ = {}
__grains__ = {}
_LOG = logging.getLogger(__name__)
_CONFIG = "root"
_SNAPPER_SERVICE = "org.opensuse.Snapper"


# pylint: disable-next=invalid-name
def __virtual__():
    """Load on Linux systems."""
    if __grains__.get("kernel") == "Linux":
        return True
    return False, "The snapshots module requires Linux."


def _require_btrfs_root():
    if dbus is None or "snapper.list_configs" not in __salt__:
        raise CommandExecutionError("The Salt Snapper module is not available.")

    filesystem = __salt__["cmd.run_all"](
        [
            "findmnt",
            "--noheadings",
            "--first-only",
            "--output",
            "FSTYPE",
            "--target",
            "/",
        ],
        python_shell=False,
    )
    if filesystem["retcode"] or filesystem["stdout"].strip() != "btrfs":
        raise CommandExecutionError("The root filesystem is not Btrfs.")

    config = __salt__["snapper.list_configs"]().get(_CONFIG, {})
    if config.get("SUBVOLUME") != "/":
        raise CommandExecutionError(
            "Snapper is not configured for the root filesystem."
        )


def _snapper_boot_state():
    # Salt's snapper.list_snapshots does not expose the boot flags.
    try:
        proxy = dbus.Interface(
            dbus.SystemBus().get_object(_SNAPPER_SERVICE, "/org/opensuse/Snapper"),
            _SNAPPER_SERVICE,
        )
        has_active, active = proxy.GetActiveSnapshot(_CONFIG)
        has_default, default = proxy.GetDefaultSnapshot(_CONFIG)
    except dbus.DBusException as error:
        raise CommandExecutionError(
            f"Could not read Snapper boot status: {error}"
        ) from error
    return proxy, active if has_active else None, default if has_default else None


def _list_snapshots():
    snapshots = __salt__["snapper.list_snapshots"](config=_CONFIG)
    proxy, active, default = _snapper_boot_state()

    # Exclusive size is only available when Snapper can read quota data.
    try:
        proxy.CalculateUsedSpace(_CONFIG)
    except dbus.DBusException:
        proxy = None

    entries = []
    for snapshot in snapshots:
        number = snapshot["id"]
        if number == 0:
            continue
        entry = {
            "number": number,
            "type": snapshot["type"],
            "date": datetime.fromtimestamp(snapshot["timestamp"]).strftime(
                "%Y-%m-%d %H:%M:%S"
            ),
            "user": snapshot["user"],
            "description": snapshot["description"],
            "cleanup": snapshot["cleanup"],
            "userdata": snapshot["userdata"],
            "pre-number": snapshot.get("pre"),
            "active": number == active,
            "default": number == default,
        }
        if proxy is not None:
            try:
                entry["used-space"] = proxy.GetUsedSpace(_CONFIG, number)
            except dbus.DBusException:
                pass
        entries.append(entry)
    return json.dumps({_CONFIG: entries})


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
    number = __salt__["snapper.create_snapshot"](
        config=_CONFIG, description=description.strip(), cleanup_algorithm=""
    )
    return {"number": str(number), "snapshots": _updated_inventory()}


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
    snapshots = __salt__["snapper.list_snapshots"](config=_CONFIG)
    _, active, default = _snapper_boot_state()
    if number in (active, default):
        raise CommandExecutionError(
            f"Snapshot {number} is active or the next boot default."
        )

    if any(snapshot["id"] == number for snapshot in snapshots):
        __salt__["snapper.delete_snapshot"]([number], config=_CONFIG)
    return {"number": number, "snapshots": _updated_inventory()}
