# SPDX-FileCopyrightText: Red Hat, Inc.
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-3.0-or-later

# coding: utf-8
"""
Test software channel module.
"""

from unittest.mock import Mock, MagicMock, patch, call
import spacecmd.softwarechannel

# pylint: disable-next=unused-import
from helpers import shell, assert_expect, assert_list_args_expect
import pytest
import rpm


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_list_doreturn_nolabels(shell):
    """
    Test do_softwarechannel_list no labels, return data.

    :param shell:
    :return:
    """
    shell.client.channel.listAllChannels = MagicMock(return_value=[])
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_list(shell, "", doreturn=True)
    assert out is not None
    assert out == []
    assert not shell.help_softwarechannel_list.called
    assert not shell.client.channel.software.getDetails.called
    assert not shell.list_child_channels.called
    assert not shell.list_base_channels.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_list_noreturn_nolabels(shell):
    """
    Test do_softwarechannel_list no labels, no return data.

    :param shell:
    :return:
    """
    shell.client.channel.listAllChannels = MagicMock(return_value=[])
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_list(
            shell, "", doreturn=False
        )
    assert out is None
    assert not shell.help_softwarechannel_list.called
    assert not shell.client.channel.software.getDetails.called
    assert not shell.list_child_channels.called
    assert not shell.list_base_channels.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_list_noreturn_labels_std(shell):
    """
    Test do_softwarechannel_list with label, no return data, standard output.

    :param shell:
    :return:
    """
    shell.client.channel.listAllChannels = MagicMock(
        return_value=[
            {"label": "label-one"},
            {"label": "label-last"},
            {"label": "label-two"},
            {"label": "label-three"},
        ]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_list(
            shell, "", doreturn=False
        )

    assert out is None
    assert not shell.help_softwarechannel_list.called
    assert not shell.client.channel.software.getDetails.called
    assert not shell.list_child_channels.called
    assert shell.client.channel.listAllChannels.called

    assert_list_args_expect(
        mprint.call_args_list, ["label-last", "label-one", "label-three", "label-two"]
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_list_noreturn_labels_verbose(shell):
    """
    Test do_softwarechannel_list with label, no return data, verbose output.

    :param shell:
    :return:
    """
    shell.client.channel.listAllChannels = MagicMock(
        return_value=[
            {"label": "test_channel"},
        ]
    )
    shell.client.channel.software.getDetails = MagicMock(
        side_effect=[
            {"summary": "Summary of test_channel"},
            {"summary": "Summary of child_channel"},
        ]
    )
    shell.list_child_channels = MagicMock(return_value=["child_channel"])

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_list(
            shell, "-v", doreturn=False
        )

    assert out is None
    assert not shell.help_softwarechannel_list.called
    assert not shell.list_child_channels.called
    assert shell.client.channel.software.getDetails.called
    assert shell.client.channel.listAllChannels.called

    assert_expect(mprint.call_args_list, "test_channel : Summary of test_channel")


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_list_noreturn_labels_verbose_tree(shell):
    """
    Test do_softwarechannel_list with label, no return data, verbose output with tree.

    :param shell:
    :return:
    """
    shell.client.channel.listAllChannels = MagicMock(
        return_value=[
            {"any_channel": "any_channel"},
        ]
    )
    shell.client.channel.software.getDetails = MagicMock(
        side_effect=[
            {"summary": "Summary of test_channel"},
            {"summary": "Summary of child_channel"},
        ]
    )
    shell.list_child_channels = MagicMock(return_value=["child_channel"])

    shell.list_base_channels = MagicMock(return_value=["base_channel"])

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_list(
            shell, "-v -t", doreturn=False
        )

    assert out is None
    assert not shell.client.channel.listAllChannels.called
    assert not shell.help_softwarechannel_list.called
    assert shell.list_child_channels.called
    assert shell.client.channel.software.getDetails.called

    assert_list_args_expect(
        mprint.call_args_list,
        [
            "base_channel : Summary of test_channel",
            " |-child_channel : Summary of child_channel",
        ],
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_listmanageablechannels_noarg(shell):
    """
    Test do_softwarechannel_listmanageablechannels without arguments.

    :param shell:
    :return:
    """
    shell.client.channel.listManageableChannels = MagicMock(
        return_value=[
            {"label": "x_channel"},
            {"label": "z_channel"},
            {"label": "a_channel"},
        ]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listmanageablechannels(
            shell, ""
        )

    assert out is None
    assert not shell.client.channel.software.getDetails.called
    assert shell.client.channel.listManageableChannels.called
    assert_list_args_expect(
        mprint.call_args_list, ["a_channel", "x_channel", "z_channel"]
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_listmanageablechannels_default_verbose(shell):
    """
    Test do_softwarechannel_listmanageablechannels with verbose arg (all).

    :param shell:
    :return:
    """
    shell.client.channel.listManageableChannels = MagicMock(
        return_value=[
            {"label": "x_channel"},
            {"label": "z_channel"},
            {"label": "b_channel"},
            {"label": "a_channel"},
        ]
    )
    shell.client.channel.software.getDetails = MagicMock(
        side_effect=[
            {"summary": "A summary"},
            {"summary": "B summary"},
            {"summary": "X summary"},
            {"summary": "Z summary"},
        ]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listmanageablechannels(
            shell, "--verbose"
        )

    assert out is None
    assert shell.client.channel.software.getDetails.called
    assert shell.client.channel.listManageableChannels.called
    assert_list_args_expect(
        mprint.call_args_list,
        [
            "a_channel : A summary",
            "b_channel : B summary",
            "x_channel : X summary",
            "z_channel : Z summary",
        ],
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_listmanageablechannels_data_sparse(shell):
    """
    Test do_softwarechannel_listmanageablechannels data out, short.

    :param shell:
    :return:
    """
    shell.client.channel.listManageableChannels = MagicMock(
        return_value=[
            {"label": "x_channel"},
            {"label": "z_channel"},
            {"label": "a_channel"},
        ]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listmanageablechannels(
            shell, "", doreturn=True
        )

    assert out is not None
    assert not shell.client.channel.software.getDetails.called
    assert shell.client.channel.listManageableChannels.called
    assert out == ["a_channel", "x_channel", "z_channel"]


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_listmanageablechannels_data_verbose(shell):
    """
    Test do_softwarechannel_listmanageablechannels with verbose arg (all).

    :param shell:
    :return:
    """
    shell.client.channel.listManageableChannels = MagicMock(
        return_value=[
            {"label": "x_channel"},
            {"label": "z_channel"},
            {"label": "b_channel"},
            {"label": "a_channel"},
        ]
    )
    shell.client.channel.software.getDetails = MagicMock(
        side_effect=[
            {"summary": "A summary"},
            {"summary": "B summary"},
            {"summary": "X summary"},
            {"summary": "Z summary"},
        ]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listmanageablechannels(
            shell, "--verbose", doreturn=True
        )

    assert out is not None
    assert not shell.client.channel.software.getDetails.called
    assert shell.client.channel.listManageableChannels.called
    assert out == ["a_channel", "b_channel", "x_channel", "z_channel"]


# pylint: disable-next=redefined-outer-name
def test_listchildchannels(shell):
    """
    Test do_softwarechannel_listchildchannels noargs.

    :param shell:
    :return:
    """
    shell.list_child_channels = MagicMock(
        return_value=[
            "x_child_channel",
            "z_child_channel",
            "b_child_channel",
            "a_child_channel",
        ]
    )
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        spacecmd.softwarechannel.do_softwarechannel_listchildchannels(shell, "")

    assert not shell.client.channel.software.getDetails.called
    assert_list_args_expect(
        mprint.call_args_list,
        ["a_child_channel\nb_child_channel\nx_child_channel\nz_child_channel"],
    )


# pylint: disable-next=redefined-outer-name
def test_listchildchannels_verbose(shell):
    """
    Test do_softwarechannel_listchildchannels verbose.

    :param shell:
    :return:
    """
    shell.list_child_channels = MagicMock(
        return_value=[
            "x_child_channel",
            "z_child_channel",
            "b_child_channel",
            "a_child_channel",
        ]
    )
    shell.client.channel.software.getDetails = MagicMock(
        side_effect=[
            {"summary": "A summary"},
            {"summary": "B summary"},
            {"summary": "X summary"},
            {"summary": "Z summary"},
        ]
    )
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        spacecmd.softwarechannel.do_softwarechannel_listchildchannels(
            shell, "--verbose"
        )

    assert shell.client.channel.software.getDetails.called
    assert_list_args_expect(
        mprint.call_args_list,
        [
            "a_child_channel : A summary",
            "b_child_channel : B summary",
            "x_child_channel : X summary",
            "z_child_channel : Z summary",
        ],
    )


# pylint: disable-next=redefined-outer-name
def test_listsystems_noargs(shell):
    """
    Test do_softwarechannel_listsystems no args.

    :param shell:
    :return:
    """
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listsystems(shell, "")

    assert out is None
    assert not mprint.called
    assert not shell.client.channel.software.listSubscribedSystems.called
    assert shell.help_softwarechannel_listsystems.called


# pylint: disable-next=redefined-outer-name
def test_listsystems_noargs_channel_no_data(shell):
    """
    Test do_softwarechannel_listsystems one channel, no data.

    :param shell:
    :return:
    """
    shell.client.channel.software.listSubscribedSystems = MagicMock(
        return_value=[
            {"name": "one.acme.lan"},
            {"name": "two.acme.lan"},
            {"name": "zetta.acme.lan"},
            {"name": "third.zoo.lan"},
        ]
    )
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listsystems(
            shell, "my_channel"
        )

    assert not shell.help_softwarechannel_listsystems.called
    assert out is None
    assert mprint.called
    assert shell.client.channel.software.listSubscribedSystems.called
    assert_list_args_expect(
        mprint.call_args_list,
        ["one.acme.lan\nthird.zoo.lan\ntwo.acme.lan\nzetta.acme.lan"],
    )


# pylint: disable-next=redefined-outer-name
def test_listsystems_noargs_channel_data_return(shell):
    """
    Test do_softwarechannel_listsystems one channel, data return.

    :param shell:
    :return:
    """
    shell.client.channel.software.listSubscribedSystems = MagicMock(
        return_value=[
            {"name": "one.acme.lan"},
            {"name": "two.acme.lan"},
            {"name": "zetta.acme.lan"},
            {"name": "third.zoo.lan"},
        ]
    )
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listsystems(
            shell, "my_channel", doreturn=True
        )

    assert not shell.help_softwarechannel_listsystems.called
    assert not mprint.called
    assert out is not None
    assert out == ["one.acme.lan", "third.zoo.lan", "two.acme.lan", "zetta.acme.lan"]


# pylint: disable-next=redefined-outer-name
def test_listpackages_noargs_nodata(shell):
    """
    Test do_softwarechannel_listpackages no args. No data return.

    :param shell:
    :return:
    """
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listpackages(shell, "")

    assert out is None
    assert not shell.client.channel.software.listLatestPackages.called
    assert shell.help_softwarechannel_listpackages.called


# pylint: disable-next=redefined-outer-name
def test_listpackages_too_much_args_nodata(shell):
    """
    Test do_softwarechannel_listpackages with too much much arguments.

    :param shell:
    :return:
    """
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listpackages(
            shell, "one_channel other_channel somemore_channels"
        )

    assert out is None
    assert not shell.client.channel.software.listLatestPackages.called
    assert shell.help_softwarechannel_listpackages.called


# pylint: disable-next=redefined-outer-name
def test_listpackages_one_channel_no_data(shell):
    """
    Test do_softwarechannel_listpackages with one channel. No data return.

    :param shell:
    :return:
    """
    shell.client.channel.software.listLatestPackages = MagicMock(
        return_value=[
            {
                "name": "emacs",
                "version": "42.0",
                "release": "9",
                "epoch": "",
                "arch": "x86_64",
            },
            {
                "name": "emacs-nox",
                "version": "42.0",
                "release": "10",
                "epoch": "",
                "arch_label": "x86_64",
            },
            {
                "name": "tiff",
                "version": "1.0",
                "release": "11",
                "epoch": "3",
                "arch": "amd64",
            },
        ]
    )
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listpackages(
            shell, "one_channel"
        )

    assert out is None
    assert not shell.help_softwarechannel_listpackages.called
    assert shell.client.channel.software.listLatestPackages.called
    assert_list_args_expect(
        mprint.call_args_list,
        ["emacs-42.0-9.x86_64\nemacs-nox-42.0-10.x86_64\ntiff-1.0-11:3.x86_64"],
    )


# pylint: disable-next=redefined-outer-name
def test_listpackages_one_channel_with_data(shell):
    """
    Test do_softwarechannel_listpackages with one channel. With data return.

    :param shell:
    :return:
    """
    shell.client.channel.software.listLatestPackages = MagicMock(
        return_value=[
            {
                "name": "emacs",
                "version": "42.0",
                "release": "9",
                "epoch": "",
                "arch": "x86_64",
            },
            {
                "name": "emacs-nox",
                "version": "42.0",
                "release": "10",
                "epoch": "",
                "arch_label": "x86_64",
            },
            {
                "name": "tiff",
                "version": "1.0",
                "release": "11",
                "epoch": "3",
                "arch": "amd64",
            },
        ]
    )
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listpackages(
            shell, "one_channel", doreturn=True
        )

    assert out is not None
    assert not shell.help_softwarechannel_listpackages.called
    assert shell.client.channel.software.listLatestPackages.called
    assert out == [
        "emacs-42.0-9.x86_64",
        "emacs-nox-42.0-10.x86_64",
        "tiff-1.0-11:3.x86_64",
    ]


# pylint: disable-next=redefined-outer-name
def test_listallpackages_noargs_nodata(shell):
    """
    Test do_softwarechannel_listallpackages no args. No data return.

    :param shell:
    :return:
    """
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listallpackages(shell, "")

    assert out is None
    assert not shell.client.channel.software.listAllPackages.called
    assert shell.help_softwarechannel_listallpackages.called


# pylint: disable-next=redefined-outer-name
def test_listallpackages_too_much_args_nodata(shell):
    """
    Test do_softwarechannel_listallpackages with too much much arguments.

    :param shell:
    :return:
    """
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listallpackages(
            shell, "one_channel other_channel somemore_channels"
        )

    assert out is None
    assert not shell.client.channel.software.listAllPackages.called
    assert shell.help_softwarechannel_listallpackages.called


# pylint: disable-next=redefined-outer-name
def test_listallpackages_one_channel_no_data(shell):
    """
    Test do_softwarechannel_listallpackages with one channel. No data return.

    :param shell:
    :return:
    """
    shell.client.channel.software.listAllPackages = MagicMock(
        return_value=[
            {
                "name": "emacs",
                "version": "42.0",
                "release": "9",
                "epoch": "",
                "arch": "x86_64",
            },
            {
                "name": "emacs-nox",
                "version": "42.0",
                "release": "10",
                "epoch": "",
                "arch_label": "x86_64",
            },
            {
                "name": "tiff",
                "version": "1.0",
                "release": "11",
                "epoch": "3",
                "arch": "amd64",
            },
        ]
    )
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listallpackages(
            shell, "one_channel"
        )

    assert out is None
    assert not shell.help_softwarechannel_listallpackages.called
    assert shell.client.channel.software.listAllPackages.called
    assert_list_args_expect(
        mprint.call_args_list,
        ["emacs-42.0-9.x86_64\nemacs-nox-42.0-10.x86_64\ntiff-1.0-11:3.x86_64"],
    )


# pylint: disable-next=redefined-outer-name
def test_listallpackages_one_channel_with_data(shell):
    """
    Test do_softwarechannel_listallpackages with one channel. With data return.

    :param shell:
    :return:
    """
    shell.client.channel.software.listAllPackages = MagicMock(
        return_value=[
            {
                "name": "emacs",
                "version": "42.0",
                "release": "9",
                "epoch": "",
                "arch": "x86_64",
            },
            {
                "name": "emacs-nox",
                "version": "42.0",
                "release": "10",
                "epoch": "",
                "arch_label": "x86_64",
            },
            {
                "name": "tiff",
                "version": "1.0",
                "release": "11",
                "epoch": "3",
                "arch": "amd64",
            },
        ]
    )
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listallpackages(
            shell, "one_channel", doreturn=True
        )

    assert out is not None
    assert not shell.help_softwarechannel_listallpackages.called
    assert shell.client.channel.software.listAllPackages.called
    assert out == [
        "emacs-42.0-9.x86_64",
        "emacs-nox-42.0-10.x86_64",
        "tiff-1.0-11:3.x86_64",
    ]


@pytest.mark.skipif(
    not hasattr(rpm, "labelCompare"), reason="Full RPM bindings required"
)
def test_filter_latest_packages():
    """
    Test filter_latest_packages function.

    :return:
    """
    data = [
        {
            "name": "emacs",
            "version": "42.0",
            "release": "9",
            "epoch": "",
            "arch": "x86_64",
        },
        {
            "name": "emacs",
            "version": "42.0",
            "release": "10",
            "epoch": "",
            "arch_label": "x86_64",
        },
        {
            "name": "emacs",
            "version": "42.0",
            "release": "8",
            "epoch": "",
            "arch": "x86_64",
        },
        {
            "name": "emacs",
            "version": "42.1",
            "release": "7",
            "epoch": "",
            "arch": "x86_64",
        },
        {
            "name": "emacs",
            "version": "41.9",
            "release": "11",
            "epoch": "",
            "arch_label": "x86_64",
        },
    ]
    out = list(spacecmd.softwarechannel.filter_latest_packages(data))
    assert len(out) == 1
    res = out[0]

    assert res["release"] == "7"
    assert res["version"] == "42.1"
    assert res["name"] == "emacs"
    assert res["arch"] == "x86_64"
    assert res["epoch"] == ""


# pylint: disable-next=redefined-outer-name
def test_listlatestpackages_noargs_nodata(shell):
    """
    Test do_softwarechannel_listlatestpackages without args. No data return.

    :return:
    """
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listlatestpackages(shell, "")

    assert out is None
    assert not shell.client.channel.software.listAllPackages.called
    assert shell.help_softwarechannel_listlatestpackages.called


# pylint: disable-next=redefined-outer-name
def test_listlatestpackages_wrongargs_nodata(shell):
    """
    Test do_softwarechannel_listlatestpackages with wrong amount of args. No data return.

    :return:
    """
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listlatestpackages(
            shell, "one two three"
        )

    assert out is None
    assert not shell.client.channel.software.listAllPackages.called
    assert shell.help_softwarechannel_listlatestpackages.called


# pylint: disable-next=redefined-outer-name
def test_listlatestpackages_channel_packages(shell):
    """
    Test do_softwarechannel_listlatestpackages with channel supplied.

    :return:
    """
    shell.client.channel.software.listAllPackages = MagicMock(
        return_value=[
            {
                "name": "emacs",
                "version": "42.0",
                "release": "9",
                "epoch": "",
                "arch": "x86_64",
            },
            {
                "name": "emacs-nox",
                "version": "42.0",
                "release": "10",
                "epoch": "",
                "arch_label": "x86_64",
            },
            {
                "name": "tiff",
                "version": "1.0",
                "release": "11",
                "epoch": "3",
                "arch": "amd64",
            },
        ]
    )
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listlatestpackages(
            shell, "some_channel"
        )

    assert out is None
    assert not shell.help_softwarechannel_listlatestpackages.called
    assert shell.client.channel.software.listAllPackages.called

    assert_list_args_expect(
        mprint.call_args_list,
        ["emacs-42.0-9.x86_64\nemacs-nox-42.0-10.x86_64\ntiff-1.0-11:3.x86_64"],
    )


# pylint: disable-next=redefined-outer-name
def test_listlatestpackages_channel_packages_as_data(shell):
    """
    Test do_softwarechannel_listlatestpackages with channel supplied. Return as data.

    :return:
    """
    shell.client.channel.software.listAllPackages = MagicMock(
        return_value=[
            {
                "name": "emacs",
                "version": "42.0",
                "release": "9",
                "epoch": "",
                "arch": "x86_64",
            },
            {
                "name": "emacs-nox",
                "version": "42.0",
                "release": "10",
                "epoch": "",
                "arch_label": "x86_64",
            },
            {
                "name": "tiff",
                "version": "1.0",
                "release": "11",
                "epoch": "3",
                "arch": "amd64",
            },
        ]
    )
    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listlatestpackages(
            shell, "some_channel", doreturn=True
        )

    assert out is not None
    assert not shell.help_softwarechannel_listlatestpackages.called
    assert shell.client.channel.software.listAllPackages.called

    assert out == [
        "emacs-42.0-9.x86_64",
        "emacs-nox-42.0-10.x86_64",
        "tiff-1.0-11:3.x86_64",
    ]


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_diff(shell):
    """
    Test that do_softwarechannel_diff function prints correct output
    :param shell: SpacewalkShell
    :return: None
    """

    shell.dump_softwarechannel = Mock(
        side_effect=[["hwdata-0.314-10.9.1.noarch"], ["koan-2.4.2-6.34.noarch"]]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        # pylint: disable-next=assignment-from-none
        out = spacecmd.softwarechannel.do_softwarechannel_diff(
            shell, "source_channel target_channel"
        )

    assert out is None
    assert_list_args_expect(
        mprint.call_args_list,
        [
            "--- source_channel\n",
            "+++ target_channel\n",
            "@@ -1 +1 @@\n",
            "-hwdata-0.314-10.9.1.noarch",
            "+koan-2.4.2-6.34.noarch",
        ],
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_errata_diff(shell):
    """
    Test that do_softwarechannel_errata_diff function prints correct output
    :param shell: SpacewalkShell
    :return: None
    """

    shell.dump_softwarechannel_errata = Mock(
        side_effect=[
            ["SUSE-12-2021-607 important: Security update for python-Jinja2"],
            ["SUSE-12-2021-3660 Recommended update for NetworkManager"],
        ]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        # pylint: disable-next=assignment-from-none
        out = spacecmd.softwarechannel.do_softwarechannel_errata_diff(
            shell, "source_channel target_channel"
        )

    assert out is None
    assert_list_args_expect(
        mprint.call_args_list,
        [
            "--- source_channel\n",
            "+++ target_channel\n",
            "@@ -1 +1 @@\n",
            "-SUSE-12-2021-607 important: Security update for python-Jinja2",
            "+SUSE-12-2021-3660 Recommended update for NetworkManager",
        ],
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_removepackages(shell):
    packages_list = [
        {
            "id": 21708,
            "name": "emacs",
            "version": "42.0",
            "release": "9",
            "epoch": "",
            "arch": "x86_64",
        },
        {
            "id": 21742,
            "name": "emacs-nox",
            "version": "42.0",
            "release": "10",
            "epoch": "",
            "arch_label": "x86_64",
        },
        {
            "id": 12969,
            "name": "tiff",
            "version": "1.0",
            "release": "11",
            "epoch": "3",
            "arch": "amd64",
        },
    ]

    mprint = MagicMock()
    shell.client.channel.software.listAllPackages = MagicMock(
        return_value=packages_list
    )
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_removepackages(
            shell, "some_channel emacs-42.0-9.x86_64"
        )
    assert out == 0
    # It's not good to check output, but the actual call includes so many mocked
    # functions that it's close to meaningless to check those
    assert call("emacs-42.0-9.x86_64") in mprint.call_args_list


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_delete_noargs(shell):
    """
    Test do_softwarechannel_delete without arguments.

    :param shell:
    :return:
    """
    shell.help_softwarechannel_delete = MagicMock()
    shell.client.activationkey.delete = MagicMock()
    shell.client.channel.software.delete = MagicMock()

    res = spacecmd.softwarechannel.do_softwarechannel_delete(shell, "")

    assert res == 1
    assert shell.help_softwarechannel_delete.called
    assert not shell.client.activationkey.delete.called
    assert not shell.client.channel.software.delete.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_delete_not_found(shell):
    """
    Test do_softwarechannel_delete when channel is not found.

    :param shell:
    :return:
    """
    shell.do_softwarechannel_list = MagicMock(return_value=["channel1", "channel2"])
    shell.user_confirm = MagicMock()
    shell.client.activationkey.delete = MagicMock()
    shell.client.channel.software.delete = MagicMock()

    res = spacecmd.softwarechannel.do_softwarechannel_delete(shell, "nonexistent")

    assert res == 1
    assert not shell.user_confirm.called
    assert not shell.client.activationkey.delete.called
    assert not shell.client.channel.software.delete.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_delete_no_confirm(shell):
    """
    Test do_softwarechannel_delete when user cancels confirmation.

    :param shell:
    :return:
    """
    shell.do_softwarechannel_list = MagicMock(return_value=["base-channel-1"])
    shell.user_confirm = MagicMock(return_value=False)
    shell.client.activationkey.listActivationKeys = MagicMock()
    shell.client.activationkey.delete = MagicMock()
    shell.client.channel.software.delete = MagicMock()

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        res = spacecmd.softwarechannel.do_softwarechannel_delete(
            shell, "base-channel-1"
        )

    assert res == 1
    assert shell.user_confirm.called
    assert not shell.client.activationkey.listActivationKeys.called
    assert not shell.client.activationkey.delete.called
    assert not shell.client.channel.software.delete.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_delete_child_channel_only(shell):
    """
    Test do_softwarechannel_delete for child channel only does not delete activation keys.

    :param shell:
    :return:
    """
    shell.do_softwarechannel_list = MagicMock(return_value=["child-channel-1"])
    shell.user_confirm = MagicMock(return_value=True)
    shell.client.channel.listSoftwareChannels = MagicMock(
        return_value=[
            {"label": "child-channel-1", "parent_label": "base-channel-1"},
        ]
    )
    shell.client.activationkey.listActivationKeys = MagicMock()
    shell.client.activationkey.delete = MagicMock()
    shell.client.channel.software.delete = MagicMock()

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        res = spacecmd.softwarechannel.do_softwarechannel_delete(
            shell, "child-channel-1"
        )

    assert res == 0
    assert not shell.client.activationkey.listActivationKeys.called
    assert not shell.client.activationkey.delete.called
    assert shell.client.channel.software.delete.call_count == 1
    shell.client.channel.software.delete.assert_called_once_with(
        shell.session, "child-channel-1"
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_syncrepos_noargs(shell):
    """
    Test do_softwarechannel_syncrepos without channels shows help.

    :param shell:
    :return:
    """
    out = spacecmd.softwarechannel.do_softwarechannel_syncrepos(shell, "")

    assert out == 1
    assert shell.help_softwarechannel_syncrepos.called
    assert not shell.client.channel.software.syncRepo.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_syncrepos_glob(shell):
    """
    Test do_softwarechannel_syncrepos syncs every channel matching the glob.

    :param shell:
    :return:
    """
    shell.do_softwarechannel_list = MagicMock(
        return_value=["sles15-sp6-pool", "sles15-sp6-updates", "leap-15.6-oss"]
    )

    out = spacecmd.softwarechannel.do_softwarechannel_syncrepos(shell, "sles15-*")

    assert out == 0
    params = {
        "no-errata": False,
        "fail": False,
        "sync-kickstart": False,
        "latest": False,
    }
    assert shell.client.channel.software.syncRepo.call_args_list == [
        call(shell.session, "sles15-sp6-pool", params),
        call(shell.session, "sles15-sp6-updates", params),
    ]


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_syncrepos_options(shell):
    """
    Test do_softwarechannel_syncrepos passes the options to the API.

    :param shell:
    :return:
    """
    shell.do_softwarechannel_list = MagicMock(return_value=["leap-15.6-oss"])

    out = spacecmd.softwarechannel.do_softwarechannel_syncrepos(
        shell, "-e -f -k -l leap-15.6-oss"
    )

    assert out == 0
    shell.client.channel.software.syncRepo.assert_called_once_with(
        shell.session,
        "leap-15.6-oss",
        {"no-errata": True, "fail": True, "sync-kickstart": True, "latest": True},
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_syncrepos_unknown_channel(shell):
    """
    Test do_softwarechannel_syncrepos with a channel that does not exist.

    :param shell:
    :return:
    """
    shell.do_softwarechannel_list = MagicMock(return_value=["leap-15.6-oss"])

    out = spacecmd.softwarechannel.do_softwarechannel_syncrepos(shell, "missing")

    assert out == 0
    assert not shell.client.channel.software.syncRepo.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_setsyncschedule(shell):
    """
    Test do_softwarechannel_setsyncschedule with a cron expression.

    :param shell:
    :return:
    """
    out = spacecmd.softwarechannel.do_softwarechannel_setsyncschedule(
        shell, "--latest leap-15.6-oss 0 30 2 ? * *"
    )

    assert out == 0
    shell.client.channel.software.syncRepo.assert_called_once_with(
        shell.session,
        "leap-15.6-oss",
        "0 30 2 ? * *",
        {"no-errata": False, "fail": False, "sync-kickstart": False, "latest": True},
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_setsyncschedule_channel_only(shell):
    """
    Test do_softwarechannel_setsyncschedule with only a channel sends an empty schedule.

    :param shell:
    :return:
    """
    out = spacecmd.softwarechannel.do_softwarechannel_setsyncschedule(
        shell, "leap-15.6-oss"
    )

    assert out == 0
    shell.client.channel.software.syncRepo.assert_called_once_with(
        shell.session,
        "leap-15.6-oss",
        "",
        {"no-errata": False, "fail": False, "sync-kickstart": False, "latest": False},
    )


@pytest.mark.parametrize("args", ["", "leap-15.6-oss 0 30 2 ? *"])
# pylint: disable-next=redefined-outer-name
def test_softwarechannel_setsyncschedule_wrong_args(shell, args):
    """
    Test do_softwarechannel_setsyncschedule needs a channel and a full cron expression.

    :param shell:
    :param args:
    :return:
    """
    out = spacecmd.softwarechannel.do_softwarechannel_setsyncschedule(shell, args)

    assert out == 1
    assert shell.help_softwarechannel_setsyncschedule.called
    assert not shell.client.channel.software.syncRepo.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_removesyncschedule(shell):
    """
    Test do_softwarechannel_removesyncschedule clears the schedule.

    :param shell:
    :return:
    """
    out = spacecmd.softwarechannel.do_softwarechannel_removesyncschedule(
        shell, "leap-15.6-oss"
    )

    assert out == 0
    shell.client.channel.software.syncRepo.assert_called_once_with(
        shell.session, "leap-15.6-oss", ""
    )


@pytest.mark.parametrize("args", ["", "leap-15.6-oss leap-15.6-updates"])
# pylint: disable-next=redefined-outer-name
def test_softwarechannel_removesyncschedule_wrong_args(shell, args):
    """
    Test do_softwarechannel_removesyncschedule needs exactly one channel.

    :param shell:
    :param args:
    :return:
    """
    out = spacecmd.softwarechannel.do_softwarechannel_removesyncschedule(shell, args)

    assert out == 1
    assert shell.help_softwarechannel_removesyncschedule.called
    assert not shell.client.channel.software.syncRepo.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_listsyncschedule(shell):
    """
    Test do_softwarechannel_listsyncschedule prints every channel with its schedule.

    :param shell:
    :return:
    """
    shell.client.channel.listAllChannels = MagicMock(
        return_value=[
            {"id": 120, "label": "sles15-sp6-pool"},
            {"id": 7, "label": "leap-15.6-oss"},
        ]
    )
    shell.client.taskomatic.org.listActiveSchedules = MagicMock(
        return_value=[
            {"data_map": {"channel_id": "7"}, "cron_expr": "0 30 2 ? * *"},
        ]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listsyncschedule(shell, "")

    assert out == 0
    lines = [c[0][0].rstrip() for c in mprint.call_args_list]
    assert lines[0].split() == ["key", "Channel", "Name", "Update", "Schedule"]
    assert lines[2:] == [
        "    7  leap-15.6-oss                            0 30 2 ? * *",
        "  120  sles15-sp6-pool",
    ]


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_addrepo(shell):
    """
    Test do_softwarechannel_addrepo associates the repository.

    :param shell:
    :return:
    """
    out = spacecmd.softwarechannel.do_softwarechannel_addrepo(
        shell, "leap-15.6-oss leap-oss-repo"
    )

    assert out == 0
    shell.client.channel.software.associateRepo.assert_called_once_with(
        shell.session, "leap-15.6-oss", "leap-oss-repo"
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_removerepo(shell):
    """
    Test do_softwarechannel_removerepo disassociates the repository.

    :param shell:
    :return:
    """
    out = spacecmd.softwarechannel.do_softwarechannel_removerepo(
        shell, "leap-15.6-oss leap-oss-repo"
    )

    assert out == 0
    shell.client.channel.software.disassociateRepo.assert_called_once_with(
        shell.session, "leap-15.6-oss", "leap-oss-repo"
    )


@pytest.mark.parametrize(
    "command, api_call",
    [("addrepo", "associateRepo"), ("removerepo", "disassociateRepo")],
)
@pytest.mark.parametrize("args", ["", "leap-15.6-oss"])
# pylint: disable-next=redefined-outer-name
def test_softwarechannel_repo_commands_wrong_args(shell, command, api_call, args):
    """
    Test do_softwarechannel_addrepo and removerepo need a channel and a repository.

    :param shell:
    :param command:
    :param api_call:
    :param args:
    :return:
    """
    func = getattr(spacecmd.softwarechannel, "do_softwarechannel_" + command)

    out = func(shell, args)

    assert out == 1
    assert getattr(shell, "help_softwarechannel_" + command).called
    assert not getattr(shell.client.channel.software, api_call).called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_listrepos(shell):
    """
    Test do_softwarechannel_listrepos prints the sorted repository labels.

    :param shell:
    :return:
    """
    shell.client.channel.software.getDetails = MagicMock(
        return_value={
            "contentSources": [{"label": "leap-oss-update"}, {"label": "leap-oss"}]
        }
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listrepos(
            shell, "leap-15.6-oss"
        )

    assert out == 0
    shell.client.channel.software.getDetails.assert_called_once_with(
        shell.session, "leap-15.6-oss"
    )
    assert_expect(mprint.call_args_list, "leap-oss\nleap-oss-update")


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_listrepos_without_repos(shell):
    """
    Test do_softwarechannel_listrepos for a channel without repositories.

    :param shell:
    :return:
    """
    shell.client.channel.software.getDetails = MagicMock(
        return_value={"contentSources": []}
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listrepos(
            shell, "sles15-sp6-pool"
        )

    assert out == 1
    assert_expect(mprint.call_args_list, "No repos have been found for this channel.")


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_listrepos_noargs(shell):
    """
    Test do_softwarechannel_listrepos without a channel shows help.

    :param shell:
    :return:
    """
    out = spacecmd.softwarechannel.do_softwarechannel_listrepos(shell, "")

    assert out == 1
    assert shell.help_softwarechannel_listrepos.called
    assert not shell.client.channel.software.getDetails.called
