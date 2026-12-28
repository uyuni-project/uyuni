# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-2.0-only

"""Tests for package upload response handling."""

import base64
from http.client import HTTPMessage
from unittest.mock import Mock, patch

import pytest

from rhnpush.connection import PackageUpload


@pytest.fixture(name="upload")
def package_upload():
    """Create an uploader without opening a network connection."""
    uploader = PackageUpload("http://localhost/UPLOAD")
    uploader.connection = Mock()
    return uploader


def set_response(upload, status, headers=None, body=b""):
    """Supply a response with real HTTP headers and a byte response body."""
    response = Mock(
        status=status,
        reason="Upload failed",
        msg=headers if headers is not None else HTTPMessage(),
    )
    response.read.return_value = body
    upload.connection.getresponse.return_value = response
    upload.send_http("POST")


@pytest.mark.parametrize("status", [403, 404, 409, 500])
@pytest.mark.parametrize(
    "header_value,message",
    [
        (
            base64.b64encode("Permission refusée".encode()).decode(),
            "Permission refusée",
        ),
        (None, ""),
        ("not-base64!", "not-base64!"),
    ],
)
def test_process_response_errors(upload, status, header_value, message):
    """Report upload errors even when the server omits or corrupts a header."""
    headers = HTTPMessage()
    if header_value is not None:
        headers.add_header("X-RHN-Upload-Error-String", header_value)
    set_response(upload, status, headers, body=b"Response body: \xff\n")

    if status == 500:
        message = "Response body: \ufffd\n" + message
    assert upload.process_response() == (status, message)


def test_get_error_message_multiple_headers(upload):
    """Read a Base64 message split across repeated, whitespace-folded headers."""
    encoded = base64.b64encode(b"First line\nSecond line").decode()
    headers = HTTPMessage()
    headers.add_header("X-RHN-Upload-Error-String", encoded[:8] + " \t")
    headers.add_header("X-RHN-Upload-Error-String", encoded[8:])

    assert upload.get_error_message(headers) == "First line\nSecond line"


@pytest.mark.parametrize(
    "header_value,expected",
    [("!!!!", "!!!!"), ("é", "é"), ("/w==", "\ufffd")],
)
def test_get_error_message_invalid_data(upload, header_value, expected):
    """Preserve malformed Base64 and tolerate non-UTF-8 decoded error text."""
    headers = HTTPMessage()
    headers.add_header("X-RHN-Upload-Error-String", header_value)

    assert upload.get_error_message(headers) == expected


@pytest.mark.parametrize(
    "status,expected",
    [
        (200, "OK"),
        (201, "sha256 abc: demo-1-1.noarch.rpm already uploaded"),
        (400, b"<fault/>"),
        (502, b"<fault/>"),
    ],
)
def test_process_response_other_statuses(upload, status, expected):
    """Keep successful responses and other error bodies unchanged."""
    upload.checksum_type = "sha256"
    upload.checksum = "abc"
    upload.nvra = ["demo", "1", "1", "noarch"]
    set_response(upload, status, body=b"<fault/>")

    assert upload.process_response() == (status, expected)


@pytest.mark.parametrize("status", [403, 404, 409, 500])
def test_process_response_legacy_headers(upload, status):
    """Keep the legacy header API and byte responses on the Python 2 path."""
    headers = Mock(spec=["getaddrlist"])
    encoded = base64.b64encode(b"Upload failed").decode()
    headers.getaddrlist.return_value = [("", encoded)]
    set_response(upload, status, headers, body=b"Response body\n")

    with patch("rhnpush.connection.sys.version_info", (2, 7)), patch(
        "rhnpush.connection.base64.decodestring", base64.b64decode, create=True
    ):
        expected = b"Upload failed"
        if status == 500:
            expected = b"Response body\n" + expected
        assert upload.process_response() == (status, expected)
