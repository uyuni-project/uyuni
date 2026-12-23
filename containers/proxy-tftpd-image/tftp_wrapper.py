#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: MIT
"""Wrapper script for Uyuni proxy tftp container."""

import argparse
import logging
import os
import sys
import errno
import re
import requests
import yaml

from fbtftp.base_handler import BaseHandler
from fbtftp.base_handler import ResponseData
from fbtftp.base_server import BaseServer
from fbtftp import constants

DEFAULT_ENTRY_IDENTIFIER: str = "id-saltboot-default"


def stats(s):
    del s


class FileResponseData(ResponseData):
    """Local file response."""

    def __init__(self, path):
        self._size = os.stat(path).st_size
        self._reader = open(path, "rb")

    def read(self, n):
        return self._reader.read(n)

    def size(self):
        return self._size

    def close(self):
        self._reader.close()


class HttpResponseData(ResponseData):
    """Unprocessed HTTP response."""

    def __init__(self, url, capath):
        # request file by url and store it
        self._request = requests.get(url, stream=True, verify=capath)
        if self._request.status_code == 404:
            raise FileNotFoundError(errno.ENOENT, os.strerror(errno.ENOENT), url)
        self._request.raise_for_status()
        self._stream = self._request.iter_content(chunk_size=1024)
        self._content = b""
        self._size = int(self._request.headers["content-length"])

    def read(self, requested):
        chunks = [self._content]
        read = len(self._content)
        while read < requested:
            if self._stream is None:
                break
            try:
                d = next(self._stream)
                chunks.append(d)
                read += len(d)
            except StopIteration:
                self._stream = None
                break
        data = b"".join(chunks)
        if read > requested:
            self._content = data[requested:]
            data = data[:requested]
        else:
            self._content = b""
        return data

    def size(self):
        return self._size

    def close(self):
        self._request.close()


class HttpResponseDataFiltered(HttpResponseData):
    """
    Filter reponse entries based on supplied fqdn option

    Saltboot entries have MASTER= option, we want only those mathing our proxy
    """

    # pylint: disable-next=super-init-not-called
    def __init__(self, url, capath, proxy_fqdn, server_fqdn, replace_fqdns):
        # request file by url and store it
        self._proxy_fqdn = proxy_fqdn
        self._server_fqdn = server_fqdn
        self._replace_fqdns = replace_fqdns
        self._request = requests.get(url, stream=True, verify=capath)
        if self._request.status_code == 404:
            raise FileNotFoundError(errno.ENOENT, os.strerror(errno.ENOENT), url)
        self._request.raise_for_status()

        self._stream = None
        self._content = self._request.content
        self.contentFilter()
        self._size = len(self._content)

    # pylint: disable-next=invalid-name
    def contentFilter(self):
        raise NotImplementedError()


class HttpResponseDataFilteredPXE(HttpResponseDataFiltered):
    """Filter pxelinux.cfg files for proxy instance."""

    # pylint: disable-next=invalid-name
    def contentFilter(self):
        saltboot_content = ""
        cobbler_content = ""
        have_entry = False
        entry = ""
        entry_name = ""
        in_entry = False
        # make sure there is an empty line at the end so translation
        # is actually stored
        content = self._content.decode("utf-8") + "\n"
        for line in content.splitlines():
            if in_entry:
                if line.startswith(" ") or line.startswith("\t"):
                    entry += line + "\n"
                else:
                    in_entry = False
                    # detect Saltboot entries
                    if (
                        f" MASTER={self._proxy_fqdn}" in entry
                        and "MINION_ID_PREFIX" in entry
                    ):
                        have_entry = True
                        entry += "        MENU DEFAULT\n"
                        entry += f"ONTIMEOUT {entry_name}\n"
                        saltboot_content += entry
                    else:
                        filtered_entry = re.sub(
                            r"\b" + re.escape(self._server_fqdn) + r"\b",
                            self._proxy_fqdn,
                            entry,
                        )
                        for fqdn in self._replace_fqdns:
                            filtered_entry = re.sub(
                                r"\b" + re.escape(fqdn) + r"\b",
                                self._proxy_fqdn,
                                filtered_entry,
                            )
                        cobbler_content += filtered_entry
                    entry = ""
            if not in_entry:
                if line.startswith("LABEL"):
                    entry = line + "\n"
                    entry_name = line.split(" ", 2)[1]
                    in_entry = True
                else:
                    if not line.startswith(
                        "ONTIMEOUT"
                    ):  # ONTIMEOUT points to deleted entry in saltboot case
                        saltboot_content += line + "\n"
                    cobbler_content += line + "\n"
        if have_entry:
            self._content = saltboot_content.encode("utf-8")
        else:
            self._content = cobbler_content.encode("utf-8")
        logging.debug("translation finished")


class HttpResponseDataFilteredGrub(HttpResponseDataFiltered):
    """Filter grub config files for proxy instance."""

    # pylint: disable-next=invalid-name
    def contentFilter(self):
        saltboot_content = ""
        cobbler_content = ""
        have_entry = False
        entry = ""
        in_entry = False
        for line in self._content.decode("utf-8").splitlines():
            if in_entry:
                entry += line + "\n"
                if line.rstrip().endswith("}"):
                    in_entry = False
                    # detect Saltboot entries
                    if (
                        f" MASTER={self._proxy_fqdn}" in entry
                        and "MINION_ID_PREFIX" in entry
                    ):
                        have_entry = True
                        # When entry starts with a number, grub assumes we are pointing to a menuentry position.
                        # This is incorrect, and so we need to provide custom --id option for the menuentry which will
                        # always start with a character so grub is doing menuentry name match.
                        entry_lines = entry.splitlines()
                        entry_lines[0] = re.sub(
                            r"\{\s*$",
                            f"--id {DEFAULT_ENTRY_IDENTIFIER} {{",
                            entry_lines[0],
                        )
                        entry = "\n".join(entry_lines) + "\n"
                        saltboot_content += entry
                        saltboot_content += (
                            'if [ -z "${default}" -o "${default}" == "local" ]; then\n  set default='
                            + DEFAULT_ENTRY_IDENTIFIER
                            + "\nfi\n"
                        )
                        # There can be only one matching saltboot entry
                        # MINION_ID_PREFIX should be unique across deployment
                        break
                    else:
                        filtered_entry = re.sub(
                            r"\b" + re.escape(self._server_fqdn) + r"\b",
                            self._proxy_fqdn,
                            entry,
                        )
                        for fqdn in self._replace_fqdns:
                            filtered_entry = re.sub(
                                r"\b" + re.escape(fqdn) + r"\b",
                                self._proxy_fqdn,
                                filtered_entry,
                            )
                        cobbler_content += filtered_entry
                    entry = ""
            else:
                if line.startswith("menuentry"):
                    entry = line + "\n"
                    in_entry = True
                else:
                    saltboot_content += line + "\n"
                    cobbler_content += line + "\n"
        if have_entry:
            self._content = saltboot_content.encode("utf-8")
        else:
            self._content = cobbler_content.encode("utf-8")


class TFTPHandler(BaseHandler):
    """Individual TFTP connection handler."""

    def __init__(
        self,
        server_addr,
        peer,
        path,
        options,
        root,
        http_host,
        proxy_fqdn,
        server_fqdn,
        capath,
        replace_fqdns,
    ):
        self._root = root
        self._http_host = http_host
        self._proxy_fqdn = proxy_fqdn
        self._server_fqdn = server_fqdn
        self._capath = capath
        self._replace_fqdns = replace_fqdns
        super().__init__(server_addr, peer, path, options, stats)

    def run(self):
        try:
            self._response_data = self.get_response_data_delayed()
        except FileNotFoundError as e:
            logging.warning(str(e))
            self._stats.error = {
                "error_code": constants.ERR_FILE_NOT_FOUND,
                "error_message": str(e),
            }
        except Exception as e:  # pylint: disable=broad-exception-caught
            logging.exception("Caught exception: %s.", e)
            self._stats.error = {
                "error_code": constants.ERR_UNDEFINED,
                "error_message": str(e),
            }
        super().run()

    def get_response_data(self):
        # do not block the constructor, do the work in get_response_data_delayed()
        return None

    def get_response_data_delayed(self):
        capath = self._capath
        target = self._http_host
        path = self._path
        if self._path[0] == "/":
            path = self._path[1:]

        # accept only mac based config and defaults file
        if path.startswith("pxelinux.cfg/01-"):
            # request specific system configuration
            logging.debug("Got request for system PXE %s, filtering HTTP", path)
            return HttpResponseDataFilteredPXE(
                f"{target}/tftp/{path}",
                capath,
                self._proxy_fqdn,
                self._server_fqdn,
                self._replace_fqdns,
            )
        elif path.startswith("grub/system"):
            logging.debug("Got request for system GRUB %s, filtering HTTP", path)
            return HttpResponseDataFilteredGrub(
                f"{target}/tftp/{path}",
                capath,
                self._proxy_fqdn,
                self._server_fqdn,
                self._replace_fqdns,
            )
        elif path.startswith("pxelinux.cfg/default"):
            # server local default
            logging.debug("Got request for %s, filtering HTTP", path)
            return HttpResponseDataFilteredPXE(
                f"{target}/tftp/{path}",
                capath,
                self._proxy_fqdn,
                self._server_fqdn,
                self._replace_fqdns,
            )
        elif path.startswith("pxelinux.cfg/"):
            # ignore other pxelinux.cfg files
            logging.debug("Got request for %s, ignoring", path)
            raise FileNotFoundError(errno.ENOENT, os.strerror(errno.ENOENT), path)
        elif path.startswith("grub/grub.cfg-") and not path.startswith(
            "grub/grub.cfg-01-"
        ):
            # GRUB probes UUID and IP based names, nobody creates them.
            # MAC based names (grub.cfg-01-<mac>) can be created manually, forward them
            logging.debug("Got request for %s, ignoring", path)
            raise FileNotFoundError(errno.ENOENT, os.strerror(errno.ENOENT), path)
        elif path.startswith("grub/") and path.endswith("_menu_items.cfg"):
            logging.debug("Got request for %s, filtering HTTP", path)
            return HttpResponseDataFilteredGrub(
                f"{target}/tftp/{path}",
                capath,
                self._proxy_fqdn,
                self._server_fqdn,
                self._replace_fqdns,
            )
        # The rest get from http
        logging.debug("Got request for %s, forwarding to HTTP", path)
        return HttpResponseData(f"{target}/tftp/{path}", capath)


class TFTPServer(BaseServer):
    """Main TFTP server class."""

    def __init__(
        self,
        address,
        port,
        retries,
        timeout,
        root,
        http_host,
        proxy_fqdn,
        server_fqdn,
        capath,
        replace_fqdns,
    ):
        self._root = root
        if capath is None or http_host == "localhost" or http_host.endswith(".svc"):
            self._http_host = f"http://{http_host}"
            logging.info("SSL not used for inproxy communication")
        else:
            self._http_host = f"https://{http_host}"
            logging.info("HTTPS used for inproxy communication")

        self._proxy_fqdn = proxy_fqdn
        self._server_fqdn = server_fqdn
        self._capath = capath
        self._replace_fqdns = replace_fqdns
        self._handlers = {}
        super().__init__(address, port, retries, timeout, None)

    def get_handler(self, server_addr, peer, path, options):
        self._handlers = {
            key: handler
            for key, handler in self._handlers.items()
            if handler.is_alive()
        }
        if (peer, path) in self._handlers:
            logging.debug("Request for %s from %s is already being served", path, peer)
            return None
        handler = TFTPHandler(
            server_addr,
            peer,
            path,
            options,
            self._root,
            self._http_host,
            self._proxy_fqdn,
            self._server_fqdn,
            self._capath,
            self._replace_fqdns,
        )
        self._handlers[(peer, path)] = handler
        return handler


def get_arguments():
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--ip", type=str, default="0.0.0.0", help="IP address to bind to"
    )
    parser.add_argument("--port", type=int, default=69, help="port to bind to")
    parser.add_argument(
        "--retries", type=int, default=5, help="Number of per-packet retries"
    )
    parser.add_argument(
        "--timeout",
        type=int,
        default=2,
        help="Timeout for packet retransmission in seconds",
    )
    parser.add_argument(
        "--root",
        type=str,
        default="/srv/tftpboot",
        help="Root of the static filesystem",
    )
    parser.add_argument(
        "--httpHost",
        type=str,
        default="localhost",
        help="Hostname where to forward HTTP requests",
        dest="http_host",
    )
    parser.add_argument(
        "--serverFqdn",
        type=str,
        default="localhost",
        help="Hostname of the server for cobbler filtering",
        dest="server_fqdn",
    )
    parser.add_argument(
        "--proxyFqdn",
        type=str,
        help="Hostname of the proxy for retail filtering",
        default="localhost",
        dest="proxy_fqdn",
    )
    parser.add_argument(
        "--logLevel",
        choices=["error", "warning", "info", "debug"],
        default="info",
        help="Logging level for the server",
    )
    parser.add_argument(
        "--configFile",
        type=str,
        default="/etc/uyuni/config.yaml",
        help="Path to configuration file",
    )
    parser.add_argument(
        "--caPath",
        type=str,
        default="/etc/pki/trust/anchors/RHN-ORG-TRUSTED-SSL-CERT",
        help="Path to CA certificate",
    )
    parser.add_argument(
        "--replaceFqdns",
        nargs="*",
        type=str,
        dest="replace_fqdns",
        help="Replace additional FQDNs with proxy hostname in cobbler menu files",
        default=[],
    )
    return parser.parse_args()


def main():
    args = get_arguments()
    logging.getLogger().setLevel(logging.getLevelName(args.logLevel.upper()))

    try:
        with open(args.configFile, encoding="utf-8") as source:
            config = yaml.safe_load(source)
            # Accept both the old and the new config for proxy_fqdn to ease upgrade
            proxy_fqdn = (
                config["global"]["proxy_fqdn"]
                if "global" in config
                else config["proxy_fqdn"]
            )
            args.proxy_fqdn = proxy_fqdn
            args.server_fqdn = config["server"]
            args.replace_fqdns = config.get("replace_fqdns", [])
            log_level = (
                logging.DEBUG if config.get("log_level", 1) == 5 else logging.INFO
            )
            logging.getLogger().setLevel(log_level)

    except IOError as err:
        logging.warning("Configuration file reading error %s, ignoring", str(err))
    except KeyError as err:
        logging.error("Invalid configuration file passed, missing %s", str(err))
        sys.exit(1)

    if not isinstance(args.replace_fqdns, list):
        logging.error("Invalid configuration file passed, replace_fqdns is not a list")
        sys.exit(1)

    logging.info("Starting TFTP proxy:")
    logging.info("HTTP endpoint: %s", args.http_host)
    logging.info("Server FQDN: %s", args.server_fqdn)
    logging.info("Proxy FQDN: %s", args.proxy_fqdn)
    logging.info("CA path: %s", args.caPath)
    logging.info("Replace FQDNs: %s", args.replace_fqdns)

    server = TFTPServer(
        args.ip,
        args.port,
        args.retries,
        args.timeout,
        args.root,
        args.http_host,
        args.proxy_fqdn,
        args.server_fqdn,
        args.caPath,
        args.replace_fqdns,
    )

    try:
        server.run()
    except KeyboardInterrupt:
        server.close()


if __name__ == "__main__":
    main()
