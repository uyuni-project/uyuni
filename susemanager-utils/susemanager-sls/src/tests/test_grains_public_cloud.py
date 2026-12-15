# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

"""
Unit tests for the public_cloud grain.
"""

# pylint: disable=redefined-outer-name,protected-access

import sys

from unittest.mock import MagicMock, patch

import pytest

from . import mockery

mockery.setup_environment()
sys.modules.setdefault("salt.utils.http", MagicMock())

# pylint: disable-next=wrong-import-position
from ..grains import public_cloud

API = "http://169.254.169.254/"
AMAZON_TOKEN = ("PUT", API + "latest/api/token")
AMAZON_METADATA = ("GET", API + "latest/meta-data/")
AMAZON_INSTANCE_ID = ("GET", API + "latest/meta-data/instance-id")
AZURE_COMPUTE = (
    "GET",
    API + "metadata/instance/compute/?api-version=2017-08-01&format=text",
)
AZURE_VM_ID = (
    "GET",
    API + "metadata/instance/compute/vmId?api-version=2017-08-01&format=text",
)
GOOGLE_INSTANCE = ("GET", API + "computeMetadata/v1/instance/")
GOOGLE_ID = ("GET", API + "computeMetadata/v1/instance/id")


def _ok(body):
    return {"status": 200, "body": body}


@pytest.fixture(autouse=True)
def reset_instance_id(monkeypatch):
    monkeypatch.setattr(public_cloud, "INSTANCE_ID", None)


@pytest.fixture
def metadata_api():
    """
    Fake the link-local metadata service. Tests fill in the responses;
    any other request gets a 404.
    """
    responses = {}

    def query(url, **kwargs):
        key = (kwargs.get("method", "GET"), url)
        return dict(responses.get(key, {"status": 404, "body": ""}))

    sock = MagicMock()
    sock.connect_ex.return_value = 0
    http = MagicMock()
    http.query.side_effect = query
    with patch.object(public_cloud, "http", http), patch.object(
        public_cloud.socket, "socket", MagicMock(return_value=sock)
    ):
        yield responses, http.query


def _calls_to(query, url):
    return [c for c in query.call_args_list if c[0][0] == url]


def test_virtual_without_metadata_service():
    sock = MagicMock()
    sock.connect_ex.return_value = 111
    http = MagicMock()

    with patch.object(public_cloud, "http", http), patch.object(
        public_cloud.socket, "socket", MagicMock(return_value=sock)
    ):
        assert public_cloud.__virtual__() is False

    sock.connect_ex.assert_called_once_with(("169.254.169.254", 80))
    http.query.assert_not_called()


def test_virtual_amazon_with_token(metadata_api):
    responses, query = metadata_api
    responses[AMAZON_TOKEN] = _ok("TOKEN")
    responses[AMAZON_METADATA] = _ok("ami-id\ninstance-id\ninstance-type")
    responses[AMAZON_INSTANCE_ID] = _ok("i-0123456789abcdef0")

    assert public_cloud.__virtual__() is True
    assert public_cloud.instance_id() == {"instance_id": "i-0123456789abcdef0"}

    token_call = _calls_to(query, AMAZON_TOKEN[1])[0]
    assert token_call[1]["header_dict"] == {
        "X-aws-ec2-metadata-token-ttl-seconds": "21600"
    }
    for url in (AMAZON_METADATA[1], AMAZON_INSTANCE_ID[1]):
        assert _calls_to(query, url)[0][1]["header_dict"] == {
            "X-aws-ec2-metadata-token": "TOKEN"
        }


def test_virtual_amazon_without_token(metadata_api):
    responses, query = metadata_api
    responses[AMAZON_TOKEN] = {"status": 403, "body": "Forbidden"}
    responses[AMAZON_METADATA] = _ok("ami-id\ninstance-id")
    responses[AMAZON_INSTANCE_ID] = _ok("i-0123456789abcdef0")

    assert public_cloud.__virtual__() is True
    assert public_cloud.INSTANCE_ID == "i-0123456789abcdef0"
    assert _calls_to(query, AMAZON_INSTANCE_ID[1])[0][1]["header_dict"] is None


def test_virtual_azure(metadata_api):
    responses, query = metadata_api
    responses[AZURE_COMPUTE] = _ok("location\nname\nvmId\nvmSize")
    responses[AZURE_VM_ID] = _ok("13f56399-bd52-4150-9748-7190aae1ff21")

    assert public_cloud.__virtual__() is True
    assert public_cloud.INSTANCE_ID == "13f56399-bd52-4150-9748-7190aae1ff21"
    assert _calls_to(query, AZURE_VM_ID[1])[0][1]["header_dict"] == {"Metadata": "true"}


def test_virtual_google(metadata_api):
    responses, query = metadata_api
    responses[GOOGLE_INSTANCE] = _ok("hostname\nid\nzone")
    responses[GOOGLE_ID] = _ok("5212985745196071451")

    assert public_cloud.__virtual__() is True
    assert public_cloud.INSTANCE_ID == "5212985745196071451"
    assert _calls_to(query, GOOGLE_ID[1])[0][1]["header_dict"] == {
        "Metadata-Flavor": "Google"
    }


def test_virtual_prefers_amazon(metadata_api):
    responses, _ = metadata_api
    responses[AMAZON_METADATA] = _ok("instance-id")
    responses[AMAZON_INSTANCE_ID] = _ok("i-0123456789abcdef0")
    responses[GOOGLE_INSTANCE] = _ok("id")
    responses[GOOGLE_ID] = _ok("5212985745196071451")

    assert public_cloud.__virtual__() is True
    assert public_cloud.INSTANCE_ID == "i-0123456789abcdef0"


def test_virtual_unknown_provider(metadata_api):
    responses, _ = metadata_api
    responses[AMAZON_METADATA] = _ok("<html>Not a metadata listing</html>")

    assert public_cloud.__virtual__() is False
    assert public_cloud.INSTANCE_ID is None


def test_virtual_survives_request_errors(metadata_api):
    _, query = metadata_api
    query.side_effect = OSError("Connection reset by peer")

    assert public_cloud.__virtual__() is False


@pytest.mark.parametrize(
    "response, tag, expected",
    [
        ({"status": 200, "body": "ami-id\ninstance-id"}, "instance-id", True),
        ({"status": 404, "body": "instance-id"}, "instance-id", False),
        ({"body": "instance-id"}, "instance-id", False),
        ({"status": 200, "body": "ami-id"}, "instance-id", False),
        ({"status": 200}, "instance-id", False),
        ({"status": 200, "body": "an instance-id"}, "instance-id", False),
        ({}, "vmId", False),
    ],
)
def test_is_valid_endpoint(response, tag, expected):
    assert public_cloud._is_valid_endpoint(response, tag) is expected


@pytest.mark.parametrize(
    "value, expected",
    [
        ("i-0123456789abcdef0", True),
        ("x" * 128, True),
        ("x" * 129, False),
        (None, False),
        ("", False),
        ("i-0123 456", False),
        ("i-0123\n456", False),
    ],
)
def test_is_valid_instance_id(value, expected):
    assert public_cloud._is_valid_instance_id(value) is expected


def test_instance_id_with_invalid_value(monkeypatch):
    monkeypatch.setattr(public_cloud, "INSTANCE_ID", "<html>error page</html>")

    assert not public_cloud.instance_id()


def test_instance_id_without_value():
    assert not public_cloud.instance_id()
