# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-3.0-or-later
"""Test suite for spacecmd.actionchain."""

import base64
import types
from unittest.mock import MagicMock, patch
import xmlrpc.client as xmlrpclib

import pytest

from helpers import shell as base_shell
import spacecmd.actionchain as actionchain_mod
from spacecmd.shell import SpacewalkShell


@pytest.fixture(name="shell")
def actionchain_shell(base_shell):  # pylint: disable=redefined-outer-name
    """Return a mocked shell with actionchain methods bound."""
    for name, obj in vars(actionchain_mod).items():
        if (
            callable(obj)
            and getattr(obj, "__module__", None) == actionchain_mod.__name__
        ):
            setattr(base_shell, name, types.MethodType(obj, base_shell))
    return base_shell


def _setup_systems(shell, mapping=None):
    if mapping is None:
        mapping = {"host1.example.com": 101}
    shell.ssm = {}
    shell.expand_systems = MagicMock(return_value=list(mapping.keys()))
    shell.get_system_id = MagicMock(side_effect=lambda name: mapping.get(name))


def test_shell_exposes_actionchain_commands():
    expected = [
        "do_actionchain_list",
        "do_actionchain_listactions",
        "do_actionchain_create",
        "do_actionchain_delete",
        "do_actionchain_rename",
        "do_actionchain_removeaction",
        "do_actionchain_schedule",
        "do_actionchain_addreboot",
        "do_actionchain_addapplyhighstate",
        "do_actionchain_adderrata",
        "do_actionchain_addpackageinstall",
        "do_actionchain_addpackageremove",
        "do_actionchain_addpackageupgrade",
        "do_actionchain_addpackageverify",
        "do_actionchain_addscript",
        "do_actionchain_addconfigdeploy",
        "help_actionchain_list",
        "complete_actionchain_listactions",
        "complete_actionchain_addreboot",
    ]
    for attr in expected:
        assert hasattr(SpacewalkShell, attr)


def test_actionchain_list_doreturn(shell):
    shell.client.actionchain.listChains = MagicMock(
        return_value=[
            {"label": "zebra-chain", "entrycount": 2},
            {"label": "alpha-chain", "entrycount": 0},
        ]
    )

    result = shell.do_actionchain_list("", doreturn=True)

    assert result == ["alpha-chain", "zebra-chain"]
    shell.client.actionchain.listChains.assert_called_once_with(shell.session)


def test_actionchain_list_prints_table(shell, capsys):
    shell.client.actionchain.listChains = MagicMock(
        return_value=[
            {"label": "chain-b", "entrycount": 3},
            {"label": "chain-a", "entrycount": 1},
        ]
    )

    result = shell.do_actionchain_list("")

    out = capsys.readouterr().out
    assert result is None
    assert "chain-a" in out
    assert "chain-b" in out
    assert "3" in out


def test_actionchain_list_empty(shell, capsys):
    shell.client.actionchain.listChains = MagicMock(return_value=[])

    shell.do_actionchain_list("")

    out = capsys.readouterr().out
    assert out == ""


def test_actionchain_listactions_missing_args(shell):
    shell.help_actionchain_listactions = MagicMock()
    shell.client.actionchain.listChainActions = MagicMock()

    shell.do_actionchain_listactions("")

    shell.help_actionchain_listactions.assert_called_once()
    shell.client.actionchain.listChainActions.assert_not_called()


def test_actionchain_listactions_prints_actions(shell, capsys):
    shell.client.actionchain.listChainActions = MagicMock(
        return_value=[
            {
                "id": 42,
                "label": "Reboot system",
                "type": "System reboot",
                "created": "2026-01-01",
                "earliest": "2026-01-01",
                "cuid": "host1.example.com",
            }
        ]
    )

    shell.do_actionchain_listactions("my-chain")

    out = capsys.readouterr().out
    shell.client.actionchain.listChainActions.assert_called_once_with(
        shell.session, "my-chain"
    )
    assert "42" in out
    assert "Reboot system" in out
    assert "System reboot" in out
    assert "host1.example.com" in out


def test_actionchain_listactions_fault_handled(shell):
    shell.client.actionchain.listChainActions = MagicMock(
        side_effect=xmlrpclib.Fault(1, "No such action chain")
    )

    result = shell.do_actionchain_listactions("missing-chain", doreturn=True)

    assert result == [] or result is None


def test_actionchain_create_with_arg(shell):
    shell.client.actionchain.createChain = MagicMock(return_value=10)

    shell.do_actionchain_create("patch-night")

    shell.client.actionchain.createChain.assert_called_once_with(
        shell.session, "patch-night"
    )


def test_actionchain_create_interactive(shell):
    shell.client.actionchain.createChain = MagicMock(return_value=11)

    with patch(
        "spacecmd.actionchain.prompt_user", return_value="interactive-chain"
    ) as prompt_mock:
        shell.do_actionchain_create("")

    prompt_mock.assert_called_once()
    shell.client.actionchain.createChain.assert_called_once_with(
        shell.session, "interactive-chain"
    )


def test_actionchain_create_too_many_args(shell):
    shell.help_actionchain_create = MagicMock()
    shell.client.actionchain.createChain = MagicMock()

    shell.do_actionchain_create("one two")

    shell.help_actionchain_create.assert_called_once()
    shell.client.actionchain.createChain.assert_not_called()


def test_actionchain_delete_confirmed(shell):
    shell.client.actionchain.listChains = MagicMock(
        return_value=[
            {"label": "chain-1", "entrycount": 1},
            {"label": "chain-2", "entrycount": 0},
            {"label": "other", "entrycount": 2},
        ]
    )
    shell.client.actionchain.deleteChain = MagicMock(return_value=1)
    shell.user_confirm = MagicMock(return_value=True)

    shell.do_actionchain_delete("chain-*")

    shell.user_confirm.assert_called_once()
    shell.client.actionchain.deleteChain.assert_any_call(shell.session, "chain-1")
    shell.client.actionchain.deleteChain.assert_any_call(shell.session, "chain-2")
    assert shell.client.actionchain.deleteChain.call_count == 2


def test_actionchain_delete_cancelled(shell):
    shell.client.actionchain.listChains = MagicMock(
        return_value=[{"label": "chain-1", "entrycount": 1}]
    )
    shell.client.actionchain.deleteChain = MagicMock()
    shell.user_confirm = MagicMock(return_value=False)

    shell.do_actionchain_delete("chain-1")

    shell.client.actionchain.deleteChain.assert_not_called()


def test_actionchain_delete_missing_args(shell):
    shell.help_actionchain_delete = MagicMock()
    shell.client.actionchain.deleteChain = MagicMock()

    shell.do_actionchain_delete("")

    shell.help_actionchain_delete.assert_called_once()
    shell.client.actionchain.deleteChain.assert_not_called()


def test_actionchain_rename(shell):
    shell.client.actionchain.renameChain = MagicMock(return_value=1)

    shell.do_actionchain_rename("old-name new-name")

    shell.client.actionchain.renameChain.assert_called_once_with(
        shell.session, "old-name", "new-name"
    )


def test_actionchain_rename_invalid_args(shell):
    shell.help_actionchain_rename = MagicMock()
    shell.client.actionchain.renameChain = MagicMock()

    shell.do_actionchain_rename("only-one")

    shell.help_actionchain_rename.assert_called_once()
    shell.client.actionchain.renameChain.assert_not_called()


def test_actionchain_removeaction_confirmed(shell):
    shell.client.actionchain.removeAction = MagicMock(return_value=1)
    shell.user_confirm = MagicMock(return_value=True)

    shell.do_actionchain_removeaction("my-chain 42")

    shell.user_confirm.assert_called_once()
    shell.client.actionchain.removeAction.assert_called_once_with(
        shell.session, "my-chain", 42
    )


def test_actionchain_removeaction_cancelled(shell):
    shell.client.actionchain.removeAction = MagicMock()
    shell.user_confirm = MagicMock(return_value=False)

    shell.do_actionchain_removeaction("my-chain 42")

    shell.client.actionchain.removeAction.assert_not_called()


def test_actionchain_removeaction_invalid_id(shell):
    shell.client.actionchain.removeAction = MagicMock()
    shell.user_confirm = MagicMock(return_value=True)

    shell.do_actionchain_removeaction("my-chain notanint")

    shell.client.actionchain.removeAction.assert_not_called()


def test_actionchain_schedule_with_start_time(shell):
    shell.client.actionchain.scheduleChain = MagicMock(return_value=1)
    shell.user_confirm = MagicMock(return_value=True)
    fake_dt = xmlrpclib.DateTime()

    with patch(
        "spacecmd.actionchain.parse_time_input", return_value=fake_dt
    ) as parse_mock:
        shell.do_actionchain_schedule("-s 20260101T1200 my-chain")

    parse_mock.assert_called_once_with("20260101T1200")
    shell.user_confirm.assert_called_once()
    shell.client.actionchain.scheduleChain.assert_called_once_with(
        shell.session, "my-chain", fake_dt
    )


def test_actionchain_schedule_interactive_and_cancelled(shell):
    shell.client.actionchain.scheduleChain = MagicMock()
    shell.user_confirm = MagicMock(return_value=False)
    fake_dt = xmlrpclib.DateTime()

    with patch("spacecmd.actionchain.prompt_user", return_value="") as prompt_mock:
        with patch(
            "spacecmd.actionchain.parse_time_input", return_value=fake_dt
        ) as parse_mock:
            shell.do_actionchain_schedule("my-chain")

    prompt_mock.assert_called_once()
    parse_mock.assert_called_once_with("")
    shell.client.actionchain.scheduleChain.assert_not_called()


def test_actionchain_schedule_missing_args(shell):
    shell.help_actionchain_schedule = MagicMock()
    shell.client.actionchain.scheduleChain = MagicMock()

    shell.do_actionchain_schedule("")

    shell.help_actionchain_schedule.assert_called_once()
    shell.client.actionchain.scheduleChain.assert_not_called()


def test_actionchain_addreboot(shell):
    _setup_systems(shell, {"host1.example.com": 101, "host2.example.com": 102})
    shell.client.actionchain.addSystemReboot = MagicMock(return_value=50)

    shell.do_actionchain_addreboot("my-chain host*.example.com")

    shell.client.actionchain.addSystemReboot.assert_any_call(
        shell.session, 101, "my-chain"
    )
    shell.client.actionchain.addSystemReboot.assert_any_call(
        shell.session, 102, "my-chain"
    )
    assert shell.client.actionchain.addSystemReboot.call_count == 2


def test_actionchain_addreboot_missing_args(shell):
    shell.help_actionchain_addreboot = MagicMock()
    shell.client.actionchain.addSystemReboot = MagicMock()

    shell.do_actionchain_addreboot("my-chain")

    shell.help_actionchain_addreboot.assert_called_once()
    shell.client.actionchain.addSystemReboot.assert_not_called()


def test_actionchain_addapplyhighstate_ssm(shell):
    shell.ssm = {"minion1.example.com": 201}
    shell.get_system_id = MagicMock(return_value=201)
    shell.client.actionchain.addApplyHighstate = MagicMock(return_value=60)

    shell.do_actionchain_addapplyhighstate("my-chain ssm")

    shell.client.actionchain.addApplyHighstate.assert_called_once_with(
        shell.session, 201, "my-chain"
    )


def test_actionchain_adderrata_standard_and_only_relevant(shell):
    _setup_systems(shell, {"host1.example.com": 101})
    shell.expand_errata = MagicMock(return_value=["SUSE-2026-1"])
    shell.get_erratum_id = MagicMock(return_value=9001)
    shell.client.actionchain.addErrataUpdate = MagicMock(return_value=70)

    shell.do_actionchain_adderrata("my-chain host1.example.com SUSE-2026-1")

    shell.client.actionchain.addErrataUpdate.assert_called_once_with(
        shell.session, [101], [9001], "my-chain"
    )

    shell.client.actionchain.addErrataUpdate.reset_mock()
    shell.do_actionchain_adderrata("-r my-chain host1.example.com 9002")

    shell.client.actionchain.addErrataUpdate.assert_called_once_with(
        shell.session, [101], [9002], "my-chain", True
    )


def test_actionchain_adderrata_missing_args(shell):
    shell.help_actionchain_adderrata = MagicMock()
    shell.client.actionchain.addErrataUpdate = MagicMock()

    shell.do_actionchain_adderrata("my-chain host1")

    shell.help_actionchain_adderrata.assert_called_once()
    shell.client.actionchain.addErrataUpdate.assert_not_called()


def test_actionchain_addpackageinstall(shell):
    _setup_systems(shell, {"host1.example.com": 101})
    shell.get_package_id = MagicMock(return_value=[301, 302])
    shell.get_package_names = MagicMock(return_value=[])
    shell.client.actionchain.addPackageInstall = MagicMock(return_value=80)

    shell.do_actionchain_addpackageinstall("my-chain host1.example.com vim")

    shell.client.actionchain.addPackageInstall.assert_called_once_with(
        shell.session, 101, [301, 302], "my-chain"
    )


def test_actionchain_addpackageremove_by_id_and_filter(shell):
    _setup_systems(shell, {"host1.example.com": 101})
    shell.get_package_names = MagicMock(return_value=["nano-1.0-1.x86_64"])
    shell.get_package_id = MagicMock(
        side_effect=lambda name: [401] if name == "nano-1.0-1.x86_64" else []
    )
    shell.client.actionchain.addPackageRemoval = MagicMock(return_value=81)

    shell.do_actionchain_addpackageremove("my-chain host1.example.com nano* 402")

    shell.client.actionchain.addPackageRemoval.assert_called_once_with(
        shell.session, 101, [401, 402], "my-chain"
    )


def test_actionchain_addpackageupgrade(shell):
    _setup_systems(shell, {"host1.example.com": 101})
    shell.get_package_id = MagicMock(return_value=[501])
    shell.client.actionchain.addPackageUpgrade = MagicMock(return_value=82)

    shell.do_actionchain_addpackageupgrade("my-chain host1.example.com bash")

    shell.client.actionchain.addPackageUpgrade.assert_called_once_with(
        shell.session, 101, [501], "my-chain"
    )


def test_actionchain_addpackageverify(shell):
    _setup_systems(shell, {"host1.example.com": 101})
    shell.get_package_id = MagicMock(return_value=[601])
    shell.client.actionchain.addPackageVerify = MagicMock(return_value=83)

    shell.do_actionchain_addpackageverify("my-chain host1.example.com rpm")

    shell.client.actionchain.addPackageVerify.assert_called_once_with(
        shell.session, 101, [601], "my-chain"
    )


def test_actionchain_package_commands_missing_args(shell):
    for cmd_name, rpc_name in [
        ("do_actionchain_addpackageinstall", "addPackageInstall"),
        ("do_actionchain_addpackageremove", "addPackageRemoval"),
        ("do_actionchain_addpackageupgrade", "addPackageUpgrade"),
        ("do_actionchain_addpackageverify", "addPackageVerify"),
    ]:
        setattr(shell.client.actionchain, rpc_name, MagicMock())
        getattr(shell, cmd_name)("my-chain host1.example.com")
        getattr(shell.client.actionchain, rpc_name).assert_not_called()


def test_actionchain_addscript_from_file_with_label(shell, tmp_path):
    _setup_systems(shell, {"host1.example.com": 101})
    script_content = "#!/bin/sh\necho hello\n"
    script_file = tmp_path / "run.sh"
    script_file.write_text(script_content, encoding="utf-8")
    expected_b64 = base64.b64encode(script_content.encode("utf-8")).decode("ascii")
    shell.client.actionchain.addScriptRun = MagicMock(return_value=90)

    posix_path = str(script_file).replace("\\", "/")
    shell.do_actionchain_addscript(
        "-u admin -g wheel -t 120 -l my-step -f %s my-chain host1" % posix_path
    )

    shell.client.actionchain.addScriptRun.assert_called_once_with(
        shell.session,
        101,
        "my-chain",
        "my-step",
        "admin",
        "wheel",
        120,
        expected_b64,
    )


def test_actionchain_addscript_via_editor_without_label(shell, tmp_path):
    _setup_systems(shell, {"host1.example.com": 101})
    script_content = "#!/bin/bash\nid\n"
    temp_file = tmp_path / "edit_script.sh"
    temp_file.write_text(script_content, encoding="utf-8")
    expected_b64 = base64.b64encode(script_content.encode("utf-8")).decode("ascii")
    shell.client.actionchain.addScriptRun = MagicMock(return_value=91)

    with patch("spacecmd.actionchain.prompt_user", return_value="") as prompt_mock:
        with patch(
            "spacecmd.actionchain.editor",
            return_value=(script_content, str(temp_file)),
        ) as editor_mock:
            shell.do_actionchain_addscript("my-chain host1.example.com")

    assert prompt_mock.call_count == 5
    editor_mock.assert_called_once()
    assert not temp_file.exists()
    shell.client.actionchain.addScriptRun.assert_called_once_with(
        shell.session,
        101,
        "my-chain",
        "root",
        "root",
        600,
        expected_b64,
    )


def test_actionchain_addscript_missing_args(shell):
    shell.help_actionchain_addscript = MagicMock()
    shell.client.actionchain.addScriptRun = MagicMock()

    shell.do_actionchain_addscript("my-chain")

    shell.help_actionchain_addscript.assert_called_once()
    shell.client.actionchain.addScriptRun.assert_not_called()


def test_actionchain_addconfigdeploy_explicit_revision(shell):
    _setup_systems(shell, {"host1.example.com": 101})
    shell.client.actionchain.addConfigurationDeployment = MagicMock(return_value=1)

    shell.do_actionchain_addconfigdeploy(
        "-c base-cfg -p /etc/motd -r 3 my-chain host1.example.com"
    )

    shell.client.actionchain.addConfigurationDeployment.assert_called_once_with(
        shell.session,
        "my-chain",
        101,
        [{"channelLabel": "base-cfg", "filePath": "/etc/motd", "revision": 3}],
    )


def test_actionchain_addconfigdeploy_latest_revision_lookup(shell):
    _setup_systems(shell, {"host1.example.com": 101})
    shell.client.configchannel.lookupFileInfo = MagicMock(
        return_value=[{"revision": 7}]
    )
    shell.client.actionchain.addConfigurationDeployment = MagicMock(return_value=1)

    shell.do_actionchain_addconfigdeploy(
        "-c base-cfg -p /etc/motd my-chain host1.example.com"
    )

    shell.client.configchannel.lookupFileInfo.assert_called_once_with(
        shell.session, "base-cfg", ["/etc/motd"]
    )
    shell.client.actionchain.addConfigurationDeployment.assert_called_once_with(
        shell.session,
        "my-chain",
        101,
        [{"channelLabel": "base-cfg", "filePath": "/etc/motd", "revision": 7}],
    )


def test_actionchain_addconfigdeploy_missing_options_or_args(shell):
    _setup_systems(shell, {"host1.example.com": 101})
    shell.help_actionchain_addconfigdeploy = MagicMock()
    shell.client.actionchain.addConfigurationDeployment = MagicMock()

    with patch("spacecmd.actionchain.prompt_user", return_value=""):
        rc_missing_path = shell.do_actionchain_addconfigdeploy(
            "-c base-cfg my-chain host1"
        )
        rc_missing_system = shell.do_actionchain_addconfigdeploy(
            "-c base-cfg -p /etc/motd my-chain"
        )

    assert rc_missing_path == 1
    assert rc_missing_system == 1
    shell.help_actionchain_addconfigdeploy.assert_called_once()
    shell.client.actionchain.addConfigurationDeployment.assert_not_called()


def test_actionchain_addconfigdeploy_interactive(shell):
    _setup_systems(shell, {"host1.example.com": 101})
    shell.client.actionchain.addConfigurationDeployment = MagicMock(return_value=1)

    with patch(
        "spacecmd.actionchain.prompt_user",
        side_effect=["cfg-int", "/etc/hosts", "2"],
    ):
        rc = shell.do_actionchain_addconfigdeploy("my-chain host1.example.com")

    assert rc == 0
    shell.client.actionchain.addConfigurationDeployment.assert_called_once_with(
        shell.session,
        "my-chain",
        101,
        [{"channelLabel": "cfg-int", "filePath": "/etc/hosts", "revision": 2}],
    )


def test_tab_complete_actionchains_and_fault(shell):
    shell.client.actionchain.listChains = MagicMock(
        return_value=[
            {"label": "chain-alpha", "entrycount": 0},
            {"label": "chain-beta", "entrycount": 1},
            {"label": "other", "entrycount": 2},
        ]
    )

    matches = shell.tab_complete_actionchains("chain-")
    assert matches == ["chain-alpha", "chain-beta"]

    shell.client.actionchain.listChains = MagicMock(
        side_effect=xmlrpclib.Fault(1, "error")
    )
    assert shell.tab_complete_actionchains("chain-") == []


def test_complete_actionchain_subcommands(shell):
    shell.client.actionchain.listChains = MagicMock(
        return_value=[{"label": "chain-alpha", "entrycount": 0}]
    )
    shell.tab_complete_systems = MagicMock(return_value=["host1.example.com"])
    shell.tab_complete_errata = MagicMock(return_value=["SUSE-2026-1"])
    shell.get_package_names = MagicMock(return_value=["vim-9.0"])

    assert shell.complete_actionchain_delete("ch", "actionchain_delete ch", 1, 2) == [
        "chain-alpha"
    ]
    assert shell.complete_actionchain_addreboot(
        "ch", "actionchain_addreboot ch", 1, 2
    ) == ["chain-alpha"]
    assert shell.complete_actionchain_addreboot(
        "ho", "actionchain_addreboot chain-alpha ho", 1, 2
    ) == ["host1.example.com"]
    assert shell.complete_actionchain_adderrata(
        "SU", "actionchain_adderrata chain-alpha host1 SU", 1, 2
    ) == ["SUSE-2026-1"]
    assert shell.complete_actionchain_addpackageinstall(
        "vi", "actionchain_addpackageinstall chain-alpha host1 vi", 1, 2
    ) == ["vim-9.0"]
    assert actionchain_mod is not None
