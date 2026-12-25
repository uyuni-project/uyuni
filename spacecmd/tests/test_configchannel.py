# SPDX-FileCopyrightText: Red Hat, Inc.
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-3.0-or-later

# coding: utf-8
"""
Configchannel module unit tests.
"""

import os
from unittest.mock import MagicMock, mock_open, patch

# pylint: disable-next=unused-import
from helpers import shell, assert_expect, assert_list_args_expect, assert_args_expect
import spacecmd.configchannel


class TestSCConfigChannel:
    """
    Test configuration channel.
    """

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_list_noret(self, shell):
        """
        Test configuration channel list, no data return.

        :param shell:
        :return:
        """
        shell.client.configchannel.listGlobals = MagicMock(
            return_value=[
                {"label": "base_channel"},
                {"label": "boese_channel"},
                {"label": "other_channel"},
                {"label": "ze_channel"},
                {"label": "and_some_channel"},
                {"label": "another_channel"},
            ]
        )
        mprint = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt:
            ret = spacecmd.configchannel.do_configchannel_list(
                shell, "", doreturn=False
            )

        assert ret is None
        assert mprint.called
        assert shell.client.configchannel.listGlobals.called

        assert_expect(
            mprint.call_args_list,
            "and_some_channel\nanother_channel\nbase_channel"
            "\nboese_channel\nother_channel\nze_channel",
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_list_data(self, shell):
        """
        Test configuration channel list, return data.

        :param shell:
        :return:
        """
        shell.client.configchannel.listGlobals = MagicMock(
            return_value=[
                {"label": "base_channel"},
                {"label": "boese_channel"},
                {"label": "other_channel"},
                {"label": "ze_channel"},
                {"label": "and_some_channel"},
                {"label": "another_channel"},
            ]
        )
        mprint = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt:
            ret = spacecmd.configchannel.do_configchannel_list(shell, "", doreturn=True)

        assert not mprint.called
        assert ret is not None
        assert shell.client.configchannel.listGlobals.called
        assert ret == [
            "and_some_channel",
            "another_channel",
            "base_channel",
            "boese_channel",
            "other_channel",
            "ze_channel",
        ]

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_listsystems_api_version_handling(self, shell):
        """
        Test configchannel listsystems function. Check version limitation.

        :param shell:
        :return:
        """
        shell.check_api_version = MagicMock(return_value=False)
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_listsystems(shell, "")

        assert not mprint.called
        assert not shell.client.configchannel.listSubscribedSystems.called
        assert not shell.help_configchannel_listsystems.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_listsystems_api_noarg(self, shell):
        """
        Test configchannel listsystems function. No arguments passed.

        :param shell:
        :return:
        """
        shell.check_api_version = MagicMock(return_value=True)
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_listsystems(shell, "")

        assert not mprint.called
        assert not shell.client.configchannel.listSubscribedSystems.called
        assert shell.help_configchannel_listsystems.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_listsystems_api_sorted_output(self, shell):
        """
        Test configchannel listsystems function. Output must be sorted.

        :param shell:
        :return:
        """
        shell.client.configchannel.listSubscribedSystems = MagicMock(
            return_value=[
                {"name": "sisteme"},
                {"name": "system"},
                {"name": "exbox"},
                {"name": "zitrix"},
                {"name": "paystation-4"},
                {"name": "azure"},
                {"name": "quakearena"},
                {"name": "awsbox"},
                {"name": "beigebox"},
            ]
        )
        shell.check_api_version = MagicMock(return_value=True)
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_listsystems(shell, "some_channel")

        assert not shell.help_configchannel_listsystems.called
        assert mprint.called
        assert shell.client.configchannel.listSubscribedSystems.called
        assert_expect(
            mprint.call_args_list,
            "awsbox\nazure\nbeigebox\nexbox\npaystation-4"
            "\nquakearena\nsisteme\nsystem\nzitrix",
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_listfiles_noarg(self, shell):
        """
        Test configchannel_listfiles function. No args.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_listfiles(shell, "")

        assert not shell.client.configchannel.listFiles.called
        assert not mprint.called
        assert shell.help_configchannel_listfiles.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_listfiles_sorted_data(self, shell):
        """
        Test configchannel_listfiles function. Data is sorted for STDOUT.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.client.configchannel.listFiles = MagicMock(
            return_value=[
                {"path": "/tmp/somefile.txt"},
                {"path": "/tmp/zypper.rpm"},
                {"path": "/tmp/aaa_base.rpm"},
                {"path": "/tmp/someother.txt"},
                {"path": "/etc/whatever.conf"},
                {"path": "/etc/ssh.conf"},
            ]
        )
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            # pylint: disable-next=unused-variable
            data = spacecmd.configchannel.do_configchannel_listfiles(
                shell, "some_channel"
            )

        assert not shell.help_configchannel_listfiles.called
        assert shell.client.configchannel.listFiles.called
        assert mprint.called
        assert_expect(
            mprint.call_args_list,
            "/etc/ssh.conf\n/etc/whatever.conf\n/tmp/aaa_base.rpm"
            "\n/tmp/somefile.txt\n/tmp/someother.txt\n/tmp/zypper.rpm",
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_listfiles_sorted_data_out(self, shell):
        """
        Test configchannel_listfiles function. Data is sorted as a type.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.client.configchannel.listFiles = MagicMock(
            return_value=[
                {"path": "/tmp/somefile.txt"},
                {"path": "/tmp/zypper.rpm"},
                {"path": "/tmp/aaa_base.rpm"},
                {"path": "/tmp/someother.txt"},
                {"path": "/etc/whatever.conf"},
                {"path": "/etc/ssh.conf"},
            ]
        )
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            data = spacecmd.configchannel.do_configchannel_listfiles(
                shell, "some_channel", doreturn=True
            )

        assert not mprint.called
        assert not shell.help_configchannel_listfiles.called
        assert shell.client.configchannel.listFiles.called

        assert data == [
            "/etc/ssh.conf",
            "/etc/whatever.conf",
            "/tmp/aaa_base.rpm",
            "/tmp/somefile.txt",
            "/tmp/someother.txt",
            "/tmp/zypper.rpm",
        ]

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_forcedeploy_noargs(self, shell):
        """
        Test configchannel_forcedeploy function. No arguments.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_forcedeploy(shell, "")

        assert not mprint.called
        assert not logger.error.called
        assert not logger.info.called
        assert not logger.warning.called
        assert not shell.client.configchannel.listFiles.called
        assert not shell.client.configchannel.listSubscribedSystems.called
        assert not shell.client.configchannel.deployAllSystems.called
        assert shell.help_configchannel_forcedeploy.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_forcedeploy_too_much_args(self, shell):
        """
        Test configchannel_forcedeploy function. Too much arguments.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_forcedeploy(
                shell, "base_channel illegally_entered_channel"
            )

        assert not mprint.called
        assert not logger.error.called
        assert not logger.info.called
        assert not logger.warning.called
        assert not shell.client.configchannel.listFiles.called
        assert not shell.client.configchannel.listSubscribedSystems.called
        assert not shell.client.configchannel.deployAllSystems.called
        assert shell.help_configchannel_forcedeploy.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_forcedeploy_no_files(self, shell):
        """
        Test configchannel_forcedeploy function. No files found (or incomplete data).

        :param shell:
        :return:
        """
        shell.client.configchannel.listFiles = MagicMock(
            return_value=[
                {"pfad": "/der/hund"},
            ]
        )
        mprint = MagicMock()
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_forcedeploy(shell, "base_channel")

        assert not shell.help_configchannel_forcedeploy.called
        assert not logger.error.called
        assert not logger.info.called
        assert not logger.warning.called
        assert not shell.client.configchannel.listSubscribedSystems.called
        assert not shell.client.configchannel.deployAllSystems.called
        assert shell.client.configchannel.listFiles.called
        assert mprint.called
        assert_expect(mprint.call_args_list, "No files within selected configchannel.")

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_forcedeploy_no_systems(self, shell):
        """
        Test configchannel_forcedeploy function. No subscribed systems.

        :param shell:
        :return:
        """
        shell.client.configchannel.listFiles = MagicMock(
            return_value=[
                {"path": "/tmp/file1.txt"},
                {"path": "/tmp/file2.txt"},
            ]
        )
        shell.client.configchannel.listSubscribedSystems(return_value=[])
        mprint = MagicMock()
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_forcedeploy(shell, "base_channel")

        assert not shell.help_configchannel_forcedeploy.called
        assert not logger.error.called
        assert not logger.info.called
        assert not logger.warning.called
        assert not shell.client.configchannel.deployAllSystems.called
        assert shell.client.configchannel.listSubscribedSystems.called
        assert shell.client.configchannel.listFiles.called
        assert mprint.called
        assert_expect(mprint.call_args_list, "Channel has no subscribed Systems")

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_forcedeploy_deploy_output(self, shell):
        """
        Test configchannel_forcedeploy function. Output test.

        :param shell:
        :return:
        """
        shell.client.configchannel.listFiles = MagicMock(
            return_value=[
                {"path": "/tmp/file1.txt"},
                {"path": "/tmp/file2.txt"},
            ]
        )
        shell.client.configchannel.listSubscribedSystems = MagicMock(
            return_value=[
                {"name": "butterfly.acme.org"},
                {"name": "beigebox.acme.org"},
            ]
        )
        mprint = MagicMock()
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_forcedeploy(shell, "base_channel")

        assert not shell.help_configchannel_forcedeploy.called
        assert not logger.error.called
        assert not logger.info.called
        assert not logger.warning.called
        assert shell.client.configchannel.deployAllSystems.called
        assert shell.client.configchannel.listSubscribedSystems.called
        assert shell.client.configchannel.listFiles.called
        assert mprint.called
        assert_expect(
            mprint.call_args_list,
            "Force deployment of the following configfiles:",
            "==============================================",
            "/tmp/file1.txt\n/tmp/file2.txt",
            "\nOn these systems:",
            "=================",
            "beigebox.acme.org\nbutterfly.acme.org",
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_filedetails_no_args(self, shell):
        """
        Test configchannel_filedetails function with no arguments.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_filedetails(shell, "")

        assert not shell.client.configchannel.lookupFileInfo.called
        assert not shell.do_configchannel_listfiles.called
        assert not mprint.called
        assert not logger.warning.called
        assert not logger.error.called
        assert not logger.info.called
        assert shell.help_configchannel_filedetails.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_filedetails_wrong_amt_args(self, shell):
        """
        Test configchannel_filedetails function with wrong amount of arguments.

        :param shell:
        :return:
        """
        for args in ["one", "one two three four", "one two three four five"]:
            mprint = MagicMock()
            logger = MagicMock()
            shell.user_confirm = MagicMock()
            # pylint: disable-next=unused-variable
            with patch("spacecmd.configchannel.print", mprint) as prt, patch(
                "spacecmd.configchannel.logging",
                logger,
                # pylint: disable-next=unused-variable
            ) as lgr:
                spacecmd.configchannel.do_configchannel_filedetails(shell, args)

            assert not shell.client.configchannel.lookupFileInfo.called
            assert not shell.do_configchannel_listfiles.called
            assert not mprint.called
            assert not logger.warning.called
            assert not logger.error.called
            assert not logger.info.called
            assert shell.help_configchannel_filedetails.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_filedetails_wrong_revision(self, shell):
        """
        Test configchannel_filedetails function with wrong amount of arguments.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_filedetails(
                shell, "base_channel /tmp/file.txt kaboom"
            )

        assert not shell.client.configchannel.lookupFileInfo.called
        assert not shell.do_configchannel_listfiles.called
        assert not mprint.called
        assert not logger.warning.called
        assert not logger.info.called
        assert not shell.help_configchannel_filedetails.called
        assert logger.error.called

        assert_args_expect(
            logger.error.call_args_list, [(("Invalid revision: %s", "kaboom"), {})]
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_filedetails_invalid_files(self, shell):
        """
        Test configchannel_filedetails function with invalid files.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        shell.do_configchannel_listfiles = MagicMock(
            return_value=[
                "/tmp/valid.file",
                "/tmp/another-valid.file",
            ]
        )
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_filedetails(
                shell, "base_channel /tmp/file.txt"
            )

        assert not shell.client.configchannel.lookupFileInfo.called
        assert not mprint.called
        assert not logger.info.called
        assert not shell.help_configchannel_filedetails.called
        assert not logger.error.called
        assert shell.do_configchannel_listfiles.called
        assert logger.warning.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_filedetails_with_invalid_revision(self, shell):
        """
        Test configchannel_filedetails function with invalid revision

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        shell.do_configchannel_listfiles = MagicMock(
            return_value=["/tmp/valid.file", "/tmp/another-valid.file", "/tmp/file.txt"]
        )
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_filedetails(
                shell, "base_channel /tmp/file.txt 0.3"
            )

        assert not logger.info.called
        assert not shell.help_configchannel_filedetails.called
        assert not logger.warning.called
        assert not shell.client.configchannel.lookupFileInfo.called
        assert not mprint.called
        assert not shell.do_configchannel_listfiles.called
        assert logger.error.called

        assert_args_expect(
            logger.error.call_args_list, [(("Invalid revision: %s", "0.3"), {})]
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_filedetails_with_correct_revision_na(self, shell):
        """
        Test configchannel_filedetails function with correct revision, data N/A.

        :param shell:
        :return:
        """
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        shell.client.configchannel.lookupFileInfo = MagicMock(
            return_value={"path": "/tmp.file.txt"}
        )
        shell.do_configchannel_listfiles = MagicMock(
            return_value=["/tmp/valid.file", "/tmp/another-valid.file", "/tmp/file.txt"]
        )
        with patch("spacecmd.configchannel.print") as mprint, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            # pylint: disable-next=unused-variable
            result = spacecmd.configchannel.do_configchannel_filedetails(
                shell, "base_channel /tmp/file.txt 3"
            )

        assert not logger.info.called
        assert not shell.help_configchannel_filedetails.called
        assert not logger.warning.called
        assert not logger.error.called
        assert shell.client.configchannel.lookupFileInfo.called
        assert shell.do_configchannel_listfiles.called

        assert_list_args_expect(
            mprint.call_args_list,
            [
                "Path:     /tmp.file.txt",
                "Type:     N/A",
                "Revision: N/A",
                "Created:  N/A",
                "Modified: N/A",
                "",
                "Owner:           N/A",
                "Group:           N/A",
                "Mode:            N/A",
                "SELinux Context: N/A",
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_filedetails_with_correct_revision_data(self, shell):
        """
        Test configchannel_filedetails function with correct revision, data available.

        :param shell:
        :return:
        """
        logger = MagicMock()
        shell.user_confirm = MagicMock()
        shell.client.configchannel.lookupFileInfo = MagicMock(
            return_value={
                "path": "/tmp.file.txt",
                "type": "file",
                "revision": "3",
                "creation": "2019.01.01",
                "modified": "2019.01.02",
                "owner": "Fred",
                "group": "lusers",
                "permissions_mode": "0700",
                "selinux_ctx": "system_u",
                "sha256": "1234567",
                "binary": False,
                "contents": "Improper keyboard linear orientation",
            }
        )
        shell.do_configchannel_listfiles = MagicMock(
            return_value=["/tmp/valid.file", "/tmp/another-valid.file", "/tmp/file.txt"]
        )
        with patch("spacecmd.configchannel.print") as mprint, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            # pylint: disable-next=unused-variable
            result = spacecmd.configchannel.do_configchannel_filedetails(
                shell, "base_channel /tmp/file.txt 3"
            )

        assert not logger.info.called
        assert not shell.help_configchannel_filedetails.called
        assert not logger.warning.called
        assert not logger.error.called
        assert shell.client.configchannel.lookupFileInfo.called
        assert shell.do_configchannel_listfiles.called

        assert_list_args_expect(
            mprint.call_args_list,
            [
                "Path:     /tmp.file.txt",
                "Type:     file",
                "Revision: 3",
                "Created:  2019.01.01",
                "Modified: 2019.01.02",
                "",
                "Owner:           Fred",
                "Group:           lusers",
                "Mode:            0700",
                "SELinux Context: system_u",
                "SHA256:          1234567",
                "Binary:          False",
                "",
                "Contents",
                "--------",
                "Improper keyboard linear orientation",
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_backup_noargs(self, shell):
        """
        Test configchannel_backup function without args.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=invalid-name
        _datetime = MagicMock()
        # pylint: disable-next=invalid-name
        _os = MagicMock()
        with patch("spacecmd.configchannel.open", create=True) as mopen, patch(
            "spacecmd.configchannel.os",
            _os,
            # pylint: disable-next=unused-variable,unused-variable
        ) as mck_os, patch("spacecmd.configchannel.print", mprint) as mck_prt, patch(
            "spacecmd.configchannel.logging",
            mprint,
            # pylint: disable-next=unused-variable
        ) as mck_lgr:
            mopen.return_value = MagicMock(spec=open)
            spacecmd.configchannel.do_configchannel_backup(shell, "")

        assert not mprint.called
        assert not logger.error.called
        assert not mopen.called
        assert not shell.client.configchannel.lookupFileInfo.called
        assert not shell.do_configchannel_listfiles.called
        assert not _os.path.expanduser.called
        assert not _os.path.join.called
        assert not _datetime.called
        assert shell.help_configchannel_backup.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_backup_outputdir_failure(self, shell):
        """
        Test configchannel_backup function with output directory failed to be created.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=invalid-name
        _datetime = MagicMock()
        # pylint: disable-next=invalid-name
        _os = MagicMock()
        _os.path.expanduser = MagicMock(return_value="/dev/null/bofh")
        _os.path.isdir = MagicMock(return_value=False)
        _os.makedirs = MagicMock(side_effect=OSError("Fractal learning curve"))
        with patch("spacecmd.configchannel.open", create=True) as mopen, patch(
            "spacecmd.configchannel.os",
            _os,
            # pylint: disable-next=unused-variable,unused-variable
        ) as mck_os, patch("spacecmd.configchannel.dir", mprint) as mck_prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as mck_lgr:
            mopen.return_value = MagicMock(spec=open)
            spacecmd.configchannel.do_configchannel_backup(
                shell, "base_channel /tmp/somewhere"
            )

        assert not shell.help_configchannel_backup.called
        assert not mprint.called
        assert not mopen.called
        assert not shell.client.configchannel.lookupFileInfo.called
        assert not shell.do_configchannel_listfiles.called
        assert not _os.path.join.called
        assert not _datetime.called
        assert _os.path.expanduser.called
        assert logger.error.called

        assert_args_expect(
            logger.error.call_args_list,
            [(("Could not create output directory: %s", "Fractal learning curve"), {})],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_backup_outputdir_metainfo_failure(self, shell):
        """
        Test configchannel_backup function with output directory, failed to create metainfo.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=invalid-name
        _datetime = MagicMock()
        # pylint: disable-next=invalid-name
        _os = MagicMock()
        _os.path.expanduser = MagicMock(return_value="/dev/null/bofh")
        _os.path.isdir = MagicMock(return_value=False)
        _os.path.join = os.path.join
        _os.makedirs = MagicMock()
        with patch(
            "spacecmd.configchannel.open",
            MagicMock(side_effect=IOError("Bugs in the RAID")),
            # pylint: disable-next=unused-variable
        ) as mopen, patch("spacecmd.configchannel.os", _os) as mck_os, patch(
            "spacecmd.configchannel.print",
            mprint,
            # pylint: disable-next=unused-variable
        ) as mck_prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as mck_lgr:
            spacecmd.configchannel.do_configchannel_backup(
                shell, "base_channel /tmp/somewhere"
            )

        assert not shell.help_configchannel_backup.called
        assert not mprint.called
        assert not _datetime.called
        assert mopen.called
        assert shell.client.configchannel.lookupFileInfo.called
        assert shell.do_configchannel_listfiles.called
        assert _os.path.expanduser.called
        assert logger.error.called

        assert_args_expect(
            logger.error.call_args_list,
            [
                (
                    (
                        'Could not create "%s" file: %s',
                        "/dev/null/bofh/.metainfo",
                        "Bugs in the RAID",
                    ),
                    {},
                )
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_backup_success(self, shell):
        """
        Test configchannel_backup writes metainfo and files with UTF-8 context managers.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        _os = MagicMock()
        _os.path.expanduser = MagicMock(return_value="/dev/null/bofh")
        _os.path.isdir = MagicMock(return_value=True)
        _os.path.join = os.path.join
        _os.path.dirname = os.path.dirname
        shell.do_configchannel_listfiles = MagicMock(return_value=["/etc/test.conf"])
        shell.client.configchannel.lookupFileInfo = MagicMock(
            return_value=[
                {
                    "path": "/etc/test.conf",
                    "type": "file",
                    "revision": 1,
                    "creation": "2026-01-01",
                    "modified": "2026-01-01",
                    "owner": "root",
                    "group": "root",
                    "permissions_mode": "644",
                    "selinux_ctx": "",
                    "sha256": "abc123",
                    "binary": False,
                    "contents": "hello",
                }
            ]
        )
        mopen = mock_open()
        with patch("spacecmd.configchannel.open", mopen), patch(
            "spacecmd.configchannel.os", _os
        ), patch("spacecmd.configchannel.print", mprint), patch(
            "spacecmd.configchannel.logging", logger
        ):
            ret = spacecmd.configchannel.do_configchannel_backup(
                shell, "base_channel /tmp/somewhere"
            )

        assert ret == 0
        assert_args_expect(
            mopen.call_args_list,
            [
                (("/dev/null/bofh/.metainfo", "w"), {"encoding": "utf-8"}),
                (("/dev/null/bofh/etc/test.conf", "w"), {"encoding": "utf-8"}),
            ],
        )
        assert mopen.return_value.__exit__.call_count == 2
        assert not logger.error.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_backup_closes_metainfo_on_error(self, shell):
        """
        Test configchannel_backup closes metainfo handle when an error occurs in loop.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        _os = MagicMock()
        _os.path.expanduser = MagicMock(return_value="/dev/null/bofh")
        _os.path.isdir = MagicMock(side_effect=[True, False])
        _os.path.join = os.path.join
        _os.path.dirname = os.path.dirname
        _os.makedirs = MagicMock(
            side_effect=OSError(28, "No space left on device", "/dev/null/bofh/etc")
        )
        shell.do_configchannel_listfiles = MagicMock(return_value=["/etc/test.conf"])
        shell.client.configchannel.lookupFileInfo = MagicMock(
            return_value=[
                {
                    "path": "/etc/test.conf",
                    "type": "file",
                    "revision": 1,
                    "creation": "2026-01-01",
                    "modified": "2026-01-01",
                    "owner": "root",
                    "group": "root",
                    "permissions_mode": "644",
                    "selinux_ctx": "",
                    "sha256": "abc123",
                    "binary": False,
                    "contents": "hello",
                }
            ]
        )
        mopen = mock_open()
        with patch("spacecmd.configchannel.open", mopen), patch(
            "spacecmd.configchannel.os", _os
        ), patch("spacecmd.configchannel.print", mprint), patch(
            "spacecmd.configchannel.logging", logger
        ):
            ret = spacecmd.configchannel.do_configchannel_backup(
                shell, "base_channel /tmp/somewhere"
            )

        assert ret == 1
        assert mopen.return_value.__exit__.called
        assert logger.error.called
        assert logger.error.call_args[0][1] == "/dev/null/bofh/etc"

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_details_noargs(self, shell):
        """
        Test configchannel_details without directory.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()

        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            out = spacecmd.configchannel.do_configchannel_details(shell, "")

        assert out is None
        assert not mprint.called
        assert not shell.client.configchannel.getDetails.called
        assert not shell.client.configchannel.listFiles.called
        assert shell.help_configchannel_details.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_details_channel(self, shell):
        """
        Test configchannel_details.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.client.configchannel.getDetails = MagicMock(
            return_value={
                "label": "base_channel",
                "name": "Base Channel",
                "description": "Base channel with some stuff",
                "configChannelType": {"label": "Stuff"},
            }
        )
        shell.client.configchannel.listFiles = MagicMock(
            return_value=[
                {"path": "/dev/null/vim.rpm"},
                {"path": "/dev/null/pico.rpm"},
                {"path": "/dev/null/java.rpm"},
            ]
        )

        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.print", mprint) as prt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            out = spacecmd.configchannel.do_configchannel_details(shell, "base_channel")

        assert not mprint.called
        assert not shell.help_configchannel_details.called
        assert out is not None
        assert shell.client.configchannel.getDetails.called
        assert shell.client.configchannel.listFiles.called

        assert out == [
            "Label:       base_channel",
            "Name:        Base Channel",
            "Description: Base channel with some stuff",
            "Type:        Stuff",
            "",
            "Files",
            "-----",
            "/dev/null/vim.rpm",
            "/dev/null/pico.rpm",
            "/dev/null/java.rpm",
        ]

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_create_noargs(self, shell):
        """
        Test configchannel_create, without arguments (turns into interactive).

        :param shell:
        :return:
        """
        puser = MagicMock(
            side_effect=[
                "John Smith",
                "config_channel",
                "Not ISO 9000 compliant",
                "normal",
            ]
        )
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.prompt_user", puser) as pmt:
            spacecmd.configchannel.do_configchannel_create(shell, "")

        assert puser.called
        assert shell.client.configchannel.create.called

        assert_args_expect(
            shell.client.configchannel.create.call_args_list,
            [
                (
                    (
                        shell.session,
                        "config_channel",
                        "John Smith",
                        "Not ISO 9000 compliant",
                        "normal",
                    ),
                    {},
                )
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_create_noargs_type_state(self, shell):
        """
        Test configchannel_create, interactive, testing "state" type.

        :param shell:
        :return:
        """
        puser = MagicMock(
            side_effect=[
                "John Smith",
                "config_channel",
                "Not ISO 9000 compliant",
                "state",
            ]
        )
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.prompt_user", puser) as pmt:
            spacecmd.configchannel.do_configchannel_create(shell, "")

        assert puser.called
        assert shell.client.configchannel.create.called

        assert_args_expect(
            shell.client.configchannel.create.call_args_list,
            [
                (
                    (
                        shell.session,
                        "config_channel",
                        "John Smith",
                        "Not ISO 9000 compliant",
                        "state",
                    ),
                    {},
                )
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_create_noargs_wrong_type(self, shell):
        """
        Test configchannel_create, interactive, stop on wrong type

        :param shell:
        :return:
        """
        logger = MagicMock()
        puser = MagicMock(
            side_effect=[
                "John Smith",
                "config_channel",
                "Not ISO 9000 compliant",
                "sausage",
            ]
        )
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.prompt_user", puser) as pmt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_create(shell, "")

        assert not shell.client.configchannel.create.called
        assert puser.called
        assert logger.error.called
        assert_args_expect(
            logger.error.call_args_list,
            [(("Only [normal/state] values are acceptable for type",), {})],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_delete_noargs(self, shell):
        """
        Delete channel, no args.

        :param shell:
        :return:
        """

        logger = MagicMock()
        mprint = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.configchannel.print",
            mprint,
            # pylint: disable-next=unused-variable
        ) as prt:
            spacecmd.configchannel.do_configchannel_delete(shell, "")

        assert not logger.error.called
        assert not shell.client.configchannel.deleteChannels.called
        assert not logger.debug.called
        assert not mprint.called
        assert not shell.do_configchannel_list.called
        assert shell.help_configchannel_delete.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_delete_wrong_channel(self, shell):
        """
        Delete channel, missing channel

        :param shell:
        :return:
        """

        logger = MagicMock()
        mprint = MagicMock()
        shell.do_configchannel_list = MagicMock(return_value=["base_channel"])
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.configchannel.print",
            mprint,
            # pylint: disable-next=unused-variable
        ) as prt:
            spacecmd.configchannel.do_configchannel_delete(shell, "funny_channel")

        assert not mprint.called
        assert not shell.client.configchannel.deleteChannels.called
        assert not shell.help_configchannel_delete.called
        assert logger.error.called
        assert logger.debug.called

        assert_args_expect(
            logger.debug.call_args_list,
            [
                (
                    (
                        "configchannel_delete called with args ['funny_channel'], channels=[]",
                    ),
                    {},
                )
            ],
        )
        assert_args_expect(
            logger.error.call_args_list,
            [(("No channels matched argument(s): funny_channel",), {})],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_delete(self, shell):
        """
        Test configchannel_delete

        :param shell:
        :return:
        """

        logger = MagicMock()
        mprint = MagicMock()
        shell.do_configchannel_list = MagicMock(return_value=["base_channel"])
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.configchannel.print",
            mprint,
            # pylint: disable-next=unused-variable
        ) as prt:
            spacecmd.configchannel.do_configchannel_delete(shell, "base*")

        assert not shell.help_configchannel_delete.called
        assert not logger.error.called
        assert mprint.called
        assert shell.client.configchannel.deleteChannels.called
        assert logger.debug.called

        assert_args_expect(
            logger.debug.call_args_list,
            [
                (
                    (
                        "configchannel_delete called with args ['base.*'], channels=['base_channel']",
                    ),
                    {},
                )
            ],
        )
        assert_args_expect(
            shell.client.configchannel.deleteChannels.call_args_list,
            [((shell.session, ["base_channel"]), {})],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_addfile_interactive_wrong_channels_abrt(self, shell):
        """
        Test configchannel_addfile, interactive. Abort keep asking user about
        channels that cannot be obtained.

        :param shell:
        :return:
        """
        logger = MagicMock()
        mprint = MagicMock()
        prompter = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.configchannel.prompt_user",
            prompter,
            # pylint: disable-next=unused-variable,unused-variable
        ) as pmt, patch("spacecmd.configchannel.print", mprint) as prt:
            spacecmd.configchannel.do_configchannel_addfile(shell, "")

        assert not shell.client.configchannel.createOrUpdate.called
        assert not shell.client.configchannel.createOrUpdateSymlink.called
        assert not shell.configfile_getinfo.called
        assert not shell.client.configchannel.lookupFileInfo.called
        assert mprint.called
        assert logger.warning.called
        assert shell.do_configchannel_list.called

        assert_list_args_expect(
            mprint.call_args_list,
            [
                "Configuration Channels",
                "----------------------",
                "",
                "",
                "",
                "",
                "Configuration Channels",
                "----------------------",
                "",
                "",
                "",
                "",
                "Configuration Channels",
                "----------------------",
                "",
                "",
                "",
                "",
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_addfile_interactive_update_path(self, shell):
        """
        Test configchannel_addfile, interactive. Update path.

        :param shell:
        :return:
        """
        logger = MagicMock()
        mprint = MagicMock()
        shell.check_api_version = MagicMock(return_value=False)
        shell.configfile_getinfo = MagicMock(
            return_value={"selinux_ctx": None, "revision": "3", "contents": None}
        )
        prompter = MagicMock(side_effect=["cfg_channel", "/tmp/cfgch"])
        shell.do_configchannel_list = MagicMock(
            return_value=["cfg_channel", "another_cfg_channel", "perfect_cfg_channel"]
        )
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.configchannel.prompt_user",
            prompter,
            # pylint: disable-next=unused-variable,unused-variable
        ) as pmt, patch("spacecmd.configchannel.print", mprint) as prt:
            spacecmd.configchannel.do_configchannel_addfile(shell, "")

        assert not shell.client.configchannel.createOrUpdateSymlink.called
        assert not logger.warning.called
        assert not logger.debug.called
        assert not logger.error.called
        assert not shell.help_configchannel_addfile.called
        assert shell.client.configchannel.createOrUpdatePath.called
        assert shell.configfile_getinfo.called
        assert shell.client.configchannel.lookupFileInfo.called
        assert mprint.called
        assert shell.do_configchannel_list.called

        assert_list_args_expect(
            mprint.call_args_list,
            [
                "Configuration Channels",
                "----------------------",
                "another_cfg_channel\ncfg_channel\nperfect_cfg_channel",
                "",
            ],
        )
        assert_args_expect(
            shell.client.configchannel.createOrUpdatePath.call_args_list,
            [
                (
                    (
                        shell.session,
                        "cfg_channel",
                        "/tmp/cfgch",
                        False,
                        {"contents": None},
                    ),
                    {},
                )
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_addfile_interactive_update_symlink(self, shell):
        """
        Test configchannel_addfile, interactive. Update path.

        :param shell:
        :return:
        """
        logger = MagicMock()
        mprint = MagicMock()
        shell.check_api_version = MagicMock(return_value=False)
        shell.configfile_getinfo = MagicMock(
            return_value={"selinux_ctx": None, "revision": "3", "contents": None}
        )
        prompter = MagicMock(side_effect=["cfg_channel", "/tmp/cfgch"])
        shell.do_configchannel_list = MagicMock(
            return_value=["cfg_channel", "another_cfg_channel", "perfect_cfg_channel"]
        )
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.configchannel.prompt_user",
            prompter,
            # pylint: disable-next=unused-variable,unused-variable
        ) as pmt, patch("spacecmd.configchannel.print", mprint) as prt:
            spacecmd.configchannel.do_configchannel_addfile(shell, "-s -c cfg_channel")

        assert not logger.warning.called
        assert not logger.debug.called
        assert not logger.error.called
        assert not shell.help_configchannel_addfile.called
        assert not shell.client.configchannel.createOrUpdatePath.called
        assert not shell.client.configchannel.lookupFileInfo.called
        assert not mprint.called
        assert not shell.do_configchannel_list.called
        assert shell.client.configchannel.createOrUpdateSymlink.called
        assert shell.configfile_getinfo.called

        assert_args_expect(
            shell.client.configchannel.createOrUpdateSymlink.call_args_list,
            [
                (
                    (
                        shell.session,
                        "cfg_channel",
                        None,
                        {"selinux_ctx": None, "revision": "3", "contents": None},
                    ),
                    {},
                )
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_removefiles_noargs(self, shell):
        """
        Test do_configchannel_removefiles no args.

        :param shell:
        :return:
        """
        spacecmd.configchannel.do_configchannel_removefiles(shell, "")

        assert not shell.client.configchannel.deleteFiles.called
        assert shell.help_configchannel_removefiles.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_removefiles_no_interactive(self, shell):
        """
        Test do_configchannel_removefiles non interactive (options.yes = True)

        :param shell:
        :return:
        """
        spacecmd.configchannel.do_configchannel_removefiles(
            shell, "somechannel /tmp/deleteme"
        )

        assert not shell.help_configchannel_removefiles.called
        assert shell.client.configchannel.deleteFiles.called
        assert_args_expect(
            shell.client.configchannel.deleteFiles.call_args_list,
            [((shell.session, "somechannel", ["/tmp/deleteme"]), {})],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_removefiles_interactive(self, shell):
        """
        Test do_configchannel_removefiles interactive (options.yes = False)

        :param shell:
        :return:
        """
        shell.options.yes = False
        shell.user_confirm = MagicMock(return_value=True)
        spacecmd.configchannel.do_configchannel_removefiles(
            shell, "somechannel /tmp/deleteme"
        )

        assert not shell.help_configchannel_removefiles.called
        assert shell.client.configchannel.deleteFiles.called
        assert_args_expect(
            shell.client.configchannel.deleteFiles.call_args_list,
            [((shell.session, "somechannel", ["/tmp/deleteme"]), {})],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_verifyfile_noargs(self, shell):
        """
        Test do_configchannel_verifyfile no args.

        :param shell:
        :return:
        """
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr:
            spacecmd.configchannel.do_configchannel_verifyfile(shell, "")

        assert not shell.client.configchannel.scheduleFileComparisons.called
        assert not logger.error.called
        assert not logger.info.called
        assert not shell.expand_systems.called
        assert not shell.ssm.keys.called
        assert not shell.get_system_id.called
        assert shell.help_configchannel_verifyfile.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_verifyfile_valid_args(self, shell):
        """
        Test do_configchannel_verifyfile, args validation.

        :param shell:
        :return:
        """
        for arg in ["base_channel", "base_channel /tmp/somefile"]:
            logger = MagicMock()
            # pylint: disable-next=unused-variable
            with patch("spacecmd.configchannel.logging", logger) as lgr:
                spacecmd.configchannel.do_configchannel_verifyfile(shell, arg)

            assert not shell.client.configchannel.scheduleFileComparisons.called
            assert not logger.error.called
            assert not logger.info.called
            assert not shell.expand_systems.called
            assert not shell.ssm.keys.called
            assert not shell.get_system_id.called
            assert shell.help_configchannel_verifyfile.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_verifyfile_ssm_no_systems(self, shell):
        """
        Test do_configchannel_verifyfile, SSM used. No systems has been found.

        :param shell:
        :return:
        """
        logger = MagicMock()
        shell.ssm.keys = MagicMock(return_value={})
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr:
            spacecmd.configchannel.do_configchannel_verifyfile(
                shell, "base_channel /tmp/somefile ssm"
            )

        assert not shell.client.configchannel.scheduleFileComparisons.called
        assert not logger.info.called
        assert not shell.expand_systems.called
        assert not shell.get_system_id.called
        assert not shell.help_configchannel_verifyfile.called
        assert logger.error.called
        assert shell.ssm.keys.called

        assert_expect(logger.error.call_args_list, "No valid system selected")

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_verifyfile_ssm_no_valid_systems(self, shell):
        """
        Test do_configchannel_verifyfile, SSM used. No valid systems found (ID 0).

        :param shell:
        :return:
        """
        logger = MagicMock()
        shell.ssm.keys = MagicMock(return_value={"acme": {}, "beigebox": {}})
        shell.get_system_id = MagicMock(return_value=0)
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr:
            spacecmd.configchannel.do_configchannel_verifyfile(
                shell, "base_channel /tmp/somefile ssm"
            )

        assert not shell.client.configchannel.scheduleFileComparisons.called
        assert not logger.info.called
        assert not shell.expand_systems.called
        assert not shell.help_configchannel_verifyfile.called
        assert shell.get_system_id.called
        assert logger.error.called
        assert shell.ssm.keys.called

        assert_expect(logger.error.call_args_list, "No valid system selected")

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_verifyfile_no_valid_systems(self, shell):
        """
        Test do_configchannel_verifyfile, direct systems request. No valid systems found.

        :param shell:
        :return:
        """
        logger = MagicMock()
        shell.expand_systems = MagicMock(return_value={"acme": {}, "beigebox": {}})
        shell.get_system_id = MagicMock(return_value=0)
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr:
            spacecmd.configchannel.do_configchannel_verifyfile(
                shell, "base_channel /tmp/somefile acme box"
            )

        assert not shell.client.configchannel.scheduleFileComparisons.called
        assert not logger.info.called
        assert not shell.help_configchannel_verifyfile.called
        assert not shell.ssm.keys.called
        assert shell.expand_systems.called
        assert shell.get_system_id.called
        assert logger.error.called

        assert_expect(logger.error.call_args_list, "No valid system selected")

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_verifyfile(self, shell):
        """
        Test do_configchannel_verifyfile, direct systems request. Systems found.

        :param shell:
        :return:
        """
        logger = MagicMock()
        shell.expand_systems = MagicMock(return_value={"acme": {}, "beigebox": {}})
        shell.get_system_id = MagicMock(side_effect=[100100, 100200])
        shell.client.configchannel.scheduleFileComparisons = MagicMock(return_value=42)
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr:
            spacecmd.configchannel.do_configchannel_verifyfile(
                shell, "base_channel /tmp/somefile acme box"
            )

        assert not logger.error.called
        assert not shell.help_configchannel_verifyfile.called
        assert not shell.ssm.keys.called
        assert shell.client.configchannel.scheduleFileComparisons.called
        assert logger.info.called
        assert shell.expand_systems.called
        assert shell.get_system_id.called

        assert_args_expect(logger.info.call_args_list, [(("Action ID: 42",), {})])

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_export_noargs_new_file(self, shell):
        """
        Test do_configchannel_export no arguments.

        :param shell:
        :return:
        """
        logger = MagicMock()
        shell.user_confirm = MagicMock(return_value=False)
        json_dumper = MagicMock(return_value=True)
        shell.do_configchannel_list = MagicMock(
            return_value=["cfg_1_channel", "cfg_2_channel"]
        )

        with patch(
            "spacecmd.configchannel.json_dump_to_file",
            json_dumper,
            # pylint: disable-next=unused-variable,unused-variable
        ) as jdmp, patch("spacecmd.configchannel.logging", logger) as lgr:
            spacecmd.configchannel.do_configchannel_export(shell, "")

        assert not logger.error.called
        assert logger.debug.called
        assert logger.info.called
        assert json_dumper.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_export_noargs_new_file_dump_failed(self, shell):
        """
        Test do_configchannel_export no arguments.

        :param shell:
        :return:
        """
        logger = MagicMock()
        shell.user_confirm = MagicMock(return_value=False)
        json_dumper = MagicMock(return_value=False)
        shell.do_configchannel_list = MagicMock(
            return_value=["cfg_1_channel", "cfg_2_channel"]
        )

        with patch(
            "spacecmd.configchannel.json_dump_to_file",
            json_dumper,
            # pylint: disable-next=unused-variable,unused-variable
        ) as jdmp, patch("spacecmd.configchannel.logging", logger) as lgr:
            spacecmd.configchannel.do_configchannel_export(shell, "")

        assert logger.debug.called
        assert logger.info.called
        assert json_dumper.called
        assert logger.error.called

        assert_args_expect(
            logger.error.call_args_list,
            [
                (
                    (
                        "Error saving exported config channels to file: %s",
                        "cc_all.json",
                    ),
                    {},
                )
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_import_noargs(self, shell):
        """
        Test do_configchannel_import no arguments.

        :param shell:
        :return:
        """
        logger = MagicMock()
        json_reader = MagicMock()
        with patch(
            "spacecmd.configchannel.json_read_from_file",
            json_reader,
            # pylint: disable-next=unused-variable,unused-variable
        ) as jrdr, patch("spacecmd.configchannel.logging", logger) as lgr:
            spacecmd.configchannel.do_configchannel_import(shell, "")

        assert not logger.debug.called
        assert not shell.import_configchannel_fromdetails.called
        assert logger.error.called
        assert shell.help_configchannel_import.called
        assert_expect(logger.error.call_args_list, "Error, no filename passed")

    @patch(
        "spacecmd.utils.open",
        MagicMock(side_effect=IOError("Bits self replicate too fast")),
    )
    # pylint: disable-next=redefined-outer-name
    def test_configchannel_import_one_file_noexists_ioerror(self, shell):
        """
        Test do_configchannel_import with one file that does not exists.

        :param shell:
        :return:
        """
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.utils.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as ulgr:
            spacecmd.configchannel.do_configchannel_import(shell, "/tmp/somefile.txt")

        assert not shell.import_configchannel_fromdetails.called
        assert logger.debug.called
        assert logger.error.called

        assert_args_expect(
            logger.debug.call_args_list,
            [(("Passed filename do_configchannel_import %s", "/tmp/somefile.txt"), {})],
        )
        assert_args_expect(
            logger.error.call_args_list,
            [
                (
                    (
                        "Could not open file %s for reading: %s",
                        "/tmp/somefile.txt",
                        "Bits self replicate too fast",
                    ),
                    {},
                ),
                (
                    (
                        "Error, could not read json data from %s",
                        "/tmp/somefile.txt",
                    ),
                    {},
                ),
            ],
        )

    @patch(
        "spacecmd.utils.open",
        MagicMock(
            side_effect=ValueError("All curly braces were replaced with parenthesis")
        ),
    )
    # pylint: disable-next=redefined-outer-name
    def test_configchannel_import_one_file_parse_error(self, shell):
        """
        Test do_configchannel_import with one file that cannot be parsed

        :param shell:
        :return:
        """
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.utils.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as ulgr:
            spacecmd.configchannel.do_configchannel_import(shell, "/tmp/somefile.txt")

        assert not shell.import_configchannel_fromdetails.called
        assert logger.debug.called
        assert logger.error.called

        assert_args_expect(
            logger.debug.call_args_list,
            [(("Passed filename do_configchannel_import %s", "/tmp/somefile.txt"), {})],
        )
        assert_args_expect(
            logger.error.call_args_list,
            [
                (
                    (
                        "Could not parse JSON data from %s: %s",
                        "/tmp/somefile.txt",
                        "All curly braces were replaced with parenthesis",
                    ),
                    {},
                ),
                (
                    (
                        "Error, could not read json data from %s",
                        "/tmp/somefile.txt",
                    ),
                    {},
                ),
            ],
        )

    @patch(
        "spacecmd.utils.open",
        MagicMock(side_effect=Exception("Feature was not beta-tested")),
    )
    # pylint: disable-next=redefined-outer-name
    def test_configchannel_import_one_file_general_error(self, shell):
        """
        Test do_configchannel_import with one file, general exception occurs

        :param shell:
        :return:
        """
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.utils.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as ulgr:
            spacecmd.configchannel.do_configchannel_import(shell, "/tmp/somefile.txt")

        assert not shell.import_configchannel_fromdetails.called
        assert logger.debug.called
        assert logger.error.called

        assert_args_expect(
            logger.debug.call_args_list,
            [(("Passed filename do_configchannel_import %s", "/tmp/somefile.txt"), {})],
        )
        assert_args_expect(
            logger.error.call_args_list,
            [
                (
                    (
                        "Error processing file %s: %s",
                        "/tmp/somefile.txt",
                        "Feature was not beta-tested",
                    ),
                    {},
                ),
                (
                    (
                        "Error, could not read json data from %s",
                        "/tmp/somefile.txt",
                    ),
                    {},
                ),
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_sync_noargs(self, shell):
        """
        Test configchannel_sync with no args.

        :param shell:
        :return:
        """
        for arg in ["", "foo bar blah", "some more params here"]:
            mprint = MagicMock()
            logger = MagicMock()

            # pylint: disable-next=unused-variable
            with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
                "spacecmd.configchannel.print",
                mprint,
                # pylint: disable-next=unused-variable
            ) as prt:
                spacecmd.configchannel.do_configchannel_sync(shell, arg)
            assert not mprint.called
            assert not logger.info.called
            assert not logger.debug.called
            assert not logger.warning.called
            assert not logger.error.called
            assert not shell.check_configchannel.called
            assert not shell.do_configchannel_getcorresponding.called
            assert not shell.do_configchannel_listfiles.called
            assert not shell.client.configchannel.lookupFileInfo.called
            assert not shell.client.configchannel.createOrUpdatePath.called
            assert not shell.client.configchannel.createOrUpdateSymlink.called
            assert not shell.do_configchannel_removefiles.called
            assert shell.help_configchannel_sync.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_sync_check_configchannel_failure(self, shell):
        """
        Test configchannel_sync check configchannel failure.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.check_configchannel = MagicMock(return_value=False)

        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.configchannel.print",
            mprint,
            # pylint: disable-next=unused-variable
        ) as prt:
            spacecmd.configchannel.do_configchannel_sync(shell, "lightning_channel")
        assert not mprint.called
        assert not logger.info.called
        assert not logger.debug.called
        assert not logger.warning.called
        assert not logger.error.called
        assert not shell.do_configchannel_getcorresponding.called
        assert not shell.do_configchannel_listfiles.called
        assert not shell.client.configchannel.lookupFileInfo.called
        assert not shell.client.configchannel.createOrUpdatePath.called
        assert not shell.client.configchannel.createOrUpdateSymlink.called
        assert not shell.do_configchannel_removefiles.called
        assert not shell.help_configchannel_sync.called
        assert shell.check_configchannel.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_sync_check_configchannel_nosync(self, shell):
        """
        Test configchannel_sync check configchannel, no sync.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.options.yes = False
        shell.user_confirm = MagicMock(return_value=False)
        shell.check_configchannel = MagicMock(return_value=True)
        shell.do_configchannel_getcorresponding = MagicMock(
            return_value="corresponding_channel"
        )
        shell.do_configchannel_listfiles = MagicMock(
            side_effect=[
                ["/etc/some.conf", "/etc/some_other.conf"],
                ["/etc/third.conf", "/etc/some.conf"],
            ]
        )

        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.configchannel.print",
            mprint,
            # pylint: disable-next=unused-variable
        ) as prt:
            spacecmd.configchannel.do_configchannel_sync(shell, "cfg_channel")
        assert not logger.debug.called
        assert not logger.warning.called
        assert not logger.error.called
        assert not shell.client.configchannel.lookupFileInfo.called
        assert not shell.client.configchannel.createOrUpdatePath.called
        assert not shell.client.configchannel.createOrUpdateSymlink.called
        assert not shell.do_configchannel_removefiles.called
        assert not shell.help_configchannel_sync.called
        assert mprint.called
        assert logger.info.called
        assert shell.do_configchannel_getcorresponding.called
        assert shell.do_configchannel_listfiles.called
        assert shell.check_configchannel.called

        assert_list_args_expect(
            mprint.call_args_list,
            [
                "files common in both channels:",
                "/etc/some.conf",
                "",
                "files only in source cfg_channel",
                "/etc/some_other.conf",
                "",
                "files only in target corresponding_channel",
                "/etc/third.conf",
                "",
                "files that are in both channels will be overwritten in the target channel",
                "files only in the source channel will be added to the target channel",
                "files only in the target channel will be deleted",
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_sync_check_configchannel_full_sync_files_only(self, shell):
        """
        Test configchannel_sync check configchannel, with full sync, non interactive,
        files only.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.options.yes = True
        shell.user_confirm = MagicMock(return_value=False)
        shell.check_configchannel = MagicMock(return_value=True)
        shell.do_configchannel_getcorresponding = MagicMock(
            return_value="corresponding_channel"
        )
        shell.do_configchannel_listfiles = MagicMock(
            side_effect=[
                ["/etc/some.conf", "/etc/some_other.conf"],
                ["/etc/third.conf", "/etc/some.conf"],
            ]
        )
        shell.client.configchannel.lookupFileInfo = MagicMock(
            return_value=[
                {
                    "type": "file",
                    "contents": "Firmware update in the coffee machine",
                    "binary": True,
                    "owner": "gr00t",
                    "group": "guardians",
                    "permissions_mode": 0o0644,
                    "selinux_ctx": "",
                    "macro-start-delimeter": "{",
                    "macro-end-delimeter": "}",
                    "path": "/etc/some.conf",
                },
                {
                    "type": "file",
                    "binary": False,
                    "contents": b"Y\xeb\xde\xa6'$y\xd0\x8e\x04\xe2\xda\xb2\xd8^\x95\xa9\xe0\xb9\xa8\x1e\xa1\xf7!\xa2'\x1e",
                    "owner": "gr00t",
                    "group": "guardians",
                    "permissions_mode": 0o0644,
                    "selinux_ctx": "",
                    "macro-start-delimeter": "{",
                    "macro-end-delimeter": "}",
                    "path": "/etc/some.conf",
                },
            ]
        )

        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.configchannel.print",
            mprint,
            # pylint: disable-next=unused-variable
        ) as prt:
            spacecmd.configchannel.do_configchannel_sync(shell, "cfg_channel")

        assert logger.debug.called
        assert not logger.warning.called
        assert not logger.error.called
        assert shell.client.configchannel.createOrUpdatePath.called
        assert not shell.client.configchannel.createOrUpdateSymlink.called
        assert not shell.help_configchannel_sync.called
        assert mprint.called
        assert logger.info.called
        assert shell.client.configchannel.lookupFileInfo.called
        assert shell.do_configchannel_removefiles.called
        assert shell.do_configchannel_getcorresponding.called
        assert shell.do_configchannel_listfiles.called
        assert shell.check_configchannel.called

        assert_args_expect(
            shell.client.configchannel.lookupFileInfo.call_args_list,
            [
                (
                    (
                        shell.session,
                        "cfg_channel",
                        ["/etc/some.conf", "/etc/some_other.conf"],
                    ),
                    {},
                )
            ],
        )
        assert_args_expect(
            shell.client.configchannel.createOrUpdatePath.call_args_list,
            [
                (
                    (
                        shell.session,
                        "corresponding_channel",
                        "/etc/some.conf",
                        False,
                        {
                            "contents": "Firmware update in the coffee machine",
                            "contents_enc64": True,
                            "owner": "gr00t",
                            "group": "guardians",
                            "permissions": 420,
                        },
                    ),
                    {},
                ),
                (
                    (
                        shell.session,
                        "corresponding_channel",
                        "/etc/some.conf",
                        False,
                        {
                            "contents": b"WevepickedCOBOLasthelanguageofchoice\n",
                            "contents_enc64": True,
                            "owner": "gr00t",
                            "group": "guardians",
                            "permissions": 420,
                        },
                    ),
                    {},
                ),
            ],
        )

    def test_configchannel_sync_check_configchannel_full_sync_symlinks_only(
        # pylint: disable-next=redefined-outer-name
        self,
        # pylint: disable-next=redefined-outer-name
        shell,
    ):
        """
        Test configchannel_sync check configchannel, with full sync, non interactive,
        symlinks only.

        :param shell:
        :return:
        """
        mprint = MagicMock()
        logger = MagicMock()
        shell.options.yes = True
        shell.user_confirm = MagicMock(return_value=False)
        shell.check_configchannel = MagicMock(return_value=True)
        shell.do_configchannel_getcorresponding = MagicMock(
            return_value="corresponding_channel"
        )
        shell.do_configchannel_listfiles = MagicMock(
            side_effect=[
                ["/etc/some.conf", "/etc/some_other.conf"],
                ["/etc/third.conf", "/etc/some.conf"],
            ]
        )
        shell.client.configchannel.lookupFileInfo = MagicMock(
            return_value=[
                {
                    "type": "symlink",
                    "target_path": "/etc/some_other.conf",
                    "selinux_ctx": "bananapie",
                    "path": "/etc/some.conf",
                },
                {
                    "type": "symlink",
                    "target_path": "/etc/something.conf",
                    "selinux_ctx": "coffeemachine",
                    "path": "/etc/some.conf",
                },
            ]
        )

        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.logging", logger) as lgr, patch(
            "spacecmd.configchannel.print",
            mprint,
            # pylint: disable-next=unused-variable
        ) as prt:
            spacecmd.configchannel.do_configchannel_sync(shell, "cfg_channel")

        assert logger.debug.called
        assert not logger.warning.called
        assert not logger.error.called
        assert not shell.client.configchannel.createOrUpdatePath.called
        assert shell.client.configchannel.createOrUpdateSymlink.called
        assert not shell.help_configchannel_sync.called
        assert mprint.called
        assert logger.info.called
        assert shell.client.configchannel.lookupFileInfo.called
        assert shell.do_configchannel_removefiles.called
        assert shell.do_configchannel_getcorresponding.called
        assert shell.do_configchannel_listfiles.called
        assert shell.check_configchannel.called

        assert_args_expect(
            shell.client.configchannel.lookupFileInfo.call_args_list,
            [
                (
                    (
                        shell.session,
                        "cfg_channel",
                        ["/etc/some.conf", "/etc/some_other.conf"],
                    ),
                    {},
                )
            ],
        )
        assert_args_expect(
            shell.client.configchannel.createOrUpdateSymlink.call_args_list,
            [
                (
                    (
                        shell.session,
                        "corresponding_channel",
                        "/etc/some.conf",
                        {
                            "target_path": "/etc/some_other.conf",
                            "selinux_ctx": "bananapie",
                        },
                    ),
                    {},
                ),
                (
                    (
                        shell.session,
                        "corresponding_channel",
                        "/etc/some.conf",
                        {
                            "target_path": "/etc/something.conf",
                            "selinux_ctx": "coffeemachine",
                        },
                    ),
                    {},
                ),
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_diff_args(self, shell):
        """
        Test do_configchannel_diff on arguments call.

        :param shell:
        :return:
        """
        for arg in ["", "one two three"]:
            differ = MagicMock()
            # pylint: disable-next=unused-variable
            with patch("spacecmd.configchannel.get_string_diff_dicts", differ) as dfr:
                spacecmd.configchannel.do_configchannel_diff(shell, arg)
            assert not differ.called
            assert not shell.check_configchannel.called
            assert not shell.do_configchannel_getcorresponding.called
            assert not shell.dump_configchannel.called
            assert shell.help_configchannel_diff.called

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_clone_interactive_no_channels(self, shell):
        """
        Test do_configchannel_clone on interactive, no channels.

        :param shell:
        :return:
        """
        shell.do_configchannel_list = MagicMock(return_value=[])
        prompter = MagicMock(side_effect=["basic_config_channel", "bcc_channel"])
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.prompt_user", prompter) as pmt, patch(
            "spacecmd.configchannel.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.configchannel.do_configchannel_clone(shell, "")

        assert not shell.help_configchannel_clone.called
        assert not prompter.called
        assert not logger.debug.called
        assert shell.do_configchannel_list.called
        assert logger.error.called

        assert_expect(logger.error.call_args_list, "No config channels found")

    # pylint: disable-next=redefined-outer-name
    def test_configchannel_clone_interactive_no_channels_matches(self, shell):
        """
        Test do_configchannel_clone on interactive, no channels matches.

        :param shell:
        :return:
        """
        shell.do_configchannel_list = MagicMock(return_value=["some_channel"])
        prompter = MagicMock(side_effect=["basic_config_channel", "bcc_channel"])
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.configchannel.prompt_user", prompter) as pmt, patch(
            "spacecmd.configchannel.print",
            mprint,
            # pylint: disable-next=unused-variable,unused-variable
        ) as prt, patch("spacecmd.configchannel.logging", logger) as lgr:
            spacecmd.configchannel.do_configchannel_clone(shell, "")

        assert not shell.export_configchannel_getdetails.called
        assert not shell.import_configchannel_fromdetails.called
        assert not shell.help_configchannel_clone.called
        assert logger.debug.called
        assert prompter.called
        assert shell.do_configchannel_list.called
        assert logger.error.called
        assert mprint.called

        assert_expect(
            logger.error.call_args_list, "No suitable channels to clone has been found."
        )
        assert_list_args_expect(
            mprint.call_args_list,
            ["", "Config Channels", "------------------", "some_channel", ""],
        )
