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
def test_softwarechannel_listarches(shell):
    """
    Test do_softwarechannel_listarches prints the arch labels sorted.

    :param shell:
    :return:
    """
    shell.client.channel.software.listArches = MagicMock(
        return_value=[
            {"label": "channel-x86_64", "name": "x86_64"},
            {"label": "channel-aarch64", "name": "AArch64"},
            {"label": "channel-s390x", "name": "s390x"},
        ]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listarches(shell, "")

    assert out == 0
    assert_expect(
        mprint.call_args_list, "channel-aarch64", "channel-s390x", "channel-x86_64"
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_listarches_verbose(shell):
    """
    Test do_softwarechannel_listarches verbose output adds the arch names.

    :param shell:
    :return:
    """
    shell.client.channel.software.listArches = MagicMock(
        return_value=[
            {"label": "channel-x86_64", "name": "x86_64"},
            {"label": "channel-aarch64", "name": "AArch64"},
        ]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_listarches(shell, "-v")

    assert out == 0
    assert_expect(
        mprint.call_args_list,
        "channel-aarch64 (AArch64)",
        "channel-x86_64 (x86_64)",
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_getorgaccess(shell):
    """
    Test do_softwarechannel_getorgaccess prints the sharing and the orgs of protected channels.

    :param shell:
    :return:
    """
    shell.do_softwarechannel_listmanageablechannels = MagicMock(
        return_value=["dev-leap-15.6", "prod-leap-15.6", "prod-sles15-sp6"]
    )
    shell.client.channel.access.getOrgSharing = MagicMock(
        side_effect=["public", "protected"]
    )
    shell.client.channel.org.list = MagicMock(
        return_value=[
            {"org_name": "Development", "access_enabled": False},
            {"org_name": "Production", "access_enabled": True},
        ]
    )

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_getorgaccess(shell, "prod-*")

    assert out == 0
    shell.client.channel.org.list.assert_called_once_with(
        shell.session, "prod-sles15-sp6"
    )
    assert_expect(
        mprint.call_args_list,
        "prod-leap-15.6 : public",
        "prod-sles15-sp6 : protected",
        "\tDevelopment : False",
        "\tProduction : True",
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_getorgaccess_all_channels(shell):
    """
    Test do_softwarechannel_getorgaccess without arguments lists every manageable channel.

    :param shell:
    :return:
    """
    shell.do_softwarechannel_listmanageablechannels = MagicMock(
        return_value=["dev-leap-15.6", "prod-leap-15.6"]
    )
    shell.client.channel.access.getOrgSharing = MagicMock(return_value="private")

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_getorgaccess(shell, "")

    assert out == 0
    assert not shell.client.channel.org.list.called
    assert_expect(
        mprint.call_args_list, "dev-leap-15.6 : private", "prod-leap-15.6 : private"
    )


@pytest.mark.parametrize("option, sharing", [("-e", "public"), ("-d", "private")])
# pylint: disable-next=redefined-outer-name
def test_softwarechannel_setorgaccess_public_private(shell, option, sharing):
    """
    Test do_softwarechannel_setorgaccess with --enable and --disable.

    :param shell:
    :param option:
    :param sharing:
    :return:
    """
    shell.do_softwarechannel_listmanageablechannels = MagicMock(
        return_value=["dev-leap-15.6", "prod-leap-15.6"]
    )

    out = spacecmd.softwarechannel.do_softwarechannel_setorgaccess(
        shell, option + " dev-*"
    )

    assert out == 0
    shell.client.channel.access.setOrgSharing.assert_called_once_with(
        shell.session, "dev-leap-15.6", sharing
    )
    assert not shell.client.org.trusts.listOrgs.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_setorgaccess_protected(shell):
    """
    Test do_softwarechannel_setorgaccess with --protected enables only the given orgs.

    :param shell:
    :return:
    """
    shell.do_softwarechannel_listmanageablechannels = MagicMock(
        return_value=["prod-leap-15.6"]
    )
    shell.client.org.trusts.listOrgs = MagicMock(
        return_value=[
            {"org_name": "Development", "org_id": 2},
            {"org_name": "Production", "org_id": 3},
            {"org_name": "QA", "org_id": 4},
        ]
    )

    out = spacecmd.softwarechannel.do_softwarechannel_setorgaccess(
        shell, "-p Production -p QA prod-leap-15.6"
    )

    assert out == 0
    shell.client.channel.access.setOrgSharing.assert_called_once_with(
        shell.session, "prod-leap-15.6", "protected"
    )
    assert shell.client.channel.org.enableAccess.call_args_list == [
        call(shell.session, "prod-leap-15.6", 3),
        call(shell.session, "prod-leap-15.6", 4),
    ]
    shell.client.channel.org.disableAccess.assert_called_once_with(
        shell.session, "prod-leap-15.6", 2
    )


@pytest.mark.parametrize("args", ["", "-e", "prod-leap-15.6"])
# pylint: disable-next=redefined-outer-name
def test_softwarechannel_setorgaccess_wrong_args(shell, args):
    """
    Test do_softwarechannel_setorgaccess needs a channel and a sharing option.

    :param shell:
    :param args:
    :return:
    """
    shell.do_softwarechannel_listmanageablechannels = MagicMock(
        return_value=["prod-leap-15.6"]
    )

    out = spacecmd.softwarechannel.do_softwarechannel_setorgaccess(shell, args)

    assert out == 1
    assert shell.help_softwarechannel_setorgaccess.called
    assert not shell.client.channel.access.setOrgSharing.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_getorgaccesstree(shell):
    """
    Test do_softwarechannel_getorgaccesstree prints the base channel and its children.

    :param shell:
    :return:
    """
    shell.list_base_channels = MagicMock(return_value=["leap-15.6", "sles15-sp6"])
    shell.list_child_channels = MagicMock(return_value=["leap-15.6-updates"])
    shell.do_softwarechannel_listmanageablechannels = MagicMock(
        return_value=["leap-15.6", "leap-15.6-updates", "sles15-sp6"]
    )
    shell.client.channel.access.getOrgSharing = MagicMock(return_value="public")

    mprint = MagicMock()
    with patch("spacecmd.softwarechannel.print", mprint):
        out = spacecmd.softwarechannel.do_softwarechannel_getorgaccesstree(
            shell, "leap-*"
        )

    assert out == 0
    shell.list_child_channels.assert_called_once_with(parent="leap-15.6")
    assert_expect(
        mprint.call_args_list, "leap-15.6 : public", "leap-15.6-updates : public"
    )


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_getorgaccesstree_not_base_channel(shell):
    """
    Test do_softwarechannel_getorgaccesstree with a channel that is not a base channel.

    :param shell:
    :return:
    """
    shell.list_base_channels = MagicMock(return_value=["leap-15.6"])

    with patch("spacecmd.softwarechannel.logging") as logger:
        out = spacecmd.softwarechannel.do_softwarechannel_getorgaccesstree(
            shell, "leap-15.6-updates"
        )

    assert out == 1
    assert logger.error.called
    assert shell.help_softwarechannel_getorgaccesstree.called
    assert not shell.client.channel.access.getOrgSharing.called


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_setorgaccesstree(shell):
    """
    Test do_softwarechannel_setorgaccesstree sets the sharing of the base channel and its children.

    :param shell:
    :return:
    """
    shell.list_base_channels = MagicMock(return_value=["leap-15.6", "sles15-sp6"])
    shell.list_child_channels = MagicMock(return_value=["leap-15.6-updates"])
    shell.do_softwarechannel_listmanageablechannels = MagicMock(
        return_value=["leap-15.6", "leap-15.6-updates", "sles15-sp6"]
    )

    out = spacecmd.softwarechannel.do_softwarechannel_setorgaccesstree(
        shell, "-d leap-15.6"
    )

    assert out == 0
    assert shell.client.channel.access.setOrgSharing.call_args_list == [
        call(shell.session, "leap-15.6", "private"),
        call(shell.session, "leap-15.6-updates", "private"),
    ]


@pytest.mark.parametrize("args", ["", "leap-15.6", "-e leap-15.6-updates"])
# pylint: disable-next=redefined-outer-name
def test_softwarechannel_setorgaccesstree_wrong_args(shell, args):
    """
    Test do_softwarechannel_setorgaccesstree needs a base channel and a sharing option.

    :param shell:
    :param args:
    :return:
    """
    shell.list_base_channels = MagicMock(return_value=["leap-15.6"])

    with patch("spacecmd.softwarechannel.logging"):
        out = spacecmd.softwarechannel.do_softwarechannel_setorgaccesstree(shell, args)

    assert out == 1
    assert shell.help_softwarechannel_setorgaccesstree.called
    assert not shell.client.channel.access.setOrgSharing.called


@pytest.mark.parametrize("confirm, expected", [(True, 0), (False, 1)])
# pylint: disable-next=redefined-outer-name
def test_softwarechannel_regenerateneededcache(shell, confirm, expected):
    """
    Test do_softwarechannel_regenerateneededcache asks for confirmation.

    :param shell:
    :param confirm:
    :param expected:
    :return:
    """
    shell.user_confirm = MagicMock(return_value=confirm)

    out = spacecmd.softwarechannel.do_softwarechannel_regenerateneededcache(shell, "")

    assert out == expected
    assert shell.client.channel.software.regenerateNeededCache.called == confirm


@pytest.mark.parametrize("option, force", [("", False), ("-f ", True)])
# pylint: disable-next=redefined-outer-name
def test_softwarechannel_regenerateyumcache(shell, option, force):
    """
    Test do_softwarechannel_regenerateyumcache for every channel matching the glob.

    :param shell:
    :param option:
    :param force:
    :return:
    """
    shell.do_softwarechannel_list = MagicMock(
        return_value=["leap-15.6", "leap-15.6-updates", "sles15-sp6"]
    )

    out = spacecmd.softwarechannel.do_softwarechannel_regenerateyumcache(
        shell, option + "leap-*"
    )

    assert out == 0
    assert shell.client.channel.software.regenerateYumCache.call_args_list == [
        call(shell.session, "leap-15.6", force),
        call(shell.session, "leap-15.6-updates", force),
    ]


# pylint: disable-next=redefined-outer-name
def test_softwarechannel_regenerateyumcache_noargs(shell):
    """
    Test do_softwarechannel_regenerateyumcache without channels shows help.

    :param shell:
    :return:
    """
    out = spacecmd.softwarechannel.do_softwarechannel_regenerateyumcache(shell, "")

    assert out == 1
    assert shell.help_softwarechannel_regenerateyumcache.called
    assert not shell.client.channel.software.regenerateYumCache.called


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
