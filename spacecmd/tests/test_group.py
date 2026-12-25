# SPDX-FileCopyrightText: Red Hat, Inc.
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-3.0-or-later

# coding: utf-8
"""
Test suite for group module of spacecmd
"""

import datetime
import os
from unittest.mock import MagicMock, patch, mock_open, call, ANY

# pylint: disable-next=unused-import
from helpers import shell, assert_expect, assert_list_args_expect, assert_args_expect
import spacecmd.group
import spacecmd.shell
from xmlrpc import client as xmlrpclib


class TestSCGroup:
    """
    Test suite for "group" module.
    """

    # pylint: disable-next=redefined-outer-name
    def test_group_addsystems_noargs(self, shell):
        """
        Test do_group_addsystems without arguments.

        :param shell:
        :return:
        """

        shell.help_group_addsystems = MagicMock()
        shell.get_system_id = MagicMock()
        shell.expand_systems = MagicMock()
        shell.client.systemgroup.addOrRemoveSystems = MagicMock()
        shell.ssm.keys = MagicMock()
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_addsystems(shell, "")

        assert not shell.get_system_id.called
        assert not shell.ssm.keys.called
        assert not shell.client.systemgroup.addOrRemoveSystems.called
        assert not shell.expand_systems.called
        assert not mprint.called
        assert not logger.error.called
        assert shell.help_group_addsystems.called

    # pylint: disable-next=redefined-outer-name
    def test_group_addsystems_ssm_no_systems(self, shell):
        """
        Test do_group_addsystems with SSM argument, without systems.

        :param shell:
        :return:
        """
        shell.help_group_addsystems = MagicMock()
        shell.get_system_id = MagicMock()
        shell.expand_systems = MagicMock()
        shell.client.systemgroup.addOrRemoveSystems = MagicMock()
        shell.ssm.keys = MagicMock(return_value=[])
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_addsystems(shell, "groupname ssm")

        assert not shell.get_system_id.called
        assert not shell.expand_systems.called
        assert not shell.client.systemgroup.addOrRemoveSystems.called
        assert not mprint.called
        assert not logger.error.called
        assert not shell.help_group_addsystems.called
        assert shell.ssm.keys.called

    # pylint: disable-next=redefined-outer-name
    def test_group_addsystems_expand_no_systems(self, shell):
        """
        Test do_group_addsystems with API call to find systems, without success getting one.

        :param shell:
        :return:
        """
        shell.help_group_addsystems = MagicMock()
        shell.get_system_id = MagicMock()
        shell.expand_systems = MagicMock(return_value=[])
        shell.client.systemgroup.addOrRemoveSystems = MagicMock()
        shell.ssm.keys = MagicMock()
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_addsystems(shell, "groupname something*")

        assert not shell.get_system_id.called
        assert not shell.client.systemgroup.addOrRemoveSystems.called
        assert not mprint.called
        assert not logger.error.called
        assert not shell.help_group_addsystems.called
        assert not shell.ssm.keys.called
        assert shell.expand_systems.called

    # pylint: disable-next=redefined-outer-name
    def test_group_addsystems(self, shell):
        """
        Test do_group_addsystems with API call to find systems.

        :param shell:
        :return:
        """
        shell.help_group_addsystems = MagicMock()
        shell.get_system_id = MagicMock(side_effect=["1000010000", "1000010001"])
        shell.expand_systems = MagicMock(return_value=["one", "two"])
        shell.client.systemgroup.addOrRemoveSystems = MagicMock()
        shell.ssm.keys = MagicMock()
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_addsystems(shell, "groupname something*")

        assert not mprint.called
        assert not logger.error.called
        assert not shell.help_group_addsystems.called
        assert not shell.ssm.keys.called
        assert shell.get_system_id.called
        assert shell.client.systemgroup.addOrRemoveSystems.called
        assert shell.expand_systems.called

        assert_args_expect(
            shell.client.systemgroup.addOrRemoveSystems.call_args_list,
            [((shell.session, "groupname", ["1000010000", "1000010001"], True), {})],
        )

    # pylint: disable-next=redefined-outer-name
    def test_group_removesystems_noargs(self, shell):
        """
        Test do_group_removesystems without arguments.

        :param shell:
        :return:
        """

        shell.help_group_removesystems = MagicMock()
        shell.get_system_id = MagicMock()
        shell.expand_systems = MagicMock()
        shell.client.systemgroup.addOrRemoveSystems = MagicMock()
        shell.ssm.keys = MagicMock()
        shell.user_confirm = MagicMock()
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_removesystems(shell, "")

        assert not shell.get_system_id.called
        assert not shell.ssm.keys.called
        assert not shell.client.systemgroup.addOrRemoveSystems.called
        assert not shell.expand_systems.called
        assert not shell.user_confirm.called
        assert not mprint.called
        assert not logger.error.called
        assert shell.help_group_removesystems.called

    # pylint: disable-next=redefined-outer-name
    def test_group_removesystems_ssm_nosys(self, shell):
        """
        Test do_group_removesystems with SSM and without found systems.

        :param shell:
        :return:
        """

        shell.help_group_removesystems = MagicMock()
        shell.get_system_id = MagicMock()
        shell.expand_systems = MagicMock()
        shell.client.systemgroup.addOrRemoveSystems = MagicMock()
        shell.ssm.keys = MagicMock(return_value=[])
        shell.user_confirm = MagicMock()
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_removesystems(shell, "somegroup ssm")

        assert not shell.get_system_id.called
        assert not shell.client.systemgroup.addOrRemoveSystems.called
        assert not shell.expand_systems.called
        assert not shell.user_confirm.called
        assert not logger.error.called
        assert not shell.help_group_removesystems.called
        assert mprint.called
        assert shell.ssm.keys.called

        assert_expect(mprint.call_args_list, "No systems found")

    # pylint: disable-next=redefined-outer-name
    def test_group_removesystems_nossm_nosys(self, shell):
        """
        Test do_group_removesystems with filters and without found systems.

        :param shell:
        :return:
        """

        shell.help_group_removesystems = MagicMock()
        shell.get_system_id = MagicMock(side_effect=["1000010000", "1000010001"])
        shell.expand_systems = MagicMock(return_value=[])
        shell.client.systemgroup.addOrRemoveSystems = MagicMock()
        shell.ssm.keys = MagicMock()
        shell.user_confirm = MagicMock()
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_removesystems(shell, "somegroup somesystem")

        assert not shell.get_system_id.called
        assert not shell.client.systemgroup.addOrRemoveSystems.called
        assert not shell.user_confirm.called
        assert not logger.error.called
        assert not shell.help_group_removesystems.called
        assert not shell.ssm.keys.called
        assert mprint.called
        assert shell.expand_systems.called

        assert_expect(mprint.call_args_list, "No systems found")

    # pylint: disable-next=redefined-outer-name
    def test_group_removesystems_nossm_sys(self, shell):
        """
        Test do_group_removesystems with filters and found systems.

        :param shell:
        :return:
        """

        shell.help_group_removesystems = MagicMock()
        shell.get_system_id = MagicMock(side_effect=["1000010000", "1000010001"])
        shell.expand_systems = MagicMock(return_value=["one", "two"])
        shell.client.systemgroup.addOrRemoveSystems = MagicMock()
        shell.ssm.keys = MagicMock()
        shell.user_confirm = MagicMock(return_value=True)
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_removesystems(shell, "somegroup somesystem")

        assert not logger.error.called
        assert not shell.help_group_removesystems.called
        assert not shell.ssm.keys.called
        assert shell.get_system_id.called
        assert shell.user_confirm.called
        assert mprint.called
        assert shell.expand_systems.called
        assert shell.client.systemgroup.addOrRemoveSystems.called

        assert_args_expect(
            shell.client.systemgroup.addOrRemoveSystems.call_args_list,
            [((shell.session, "somegroup", ["1000010000", "1000010001"], False), {})],
        )
        assert_list_args_expect(
            mprint.call_args_list, ["Systems", "-------", "one\ntwo"]
        )

    # pylint: disable-next=redefined-outer-name
    def test_group_create_noarg(self, shell):
        """
        Test do_group_create without no arguments (fall-back to the interactive mode).

        :param shell:
        :return:
        """
        msg = "Great group for nothing"
        shell.client.systemgroup.create = MagicMock()
        prompter = MagicMock(side_effect=["Jeff", msg])

        with patch("spacecmd.group.prompt_user", prompter):
            spacecmd.group.do_group_create(shell, "")

        assert prompter.called
        assert shell.client.systemgroup.create.called

        assert_args_expect(
            shell.client.systemgroup.create.call_args_list,
            [((shell.session, "Jeff", msg), {})],
        )

    # pylint: disable-next=redefined-outer-name
    def test_group_create_name_only(self, shell):
        """
        Test do_group_create with name argument (half-fall back to interactive).

        :param shell:
        :return:
        """
        msg = "Great group for nothing"
        shell.client.systemgroup.create = MagicMock()
        prompter = MagicMock(return_value=msg)

        with patch("spacecmd.group.prompt_user", prompter):
            spacecmd.group.do_group_create(shell, "Jeff")

        assert prompter.called
        assert shell.client.systemgroup.create.called

        assert_args_expect(
            shell.client.systemgroup.create.call_args_list,
            [((shell.session, "Jeff", msg), {})],
        )

    # pylint: disable-next=redefined-outer-name
    def test_group_create_descr_only(self, shell):
        """
        Test do_group_create with all arguments.

        :param shell:
        :return:
        """
        msg = "Great group for nothing"
        shell.client.systemgroup.create = MagicMock()
        prompter = MagicMock(return_value=msg)

        with patch("spacecmd.group.prompt_user", prompter):
            # pylint: disable-next=consider-using-f-string
            spacecmd.group.do_group_create(shell, "Jeff {}".format(msg))

        assert not prompter.called
        assert shell.client.systemgroup.create.called

        assert_args_expect(
            shell.client.systemgroup.create.call_args_list,
            [((shell.session, "Jeff", msg), {})],
        )

    # pylint: disable-next=redefined-outer-name
    def test_group_delete_noarg(self, shell):
        """
        Test do_group_delete without no arguments

        :param shell:
        :return:
        """
        shell.client.systemgroup.delete = MagicMock()
        shell.user_confirm = MagicMock(return_value=False)
        shell.help_group_delete = MagicMock()

        spacecmd.group.do_group_delete(shell, "")

        assert not shell.client.systemgroup.delete.called
        assert not shell.user_confirm.called
        assert shell.help_group_delete.called

    # pylint: disable-next=redefined-outer-name
    def test_group_delete_no_confirm(self, shell):
        """
        Test do_group_delete no confirmation

        :param shell:
        :return:
        """
        shell.client.systemgroup.delete = MagicMock()
        shell.user_confirm = MagicMock(return_value=False)
        shell.help_group_delete = MagicMock()

        spacecmd.group.do_group_delete(shell, "groupone grouptwo groupthree")

        assert not shell.client.systemgroup.delete.called
        assert not shell.help_group_delete.called
        assert shell.user_confirm.called

    # pylint: disable-next=redefined-outer-name
    def test_group_delete(self, shell):
        """
        Test do_group_delete with confirmation

        :param shell:
        :return:
        """
        shell.client.systemgroup.delete = MagicMock()
        shell.user_confirm = MagicMock(return_value=True)
        shell.help_group_delete = MagicMock()

        spacecmd.group.do_group_delete(shell, "groupone grouptwo groupthree")

        assert not shell.help_group_delete.called
        assert shell.client.systemgroup.delete.called
        assert shell.user_confirm.called

        groups = [
            [((shell.session, "groupone"), {})],
            [((shell.session, "grouptwo"), {})],
            [((shell.session, "groupthree"), {})],
        ]
        # pylint: disable-next=redefined-outer-name
        for call in shell.client.systemgroup.delete.call_args_list:
            assert_args_expect([call], next(iter(groups)))
            groups.pop(0)
        assert not groups

    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=True))
    @patch("spacecmd.group.os.makedirs", MagicMock())
    # pylint: disable-next=redefined-outer-name
    def test_group_backup_noarg(self, shell):
        """
        Test do_group_backup without no arguments

        :param shell:
        :return:
        """
        shell.help_group_backup = MagicMock()
        shell.do_group_list = MagicMock()
        shell.client.systemgroup.getDetails = MagicMock()
        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_backup(shell, "")

        assert not shell.do_group_list.called
        assert not shell.client.systemgroup.getDetails.called
        assert not mprint.called
        assert not logger.called
        assert shell.help_group_backup.called

    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=True))
    @patch("spacecmd.group.os.makedirs", MagicMock())
    # pylint: disable-next=redefined-outer-name
    def test_group_backup_all_group_list(self, shell):
        """
        Test do_group_backup with all groups lookup

        :param shell:
        :return:
        """

        def exp_user(path):
            """
            Fake expand user

            :param path:
            :return:
            """
            return os.path.join("/opt/spacecmd", path.replace("~", "").strip("/"))

        shell.help_group_backup = MagicMock()
        shell.do_group_list = MagicMock(return_value=["group-a", "group-b"])
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {"description": "Group A description", "id": 1},
                {"description": "Group B description", "id": 1},
            ]
        )
        shell.client.formula.getFormulasByGroupId = MagicMock(side_effect=[[], ["pxe"]])
        shell.client.formula.getGroupFormulaData = MagicMock(
            return_value={
                "pxe": {
                    "default_kernel_parameters": "panic=60 ramdisk_size=710000 ramdisk_blocksize=4096 vga=0x317 splash=silent kiwidebug=0",
                    "initrd_name": "initrd",
                    "kernel_name": "linux",
                    "pxe_root_directory": "/srv/saltboot",
                }
            }
        )
        mprint = MagicMock()
        logger = MagicMock()
        dumper = MagicMock()

        # pylint: disable-next=invalid-name
        _datetime = MagicMock()
        _datetime.now = MagicMock(return_value=datetime.datetime(2019, 1, 1))

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.os.path.expanduser", exp_user) as exu, patch(
            "spacecmd.group.json_dump_to_file",
            dumper,
            # pylint: disable-next=unused-variable
        ) as opr, patch(
            "spacecmd.group.datetime",
            _datetime,
            # pylint: disable-next=unused-variable
        ) as dtm:
            spacecmd.group.do_group_backup(shell, "ALL")

        assert not logger.called
        assert not shell.help_group_backup.called
        assert shell.do_group_list.called
        assert shell.client.systemgroup.getDetails.called
        assert mprint.called
        assert dumper.called

        assert_list_args_expect(
            mprint.call_args_list,
            [
                "Backup Group: group-a",
                "Output File: /opt/spacecmd/spacecmd-backup/group/2019-01-01/group-a",
                "Backup Group: group-b",
                "Output File: /opt/spacecmd/spacecmd-backup/group/2019-01-01/group-b",
            ],
        )
        calls = [
            call(
                {"description": "Group A description", "formulas": {}},
                "/opt/spacecmd/spacecmd-backup/group/2019-01-01/group-a",
            ),
            call(
                {
                    "description": "Group B description",
                    "formulas": {
                        "pxe": {
                            "pxe": {
                                "default_kernel_parameters": "panic=60 ramdisk_size=710000 ramdisk_blocksize=4096 vga=0x317 splash=silent kiwidebug=0",
                                "initrd_name": "initrd",
                                "kernel_name": "linux",
                                "pxe_root_directory": "/srv/saltboot",
                            }
                        }
                    },
                },
                "/opt/spacecmd/spacecmd-backup/group/2019-01-01/group-b",
            ),
        ]
        dumper.assert_has_calls(calls)

    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=False))
    @patch("spacecmd.group.os.makedirs", MagicMock(side_effect=OSError))
    # pylint: disable-next=redefined-outer-name
    def test_group_backup_all_group_list_makedirs_failure_handling(self, shell):
        """
        Test do_group_backup with all groups lookup, making directories failure handling.

        :param shell:
        :return:
        """

        def exp_user(path):
            """
            Fake expand user

            :param path:
            :return:
            """
            return os.path.join("/opt/spacecmd", path.replace("~", "").strip("/"))

        shell.help_group_backup = MagicMock()
        shell.do_group_list = MagicMock(return_value=["group-a", "group-b"])
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {"description": "Group A description"},
                {"description": "Group B description"},
            ]
        )
        mprint = MagicMock()
        logger = MagicMock()
        opener = MagicMock()
        # pylint: disable-next=invalid-name
        _open = MagicMock(return_value=opener)

        # pylint: disable-next=invalid-name
        _datetime = MagicMock()
        _datetime.now = MagicMock(return_value=datetime.datetime(2019, 1, 1))

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.os.path.expanduser", exp_user) as exu, patch(
            "spacecmd.group.open",
            _open,
            # pylint: disable-next=unused-variable
        ) as opr, patch(
            "spacecmd.group.datetime",
            _datetime,
            # pylint: disable-next=unused-variable
        ) as dtm:
            spacecmd.group.do_group_backup(shell, "ALL")

        assert not shell.help_group_backup.called
        assert not shell.client.systemgroup.getDetails.called
        assert not mprint.called
        assert not opener.write.called
        assert not opener.close.called
        assert logger.error.called
        assert shell.do_group_list.called

        assert_args_expect(
            logger.error.call_args_list,
            [
                (
                    (
                        "Could not create output directory: %s",
                        "/opt/spacecmd/spacecmd-backup/group/2019-01-01",
                    ),
                    {},
                )
            ],
        )

    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=False))
    @patch("spacecmd.group.os.makedirs", MagicMock(side_effect=OSError))
    # pylint: disable-next=redefined-outer-name
    def test_group_backup_all_group_list_custom_destination(self, shell):
        """
        Test do_group_backup with all groups lookup, custom destination, handling error.

        :param shell:
        :return:
        """

        def exp_user(path):
            """
            Fake expand user

            :param path:
            :return:
            """
            return os.path.join("/opt/spacecmd", path.replace("~", "").strip("/"))

        shell.help_group_backup = MagicMock()
        shell.do_group_list = MagicMock(return_value=["group-a", "group-b"])
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {"description": "Group A description", "id": 1},
                {"description": "Group B description", "id": 1},
            ]
        )
        mprint = MagicMock()
        logger = MagicMock()
        opener = MagicMock()
        # pylint: disable-next=invalid-name
        _open = MagicMock(return_value=opener)

        # pylint: disable-next=invalid-name
        _datetime = MagicMock()
        _datetime.now = MagicMock(return_value=datetime.datetime(2019, 1, 1, 15, 0, 0))

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.os.path.expanduser", exp_user) as exu, patch(
            "spacecmd.group.open",
            _open,
            # pylint: disable-next=unused-variable
        ) as opr, patch(
            "spacecmd.group.datetime",
            _datetime,
            # pylint: disable-next=unused-variable
        ) as dtm:
            spacecmd.group.do_group_backup(shell, "ALL /dev/null/%Y-%m-%T")

        assert not shell.help_group_backup.called
        assert not shell.client.systemgroup.getDetails.called
        assert not mprint.called
        assert not opener.write.called
        assert not opener.close.called
        assert logger.error.called
        assert shell.do_group_list.called

        assert_args_expect(
            logger.error.call_args_list,
            [
                (
                    (
                        "Could not create output directory: %s",
                        "/opt/spacecmd/dev/null/2019-01-15:00:00",
                    ),
                    {},
                )
            ],
        )

    @patch("spacecmd.group.os.path.abspath", MagicMock(return_value="/opt/backup"))
    @patch("spacecmd.group.os.listdir", MagicMock(return_value=[]))
    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=False))
    # pylint: disable-next=redefined-outer-name
    def test_group_restore_noargs(self, shell):
        """
        test do_group_restore with no arguments.

        :param shell:
        :return:
        """
        shell.help_group_restore = MagicMock()
        shell.do_group_list = MagicMock()
        shell.client.systemgroup.getDetails = MagicMock()
        shell.client.systemgroup.update = MagicMock()
        shell.client.systemgroup.create = MagicMock()
        logger = MagicMock()
        mprint = MagicMock()

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_restore(shell, "")

        assert not shell.do_group_list.called
        assert not shell.client.systemgroup.getDetails.called
        assert not shell.client.systemgroup.update.called
        assert not shell.client.systemgroup.create.called
        assert not logger.debug.called
        assert not logger.error.called
        assert not logger.info.called
        assert not mprint.called
        assert shell.help_group_restore.called

    @patch("spacecmd.group.os.listdir", MagicMock(return_value=[]))
    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=False))
    @patch("spacecmd.group.os.path.exists", MagicMock(return_value=False))
    # pylint: disable-next=redefined-outer-name
    def test_group_restore_catch_not_existing_path(self, shell):
        """
        test do_group_restore catch path that does not exists

        :param shell:
        :return:
        """

        def _abspath(path):
            """
            Fake os.path.abspath that expands to /tmp/test

            :param path:
            :return:
            """
            return os.path.join("/tmp/test", path.strip("/"))

        shell.help_group_restore = MagicMock()
        shell.do_group_list = MagicMock()
        shell.client.systemgroup.getDetails = MagicMock()
        shell.client.systemgroup.update = MagicMock()
        shell.client.systemgroup.create = MagicMock()
        logger = MagicMock()
        mprint = MagicMock()

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.os.path.abspath", _abspath) as abp:
            spacecmd.group.do_group_restore(shell, "ALL")

        assert not shell.do_group_list.called
        assert not shell.client.systemgroup.getDetails.called
        assert not shell.client.systemgroup.update.called
        assert not shell.client.systemgroup.create.called
        assert not logger.info.called
        assert not mprint.called
        assert not shell.help_group_restore.called
        assert logger.debug.called
        assert logger.error.called

        assert_expect(logger.debug.call_args_list, "Input Directory: /tmp/test/ALL")
        assert_expect(
            logger.error.call_args_list,
            "Restore dir /tmp/test/ALL does not exits or is not a directory",
        )

    @patch("spacecmd.group.os.listdir", MagicMock(return_value=[]))
    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.exists", MagicMock(return_value=True))
    # pylint: disable-next=redefined-outer-name
    def test_group_restore_catch_empty_directory(self, shell):
        """
        test do_group_restore catch empty directory.

        :param shell:
        :return:
        """

        def _abspath(path):
            """
            Fake os.path.abspath that expands to /tmp/test

            :param path:
            :return:
            """
            return os.path.join("/tmp/test", path.strip("/"))

        shell.help_group_restore = MagicMock()
        shell.do_group_list = MagicMock()
        shell.client.systemgroup.getDetails = MagicMock()
        shell.client.systemgroup.update = MagicMock()
        shell.client.systemgroup.create = MagicMock()
        logger = MagicMock()
        mprint = MagicMock()

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.os.path.abspath", _abspath) as abp:
            spacecmd.group.do_group_restore(shell, "ALL")

        assert not shell.do_group_list.called
        assert not shell.client.systemgroup.getDetails.called
        assert not shell.client.systemgroup.update.called
        assert not shell.client.systemgroup.create.called
        assert not logger.info.called
        assert not mprint.called
        assert not shell.help_group_restore.called
        assert logger.debug.called
        assert logger.error.called

        assert_expect(logger.debug.call_args_list, "Input Directory: /tmp/test/ALL")
        assert_expect(
            logger.error.call_args_list,
            "Restore dir /tmp/test/ALL has no restore items",
        )

    @patch("spacecmd.group.os.listdir", MagicMock(return_value=["group-a"]))
    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.isfile", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.exists", MagicMock(return_value=True))
    # pylint: disable-next=redefined-outer-name
    def test_group_restore_catch_missing_groups(self, shell):
        """
        test do_group_restore catch missing groups

        :param shell:
        :return:
        """

        def _abspath(path):
            """
            Fake os.path.abspath that expands to /tmp/test

            :param path:
            :return:
            """
            return os.path.join("/tmp/test", path.strip("/"))

        shell.help_group_restore = MagicMock()
        shell.do_group_list = MagicMock()
        shell.client.systemgroup.getDetails = MagicMock()
        shell.client.systemgroup.update = MagicMock()
        shell.client.systemgroup.create = MagicMock()
        logger = MagicMock()
        mprint = MagicMock()
        opener = MagicMock()
        # pylint: disable-next=invalid-name
        _open = MagicMock(return_value=opener)

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.open", _open) as opn, patch(
            "spacecmd.group.os.path.abspath",
            _abspath,
            # pylint: disable-next=unused-variable
        ) as abp:
            spacecmd.group.do_group_restore(shell, "/opt/backup group-a group-b")

        assert not shell.do_group_list.called
        assert not shell.client.systemgroup.getDetails.called
        assert not shell.client.systemgroup.update.called
        assert not shell.client.systemgroup.create.called
        assert not logger.info.called
        assert not mprint.called
        assert not shell.help_group_restore.called
        assert logger.debug.called
        assert logger.error.called

        assert_args_expect(
            logger.error.call_args_list,
            [
                (("Group group-b was not found in backup",), {}),
                (("Found %s missing groups, terminating", 1), {}),
            ],
        )

    @patch("spacecmd.group.os.listdir", MagicMock(return_value=["group-a"]))
    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.isfile", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.exists", MagicMock(return_value=True))
    # pylint: disable-next=redefined-outer-name
    def test_group_restore_catch_indempotent_recovery(self, shell):
        """
        Test do_group_restore indempotent recovery

        :param shell:
        :return:
        """

        def _abspath(path):
            """
            Fake os.path.abspath that expands to /tmp/test

            :param path:
            :return:
            """
            return os.path.join("/tmp/test", path.strip("/"))

        shell.help_group_restore = MagicMock()
        shell.do_group_list = MagicMock(return_value=["group-a", "group-b"])
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {"description": "Description of Group A", "id": 1},
                {"description": "Description of Group B", "id": 1},
            ]
        )
        shell.client.formula.getFormulasByGroupId = MagicMock(side_effect=[["pxe"], []])
        shell.client.formula.getGroupFormulaData = MagicMock(
            side_effect=[
                {
                    "pxe": {
                        "default_kernel_parameters": "panic=60 ramdisk_size=710000 ramdisk_blocksize=4096 vga=0x317 splash=silent kiwidebug=0",
                        "initrd_name": "initrd",
                        "kernel_name": "linux",
                        "pxe_root_directory": "/srv/saltboot",
                    }
                }
            ]
        )
        shell.client.systemgroup.update = MagicMock()
        shell.client.systemgroup.create = MagicMock()
        logger = MagicMock()
        mprint = MagicMock()
        json = MagicMock(
            return_value={
                "description": "Description of Group A",
                "formulas": {
                    "pxe": {
                        "pxe": {
                            "default_kernel_parameters": "panic=60 ramdisk_size=710000 ramdisk_blocksize=4096 vga=0x317 splash=silent kiwidebug=0",
                            "initrd_name": "initrd",
                            "kernel_name": "linux",
                            "pxe_root_directory": "/srv/saltboot",
                        }
                    }
                },
            }
        )

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.json_read_from_file", json) as opr, patch(
            "spacecmd.group.os.path.abspath",
            _abspath,
            # pylint: disable-next=unused-variable
        ) as abp:
            spacecmd.group.do_group_restore(shell, "/opt/backup group-a")

        assert not shell.client.systemgroup.update.called
        assert not shell.client.systemgroup.create.called
        assert not logger.info.called
        assert not shell.help_group_restore.called
        assert not mprint.called
        assert logger.error.called
        assert shell.do_group_list.called
        assert shell.client.systemgroup.getDetails.called
        assert logger.debug.called

        json.assert_called_once()

        assert_expect(logger.error.call_args_list, "Group group-a already restored")

    @patch("spacecmd.group.os.listdir", MagicMock(return_value=["group-a"]))
    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.isfile", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.exists", MagicMock(return_value=True))
    # pylint: disable-next=redefined-outer-name
    def test_group_restore_catch_existing_group_description_changed(self, shell):
        """
        Test do_group_restore indempotent recovery

        :param shell:
        :return:
        """

        def _abspath(path):
            """
            Fake os.path.abspath that expands to /tmp/test

            :param path:
            :return:
            """
            return os.path.join("/tmp/test", path.strip("/"))

        shell.help_group_restore = MagicMock()
        shell.do_group_list = MagicMock(return_value=["group-a", "group-b"])
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {"description": "Description of Group A", "id": 1},
                {"description": "Description of Group B", "id": 1},
            ]
        )
        shell.client.formula.getFormulasByGroupId = MagicMock(side_effect=[[], []])
        shell.client.systemgroup.update = MagicMock()
        shell.client.systemgroup.create = MagicMock()
        logger = MagicMock()
        mprint = MagicMock()
        json = MagicMock(
            return_value={"description": "Group A description", "formulas": {}}
        )

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.json_read_from_file", json) as opr, patch(
            "spacecmd.group.os.path.abspath",
            _abspath,
            # pylint: disable-next=unused-variable
        ) as abp:
            spacecmd.group.do_group_restore(shell, "/opt/backup group-a")

        assert not shell.client.systemgroup.create.called
        assert not shell.help_group_restore.called
        assert not mprint.called
        assert not logger.error.called
        assert shell.client.systemgroup.update.called
        assert logger.info.called
        assert shell.do_group_list.called
        assert shell.client.systemgroup.getDetails.called
        assert logger.debug.called

        json.assert_called_once()

        assert_expect(logger.info.call_args_list, "Updating data for group: group-a")

    @patch("spacecmd.group.os.listdir", MagicMock(return_value=["group-a", "group-b"]))
    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.isfile", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.exists", MagicMock(return_value=True))
    # pylint: disable-next=redefined-outer-name
    def test_group_restore_named_group_only(self, shell):
        """
        Test do_group_restore restores only the groups given by name.

        :param shell:
        :return:
        """

        def _abspath(path):
            """
            Fake os.path.abspath that expands to /tmp/test

            :param path:
            :return:
            """
            return os.path.join("/tmp/test", path.strip("/"))

        shell.help_group_restore = MagicMock()
        shell.do_group_list = MagicMock(return_value=["group-a", "group-b"])
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {"description": "Description of Group A", "id": 1},
                {"description": "Description of Group B", "id": 1},
            ]
        )
        shell.client.formula.getFormulasByGroupId = MagicMock(side_effect=[[], []])
        shell.client.systemgroup.update = MagicMock()
        shell.client.systemgroup.create = MagicMock()
        logger = MagicMock()
        mprint = MagicMock()
        json = MagicMock(
            return_value={"description": "Group A description", "formulas": {}}
        )

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.json_read_from_file", json) as opr, patch(
            "spacecmd.group.os.path.abspath",
            _abspath,
            # pylint: disable-next=unused-variable
        ) as abp:
            spacecmd.group.do_group_restore(shell, "/opt/backup group-a")

        assert not shell.client.systemgroup.create.called
        assert not shell.help_group_restore.called
        assert not mprint.called
        assert not logger.error.called
        shell.client.systemgroup.update.assert_called_once_with(
            ANY, "group-a", "Group A description"
        )
        assert logger.info.called
        assert shell.do_group_list.called
        assert shell.client.systemgroup.getDetails.called
        assert logger.debug.called

        json.assert_called_once()

        assert_expect(logger.info.call_args_list, "Updating data for group: group-a")

    @patch("spacecmd.group.os.listdir", MagicMock(return_value=["group-a", "group-b"]))
    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.isfile", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.exists", MagicMock(return_value=True))
    # pylint: disable-next=redefined-outer-name
    def test_group_restore_all_groups(self, shell):
        """
        Test do_group_restore with ALL restores every group in the backup.

        :param shell:
        :return:
        """

        def _abspath(path):
            """
            Fake os.path.abspath that expands to /tmp/test

            :param path:
            :return:
            """
            return os.path.join("/tmp/test", path.strip("/"))

        shell.help_group_restore = MagicMock()
        shell.do_group_list = MagicMock(return_value=["group-a", "group-b"])
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {"description": "Description of Group A", "id": 1},
                {"description": "Description of Group B", "id": 1},
            ]
        )
        shell.client.formula.getFormulasByGroupId = MagicMock(side_effect=[[], []])
        shell.client.systemgroup.update = MagicMock()
        shell.client.systemgroup.create = MagicMock()
        logger = MagicMock()
        mprint = MagicMock()
        json = MagicMock(
            side_effect=[
                {"description": "Group A description", "formulas": {}},
                {"description": "Group B description", "formulas": {}},
            ]
        )

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.json_read_from_file", json) as opr, patch(
            "spacecmd.group.os.path.abspath",
            _abspath,
            # pylint: disable-next=unused-variable
        ) as abp:
            spacecmd.group.do_group_restore(shell, "/opt/backup ALL")

        assert not shell.client.systemgroup.create.called
        assert not shell.help_group_restore.called
        assert not mprint.called
        assert not logger.error.called
        assert shell.client.systemgroup.update.call_args_list == [
            call(ANY, "group-a", "Group A description"),
            call(ANY, "group-b", "Group B description"),
        ]
        assert logger.info.called
        assert shell.do_group_list.called
        assert shell.client.systemgroup.getDetails.called
        assert logger.debug.called

        assert json.call_count == 2

        assert_expect(
            logger.info.call_args_list,
            "Updating data for group: group-a",
            "Updating data for group: group-b",
        )

    @patch("spacecmd.group.os.listdir", MagicMock(return_value=["group-a"]))
    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.isfile", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.exists", MagicMock(return_value=True))
    # pylint: disable-next=redefined-outer-name
    def test_group_restore_catch_existing_formulas_changed(self, shell):
        """
        Test do_group_restore indempotent recovery

        :param shell:
        :return:
        """

        def _abspath(path):
            """
            Fake os.path.abspath that expands to /tmp/test

            :param path:
            :return:
            """
            return os.path.join("/tmp/test", path.strip("/"))

        shell.help_group_restore = MagicMock()
        shell.do_group_list = MagicMock(return_value=["group-a", "group-b"])
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {"description": "Description of Group A", "id": 1},
                {"description": "Description of Group B", "id": 1},
            ]
        )
        shell.client.formula.getFormulasByGroupId = MagicMock(side_effect=[["pxe"], []])
        shell.client.formula.getGroupFormulaData = MagicMock(
            side_effect=[
                {
                    "pxe": {
                        "default_kernel_parameters": "panic=60 ramdisk_size=710000 ramdisk_blocksize=4096 vga=0x317 splash=silent kiwidebug=0",
                        "initrd_name": "initrd",
                        "kernel_name": "linux",
                        "pxe_root_directory": "/srv/saltboot",
                    }
                }
            ]
        )
        shell.client.systemgroup.update = MagicMock()
        shell.client.systemgroup.create = MagicMock()
        shell.client.formula.setGroupFormulaData = MagicMock()

        logger = MagicMock()
        mprint = MagicMock()
        json = MagicMock(
            return_value={
                "description": "Group A description",
                "formulas": {
                    "pxe": {
                        "pxe": {
                            "initrd_name": "initrd",
                            "kernel_name": "linux",
                            "pxe_root_directory": "/srv/tftpboot",
                        }
                    }
                },
            }
        )

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.json_read_from_file", json) as opr, patch(
            "spacecmd.group.os.path.abspath",
            _abspath,
            # pylint: disable-next=unused-variable
        ) as abp:
            spacecmd.group.do_group_restore(shell, "/opt/backup group-a")

        assert not shell.client.systemgroup.create.called
        assert not shell.help_group_restore.called
        assert not mprint.called
        assert not logger.error.called
        assert shell.client.systemgroup.update.called
        assert logger.info.called
        assert shell.do_group_list.called
        assert shell.client.systemgroup.getDetails.called
        assert logger.debug.called

        json.assert_called_once()

        shell.client.formula.setGroupFormulaData.assert_called_with(
            ANY,
            1,
            "pxe",
            {
                "pxe": {
                    "initrd_name": "initrd",
                    "kernel_name": "linux",
                    "pxe_root_directory": "/srv/tftpboot",
                }
            },
        )

        assert_expect(logger.info.call_args_list, "Updating data for group: group-a")

    @patch("spacecmd.group.os.listdir", MagicMock(return_value=["group-a"]))
    @patch("spacecmd.group.os.path.isdir", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.isfile", MagicMock(return_value=True))
    @patch("spacecmd.group.os.path.exists", MagicMock(return_value=True))
    # pylint: disable-next=redefined-outer-name
    def test_group_restore_accept_old_format_description_changed(self, shell):
        """
        Test do_group_restore indempotent recovery

        :param shell:
        :return:
        """

        def _abspath(path):
            """
            Fake os.path.abspath that expands to /tmp/test

            :param path:
            :return:
            """
            return os.path.join("/tmp/test", path.strip("/"))

        shell.help_group_restore = MagicMock()
        shell.do_group_list = MagicMock(return_value=["group-a", "group-b"])
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {"description": "Description of Group A", "id": 1},
                {"description": "Description of Group B", "id": 1},
            ]
        )
        shell.client.formula.getFormulasByGroupId = MagicMock(side_effect=[[], []])
        shell.client.systemgroup.update = MagicMock()
        shell.client.systemgroup.create = MagicMock()
        logger = MagicMock()
        mprint = MagicMock()
        json = MagicMock(return_value=None)
        opener = mock_open(read_data="Group A description newer")

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prn, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable,unused-variable
        ) as lgr, patch("spacecmd.group.json_read_from_file", json) as opr, patch(
            "spacecmd.group.open",
            opener,
            # pylint: disable-next=unused-variable
        ) as opn, patch(
            "spacecmd.group.os.path.abspath",
            _abspath,
            # pylint: disable-next=unused-variable
        ) as abp:
            spacecmd.group.do_group_restore(shell, "/opt/backup group-a")

        assert not shell.client.systemgroup.create.called
        assert not shell.help_group_restore.called
        assert not mprint.called
        assert not logger.error.called
        assert shell.client.systemgroup.update.called
        assert logger.info.called
        assert shell.do_group_list.called
        assert shell.client.systemgroup.getDetails.called
        assert logger.debug.called

        assert_list_args_expect(
            logger.info.call_args_list,
            [
                "Assuming group to be in old plain text format",
                "Updating data for group: group-a",
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_group_list_data(self, shell):
        """
        Test do_group_list with data return.

        :param shell:
        :return:
        """
        shell.client.systemgroup.listAllGroups = MagicMock(
            return_value=[{"name": "group-a"}, {"name": "group-b"}]
        )
        mprint = MagicMock()
        with patch("spacecmd.group.print", mprint):
            out = spacecmd.group.do_group_list(shell, "", doreturn=True)

        assert shell.client.systemgroup.listAllGroups.called
        assert out is not None
        assert len(out) == 2
        assert out == ["group-a", "group-b"]

    # pylint: disable-next=redefined-outer-name
    def test_group_list_no_data(self, shell):
        """
        Test do_group_list with no data return.

        :param shell:
        :return:
        """
        shell.client.systemgroup.listAllGroups = MagicMock(
            return_value=[{"name": "group-a"}, {"name": "group-b"}]
        )
        mprint = MagicMock()
        with patch("spacecmd.group.print", mprint):
            out = spacecmd.group.do_group_list(shell, "", doreturn=False)

        assert shell.client.systemgroup.listAllGroups.called
        assert out is None
        assert mprint.called

        assert_expect(mprint.call_args_list, "group-a\ngroup-b")

    # pylint: disable-next=redefined-outer-name
    def test_group_listsystems_noargs(self, shell):
        """
        Test do_group_listsystems with no arguments passed.

        :param shell:
        :return:
        """
        shell.help_group_listsystems = MagicMock()
        shell.client.systemgroup.listSystems = MagicMock()
        mprint = MagicMock()
        logger = MagicMock()

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prt, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            out = spacecmd.group.do_group_listsystems(shell, "", doreturn=True)

        assert not shell.client.systemgroup.listSystems.called
        assert not mprint.called
        assert not logger.warning.called
        assert out is None
        assert shell.help_group_listsystems.called

    # pylint: disable-next=redefined-outer-name
    def test_group_listsystems_with_data(self, shell):
        """
        Test do_group_listsystems with data return.

        :param shell:
        :return:
        """
        shell.help_group_listsystems = MagicMock()
        shell.client.systemgroup.listSystems = MagicMock(
            return_value=[
                {"profile_name": "system-d"},
                {"profile_name": "system-c"},
                {"profile_name": "system-b"},
                {"profile_name": "system-a"},
            ]
        )
        mprint = MagicMock()
        logger = MagicMock()

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prt, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            out = spacecmd.group.do_group_listsystems(shell, "group-a", doreturn=True)

        assert not shell.help_group_listsystems.called
        assert not mprint.called
        assert not logger.warning.called
        assert shell.client.systemgroup.listSystems.called
        assert out is not None
        assert out == ["system-d", "system-c", "system-b", "system-a"]

    # pylint: disable-next=redefined-outer-name
    def test_group_listsystems_nodata(self, shell):
        """
        Test do_group_listsystems without data return, but STDOUT.

        :param shell:
        :return:
        """
        shell.help_group_listsystems = MagicMock()
        shell.client.systemgroup.listSystems = MagicMock(
            return_value=[
                {"profile_name": "system-d"},
                {"profile_name": "system-c"},
                {"profile_name": "system-b"},
                {"profile_name": "system-a"},
            ]
        )
        mprint = MagicMock()
        logger = MagicMock()

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prt, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            out = spacecmd.group.do_group_listsystems(shell, "group-a", doreturn=False)

        assert not shell.help_group_listsystems.called
        assert not logger.warning.called
        assert shell.client.systemgroup.listSystems.called
        assert out is None
        assert mprint.called
        assert_expect(mprint.call_args_list, "system-a\nsystem-b\nsystem-c\nsystem-d")

    # pylint: disable-next=redefined-outer-name
    def test_group_listsystems_too_much_parameters(self, shell):
        """
        Test do_group_listsystems with too much groups specified.

        :param shell:
        :return:
        """
        shell.help_group_listsystems = MagicMock()
        shell.client.systemgroup.listSystems = MagicMock(return_value=[])
        mprint = MagicMock()
        logger = MagicMock()

        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prt, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            out = spacecmd.group.do_group_listsystems(
                shell, "group-a group-b", doreturn=True
            )

        assert not logger.warning.called
        assert not shell.client.systemgroup.listSystems.called
        assert out is None
        assert not mprint.called
        assert shell.help_group_listsystems.called

    # pylint: disable-next=redefined-outer-name
    def test_group_details_noargs(self, shell):
        """
        Test do_group_details with no arguments.

        :param shell:
        :return:
        """
        shell.help_group_details = MagicMock()
        shell.client.systemgroup.getDetails = MagicMock()
        shell.client.systemgroup.listSystems = MagicMock()

        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prt, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_details(shell, "")

        assert not logger.warning.called
        assert not shell.client.systemgroup.getDetails.called
        assert not shell.client.systemgroup.listSystems.called
        assert not mprint.called
        assert shell.help_group_details.called

    # pylint: disable-next=redefined-outer-name
    def test_group_details_no_valid_group(self, shell):
        """
        Test do_group_details with no arguments.

        :param shell:
        :return:
        """
        shell.help_group_details = MagicMock()
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=xmlrpclib.Fault(faultCode=42, faultString="kaboom!")
        )
        shell.client.systemgroup.listSystems = MagicMock()

        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prt, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_details(shell, "cucumber-group")

        assert not shell.client.systemgroup.listSystems.called
        assert not mprint.called
        assert not shell.help_group_details.called
        assert logger.warning.called
        assert shell.client.systemgroup.getDetails.called

        assert_expect(
            logger.warning.call_args_list, 'The group "cucumber-group" is invalid'
        )

    # pylint: disable-next=redefined-outer-name
    def test_group_details_short_report(self, shell):
        """
        Test do_group_details short report.

        :param shell:
        :return:
        """
        shell.help_group_details = MagicMock()
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {
                    "id": 1,
                    "name": "Group A",
                    "description": "Test group A",
                    "system_count": 5,
                },
                {
                    "id": 2,
                    "name": "Group B",
                    "description": "Test group B",
                    "system_count": 10,
                },
                {
                    "id": 3,
                    "name": "Group C",
                    "description": "Test group C",
                    "system_count": 25,
                },
            ]
        )
        shell.client.systemgroup.listSystems = MagicMock(
            side_effect=[
                [{"profile_name": "prf-a"}, {"profile_name": "prf-b"}],
                [{"profile_name": "prf-c"}, {"profile_name": "prf-d"}],
                [{"profile_name": "prf-e"}, {"profile_name": "prf-f"}],
            ]
        )

        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prt, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_details(
                shell, "group-a group-b group-c", short=True
            )

        assert not shell.help_group_details.called
        assert not logger.warning.called
        assert shell.client.systemgroup.getDetails.called
        assert shell.client.systemgroup.listSystems.called
        assert mprint.called

        assert_list_args_expect(
            mprint.call_args_list,
            [
                "ID:                1",
                "Name:              Group A",
                "Description:       Test group A",
                "Number of Systems: 5",
                "----------",
                "ID:                2",
                "Name:              Group B",
                "Description:       Test group B",
                "Number of Systems: 10",
                "----------",
                "ID:                3",
                "Name:              Group C",
                "Description:       Test group C",
                "Number of Systems: 25",
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_group_details_long_report(self, shell):
        """
        Test do_group_details long report.

        :param shell:
        :return:
        """
        shell.help_group_details = MagicMock()
        shell.client.systemgroup.getDetails = MagicMock(
            side_effect=[
                {
                    "id": 1,
                    "name": "Group A",
                    "description": "Test group A",
                    "system_count": 5,
                },
                {
                    "id": 2,
                    "name": "Group B",
                    "description": "Test group B",
                    "system_count": 10,
                },
                {
                    "id": 3,
                    "name": "Group C",
                    "description": "Test group C",
                    "system_count": 25,
                },
            ]
        )
        shell.client.systemgroup.listSystems = MagicMock(
            side_effect=[
                [{"profile_name": "prf-a"}, {"profile_name": "prf-b"}],
                [{"profile_name": "prf-c"}, {"profile_name": "prf-d"}],
                [{"profile_name": "prf-e"}, {"profile_name": "prf-f"}],
            ]
        )

        mprint = MagicMock()
        logger = MagicMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.group.print", mprint) as prt, patch(
            "spacecmd.group.logging",
            logger,
            # pylint: disable-next=unused-variable
        ) as lgr:
            spacecmd.group.do_group_details(shell, "group-a group-b group-c")

        assert not shell.help_group_details.called
        assert not logger.warning.called
        assert shell.client.systemgroup.getDetails.called
        assert shell.client.systemgroup.listSystems.called
        assert mprint.called

        assert_list_args_expect(
            mprint.call_args_list,
            [
                "ID:                1",
                "Name:              Group A",
                "Description:       Test group A",
                "Number of Systems: 5",
                "",
                "Members",
                "-------",
                "prf-a\nprf-b",
                "----------",
                "ID:                2",
                "Name:              Group B",
                "Description:       Test group B",
                "Number of Systems: 10",
                "",
                "Members",
                "-------",
                "prf-c\nprf-d",
                "----------",
                "ID:                3",
                "Name:              Group C",
                "Description:       Test group C",
                "Number of Systems: 25",
                "",
                "Members",
                "-------",
                "prf-e\nprf-f",
            ],
        )

    # pylint: disable-next=redefined-outer-name
    def test_completer_group_addconfigchannels(self, shell):
        """
        Test tab completer groups on addconfigchannels.
        """
        text = "group"
        shell.do_group_list = MagicMock(return_value=["group1", "group2"])
        completer = MagicMock()
        with patch("spacecmd.group.tab_completer", completer):
            spacecmd.group.complete_group_addconfigchannels(
                shell, text, "group_addconfigchannels group", None, None
            )
            assert completer.called
            call_id, ret_text = completer.call_args_list[0][0]
            assert call_id == ["group1", "group2"]
            assert ret_text == text

    # pylint: disable-next=redefined-outer-name
    def test_completer_group_removeconfigchannels(self, shell):
        """
        Test tab completer groups on removeconfigchannels.
        """
        text = "group"
        shell.do_group_list = MagicMock(return_value=["group1", "group2"])
        completer = MagicMock()
        with patch("spacecmd.group.tab_completer", completer):
            spacecmd.group.complete_group_removeconfigchannels(
                shell, text, "group_removeconfigchannels group", None, None
            )
            assert completer.called
            call_id, ret_text = completer.call_args_list[0][0]
            assert call_id == ["group1", "group2"]
            assert ret_text == text

    def test_completer_group_addconfigchannels_shell_runtime(self):
        """
        Test tab completer with SpacewalkShell instance.
        """
        sw_shell = spacecmd.shell.SpacewalkShell(MagicMock(), "/tmp", MagicMock())
        sw_shell.do_group_list = MagicMock(return_value=["group1", "group2"])
        res = sw_shell.complete_group_addconfigchannels(
            "gr", "group_addconfigchannels gr", 0, 26
        )
        assert res == ["group1", "group2"]

    def test_completer_group_removeconfigchannels_shell_runtime(self):
        """
        Test tab completer with SpacewalkShell instance.
        """
        sw_shell = spacecmd.shell.SpacewalkShell(MagicMock(), "/tmp", MagicMock())
        sw_shell.do_group_list = MagicMock(return_value=["group1", "group2"])
        res = sw_shell.complete_group_removeconfigchannels(
            "gr", "group_removeconfigchannels gr", 0, 29
        )
        assert res == ["group1", "group2"]
