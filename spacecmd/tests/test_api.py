# SPDX-FileCopyrightText: Red Hat, Inc.
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-3.0-or-later

# coding: utf-8
"""
Test suite for spacecmd.api
"""

# pylint: disable-next=unused-import
from unittest.mock import MagicMock, patch, mock_open
import pytest
from spacecmd import api
import helpers
import datetime


class TestSCAPI:
    """
    Test class for testing spacecmd API.
    """

    def test_no_args(self):
        """
        Test calling API without any arguments.
        """
        shell = MagicMock()
        shell.help_api = MagicMock()
        api.do_api(shell, "")
        assert shell.help_api.called

    def test_args_output(self):
        """
        Test output option.
        """
        shell = MagicMock()
        shell.help_api = MagicMock()
        shell.client = MagicMock()
        shell.client.call = MagicMock(return_value=["one", "two", "three"])

        log = MagicMock()
        out = helpers.FileHandleMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.api.open", out, create=True) as mop, patch(
            "spacecmd.api.logging", log
        ) as mlog:
            api.do_api(shell, "call -o /tmp/spacecmd.log")

        assert not mlog.warning.called
        assert out.get_content() == '[\n  "one",\n  "two",\n  "three"\n]'
        assert out.get_init_kwargs() == {"encoding": "utf-8"}
        assert out.get_init_args() == ("/tmp/spacecmd.log", "w")
        # pylint: disable-next=protected-access
        assert out._closed

    def test_args_format(self):
        """
        Test format option.
        """
        shell = MagicMock()
        shell.help_api = MagicMock()
        shell.client = MagicMock()
        shell.client.call = MagicMock(return_value=["one", "two", "three"])

        log = MagicMock()
        out = helpers.FileHandleMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.api.open", out, create=True) as mop, patch(
            "spacecmd.api.logging", log
        ) as mlog:
            api.do_api(shell, "call -o /tmp/spacecmd.log -F '>>> %s'")

        assert not mlog.warning.called
        assert out.get_content() == ">>> one\n>>> two\n>>> three\n"
        assert out.get_init_kwargs() == {"encoding": "utf-8"}
        assert out.get_init_args() == ("/tmp/spacecmd.log", "w")
        # pylint: disable-next=protected-access
        assert out._closed

    def test_args_args(self):
        """
        Test args option.
        """
        shell = MagicMock()
        shell.help_api = MagicMock()
        shell.client = MagicMock()
        shell.client.call = MagicMock(return_value=["one", "two", "three"])
        shell.session = "session"

        log = MagicMock()
        out = helpers.FileHandleMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.api.open", out, create=True) as mop, patch(
            "spacecmd.api.logging",
            log,
            # pylint: disable-next=unused-variable
        ) as mlog:
            api.do_api(shell, "call -A first,second,123 -o /tmp/spacecmd.log")
        assert shell.client.call.called
        assert shell.client.call.call_args_list[0][0] == (
            "session",
            "first",
            "second",
            123,
        )
        # pylint: disable-next=protected-access
        assert out._closed

    def test_args_datetime(self):
        """
        Test args option.
        """
        shell = MagicMock()
        shell.help_api = MagicMock()
        shell.client = MagicMock()
        shell.client.call = MagicMock(return_value=["one", "two", "three"])
        shell.session = "session"

        log = MagicMock()
        out = helpers.FileHandleMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.api.open", out, create=True) as mop, patch(
            "spacecmd.api.logging",
            log,
            # pylint: disable-next=unused-variable
        ) as mlog:
            api.do_api(shell, "call -A first,second,2022-05-05 -o /tmp/spacecmd.log")
        assert shell.client.call.called
        assert shell.client.call.call_args_list[0][0] == (
            "session",
            "first",
            "second",
            datetime.datetime(2022, 5, 5, 0, 0),
        )
        # pylint: disable-next=protected-access
        assert out._closed

    def test_args_json(self):
        """
        Test args option.
        """
        shell = MagicMock()
        shell.help_api = MagicMock()
        shell.client = MagicMock()
        shell.client.call = MagicMock(return_value=["one", "two", "three"])
        shell.session = "session"

        log = MagicMock()
        out = helpers.FileHandleMock()
        # pylint: disable-next=unused-variable
        with patch("spacecmd.api.open", out, create=True) as mop, patch(
            "spacecmd.api.logging",
            log,
            # pylint: disable-next=unused-variable
        ) as mlog:
            api.do_api(
                shell,
                'call -A \'["first","second","2022-05-05",4]\' -o /tmp/spacecmd.log',
            )
        assert shell.client.call.called
        assert shell.client.call.call_args_list[0][0] == (
            "session",
            "first",
            "second",
            datetime.datetime(2022, 5, 5, 0, 0),
            4,
        )
        # pylint: disable-next=protected-access
        assert out._closed

    def test_non_callable_api_does_not_open_output(self):
        """
        Test that a non-callable API logs a warning and does not open the output file.
        """
        shell = MagicMock()
        shell.client = MagicMock()
        shell.client.nonexistent = None

        log = MagicMock()
        open_mock = MagicMock()
        with patch("spacecmd.api.open", open_mock, create=True), patch(
            "spacecmd.api.logging", log
        ):
            api.do_api(shell, "nonexistent -o /tmp/spacecmd.log")

        assert not open_mock.called
        assert log.warning.called

    def test_output_closed_on_exception(self):
        """
        Test that the output file handle is closed if writing raises an exception.
        """
        shell = MagicMock()
        shell.client = MagicMock()
        shell.client.call = MagicMock(return_value=["one"])

        out = helpers.FileHandleMock()
        with patch("spacecmd.api.open", out, create=True):
            with pytest.raises(TypeError):
                api.do_api(shell, "call -o /tmp/spacecmd.log -F '%(missing)s'")

        # pylint: disable-next=protected-access
        assert out._closed

    def test_xmlrpc_fault_does_not_open_output(self):
        """
        Test that an XML-RPC fault logs an error and does not open the output file.
        """
        shell = MagicMock()
        shell.client = MagicMock()
        shell.client.call = MagicMock(
            side_effect=api.xmlrpclib.Fault(1, "server fault")
        )

        log = MagicMock()
        open_mock = MagicMock()
        with patch("spacecmd.api.open", open_mock, create=True), patch(
            "spacecmd.api.logging", log
        ):
            api.do_api(shell, "call -o /tmp/spacecmd.log")

        assert log.error.called
        assert not open_mock.called

    def test_output_ioerror_fallback_to_stdout(self):
        """
        Test that an IOError when opening the output file falls back to stdout.
        """
        shell = MagicMock()
        shell.client = MagicMock()
        shell.client.call = MagicMock(return_value=["one"])

        log = MagicMock()
        stdout_mock = helpers.FileHandleMock()
        with patch(
            "spacecmd.api.open", side_effect=IOError("denied"), create=True
        ), patch("spacecmd.api.logging", log), patch(
            "spacecmd.api.sys.stdout", stdout_mock
        ):
            api.do_api(shell, "call -o /tmp/spacecmd.log -F '%s'")

        assert log.warning.called
        assert log.info.called
        assert stdout_mock.get_content() == "one\n"
