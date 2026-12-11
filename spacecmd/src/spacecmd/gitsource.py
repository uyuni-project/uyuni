# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-3.0-or-later

"""Synchronize Git sources with existing Uyuni integrations."""

import base64
import fcntl
import json
import logging
import os
import re
import shutil
import subprocess
import tempfile
from hashlib import sha256
from pathlib import Path, PurePosixPath
from urllib.parse import urlsplit
from xmlrpc.client import Error as XmlRpcError

from spacecmd.i18n import _N
from spacecmd.utils import get_argument_parser, parse_command_arguments

_FORMULA_ROOTS = Path("/srv/salt"), Path("/srv/formula_metadata")
_ANSIBLE_TYPES = {"ansible-playbook": "playbook", "ansible-inventory": "inventory"}
_SLUG = re.compile(r"[a-z0-9][a-z0-9._-]*")
_COMMIT = re.compile(r"[0-9a-f]{40}|[0-9a-f]{64}")


# pylint: disable-next=unused-argument
def help_gitsource_sync(self):
    """Show Git source synchronization options."""
    print(
        _N("gitsource_sync: synchronize Ansible, configuration and formulas from Git")
    )
    print(_N("usage: gitsource_sync MANIFEST [--scheduled] [--cache-dir DIRECTORY]"))


def do_gitsource_sync(self, args):
    """Synchronize the sources declared by a local operator."""
    parser = get_argument_parser()
    parser.add_argument("--scheduled", action="store_true")
    parser.add_argument(
        "--cache-dir", default=str(Path.home() / ".cache" / "uyuni" / "git-sources")
    )
    arguments, options = parse_command_arguments(args, parser, glob=False)
    if len(arguments) != 1:
        self.help_gitsource_sync()
        return 1
    try:
        with open(arguments[0], encoding="utf-8") as manifest:
            settings = json.load(manifest)
        return sync_sources(
            self.client,
            self.session,
            settings,
            Path(options.cache_dir),
            options.scheduled,
        )
    except (OSError, ValueError, KeyError, TypeError) as error:
        logging.error(_N("Cannot read Git source configuration: %s"), error)
        return 1


def sync_sources(client, session, settings, cache, scheduled=False):
    """Fetch each selected repository once and apply its source definitions."""
    if not isinstance(settings, dict):
        raise ValueError("The Git source manifest must be an object.")
    repositories = settings["repositories"]
    sources = settings["sources"]
    if not isinstance(repositories, dict) or not isinstance(sources, list):
        raise ValueError("Expected a repositories object and a sources array.")
    if any(not isinstance(source, dict) for source in sources):
        raise ValueError("Each Git source must be an object.")

    cache = cache.resolve()
    cache.mkdir(mode=0o700, parents=True, exist_ok=True)
    if cache.stat().st_uid != os.geteuid() or cache.stat().st_mode & 0o022:
        raise ValueError(
            "The Git cache must be owned and writable only by the current user."
        )

    checkouts = {}
    failed = False
    with (cache / ".lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        for source in sources:
            try:
                autosync = source.get("autosync", False)
                if not isinstance(autosync, bool):
                    raise ValueError("autosync must be true or false.")
                if scheduled and not autosync:
                    continue
                repository = _slug(source["repository"])
                if repository not in checkouts:
                    checkouts[repository] = _checkout(
                        cache / repository, repositories[repository]
                    )
                checkout = checkouts[repository]
                kind = source["type"]
                if kind in _ANSIBLE_TYPES:
                    _sync_ansible(client.ansible, session, checkout, source)
                elif kind == "configuration":
                    _sync_configuration(client, session, checkout, source)
                elif kind == "salt-formula":
                    _sync_formula(checkout, source)
                else:
                    raise ValueError("Unknown Git source type: " + kind)
            except (
                KeyError,
                TypeError,
                ValueError,
                OSError,
                XmlRpcError,
                subprocess.SubprocessError,
            ) as error:
                logging.error(
                    _N("Git source %s failed: %s"), source.get("repository"), error
                )
                failed = True
    return int(failed)


def _slug(value):
    if not isinstance(value, str) or not _SLUG.fullmatch(value):
        raise ValueError(
            "Expected a lowercase label containing letters, numbers, dots, underscores or hyphens."
        )
    return value


def _git(*arguments):
    env = dict(os.environ, GIT_TERMINAL_PROMPT="0")
    result = subprocess.run(
        [
            "git",
            "-c",
            "protocol.allow=never",
            "-c",
            "protocol.https.allow=always",
            "-c",
            "protocol.ssh.allow=always",
            "-c",
            "protocol.file.allow=always",
            "-c",
            "core.hooksPath=/dev/null",
            *arguments,
        ],
        env=env,
        check=True,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        universal_newlines=True,
        timeout=180,
    )
    return result.stdout.strip()


def _checkout(cache, definition):
    url, branch = definition["url"], definition["branch"]
    parsed = urlsplit(url)
    if parsed.scheme == "file":
        valid_url = not parsed.netloc and parsed.path.startswith("/")
    else:
        valid_url = parsed.scheme in ("https", "ssh") and bool(parsed.hostname)
        valid_url = valid_url and (parsed.scheme == "ssh" or parsed.username is None)
    if not valid_url or parsed.password is not None or parsed.query or parsed.fragment:
        raise ValueError(
            "Use an HTTPS, SSH or local file repository URL without embedded credentials."
        )
    if not isinstance(branch, str) or branch.startswith("-"):
        raise ValueError("Invalid Git branch.")
    ref = "refs/heads/" + branch
    _git("check-ref-format", ref)
    heads = _git("ls-remote", "--exit-code", "--refs", "--", url, ref).splitlines()
    if len(heads) != 1:
        raise ValueError("The repository did not return exactly one matching branch.")
    revision, found_ref = heads[0].split("\t")
    if found_ref != ref or not _COMMIT.fullmatch(revision):
        raise ValueError(
            "The repository did not return a valid commit for the selected branch."
        )
    cache.mkdir(mode=0o700, exist_ok=True)
    if (cache / revision).is_dir():
        return cache / revision

    with tempfile.TemporaryDirectory(dir=str(cache)) as temporary:
        tree = Path(temporary) / "tree"
        _git(
            "clone",
            "--quiet",
            "--single-branch",
            "--depth",
            "1",
            "--no-recurse-submodules",
            "--branch",
            branch,
            "--",
            url,
            str(tree),
        )
        if _git("-C", str(tree), "symbolic-ref", "HEAD") != ref:
            raise ValueError("The requested ref is not a branch.")
        checked_out = _git("-C", str(tree), "rev-parse", "HEAD")
        if not _COMMIT.fullmatch(checked_out):
            raise ValueError("Git returned an invalid checkout revision.")
        release = cache / checked_out
        if not release.exists():
            shutil.rmtree(str(tree / ".git"))
            if any(path.is_symlink() for path in tree.rglob("*")):
                raise ValueError("Git source trees cannot contain symbolic links.")
            tree.rename(release)
        return release


def _source_path(checkout, value):
    path = PurePosixPath(value)
    if path.is_absolute() or ".." in path.parts or ".git" in path.parts:
        raise ValueError("Source paths must be relative to the Git checkout.")
    selected = checkout / path
    if not selected.exists():
        raise ValueError("Git source path does not exist: " + value)
    return selected


def _sync_ansible(ansible, session, checkout, source):
    control_node = source["control_node_id"]
    if (
        isinstance(control_node, bool)
        or not isinstance(control_node, int)
        or control_node <= 0
    ):
        raise ValueError("control_node_id must be a positive system ID.")
    kind = _ANSIBLE_TYPES[source["type"]]
    path = _source_path(checkout, source["path"])
    if kind == "playbook" and not path.is_dir():
        raise ValueError("An Ansible playbook path must be a directory.")
    path_in_checkout = path.relative_to(checkout)
    candidates = []
    for existing in ansible.listAnsiblePaths(session, control_node):
        if existing["type"] != kind:
            continue
        if existing["path"] == str(path):
            return
        try:
            old_path = Path(existing["path"]).relative_to(checkout.parent)
        except ValueError:
            continue
        if (
            old_path.parts
            and _COMMIT.fullmatch(old_path.parts[0])
            and Path(*old_path.parts[1:]) == path_in_checkout
        ):
            candidates.append(existing)
    if len(candidates) > 1:
        raise ValueError("Multiple registered Ansible paths match this Git source.")
    if candidates:
        ansible.updateAnsiblePath(session, candidates[0]["id"], {"path": str(path)})
    else:
        ansible.createAnsiblePath(
            session, {"server_id": control_node, "type": kind, "path": str(path)}
        )


def _config_files(checkout, files, channel_type):
    if not isinstance(files, dict):
        raise ValueError("files must be an object mapping targets to Git paths.")
    result = {}
    for target, definition in files.items():
        path = PurePosixPath(target)
        if (
            not path.is_absolute()
            or path == PurePosixPath("/")
            or ".." in path.parts
            or str(path) != target
        ):
            raise ValueError("Configuration targets must be normalized absolute paths.")
        definition = {"path": definition} if isinstance(definition, str) else definition
        source = _source_path(checkout, definition["path"])
        if not source.is_file():
            raise ValueError("Configuration sources must be regular files.")
        content = source.read_bytes()
        data = {
            "contents": base64.b64encode(content).decode("ascii"),
            "contents_enc64": True,
        }
        if channel_type == "state" and target == "/init.sls":
            content.decode("utf-8")
        else:
            try:
                text = content.decode("utf-8")
                binary = bool(
                    re.search(r"[\x00-\x08\x0b\x0c\x0e-\x1f\ufffe\uffff]", text)
                )
            except UnicodeDecodeError:
                binary = True
            mode = definition.get(
                "mode", "0755" if source.stat().st_mode & 0o100 else "0644"
            )
            if not isinstance(mode, str) or not re.fullmatch(r"0?[0-7]{3}", mode):
                raise ValueError("Configuration mode must be an octal string.")
            data.update(
                binary=binary,
                permissions=mode[-3:],
                owner=definition.get("owner", "root"),
                group=definition.get("group", "root"),
            )
        result[target] = (content, data)
    return result


def _sync_configuration(client, session, checkout, source):
    environment = source.get("environment")
    channel = _slug(source["channel"])
    label = f"{_slug(environment)}-{channel}" if environment else channel
    channel_type = source.get("channel_type", "normal")
    if channel_type not in ("normal", "state"):
        raise ValueError("channel_type must be normal or state.")
    files = _config_files(checkout, source["files"], channel_type)
    host_ids, groups = _configuration_targets(client, session, source, label)
    config = client.configchannel
    known_channels = {entry["label"] for entry in config.listGlobals(session)}
    if label not in known_channels:
        config.create(session, label, label, "Managed from a Git source", channel_type)
    elif (
        config.getDetails(session, label)["configChannelType"]["label"] != channel_type
    ):
        raise ValueError("The existing configuration channel has a different type.")

    existing_files = {entry["path"] for entry in config.listFiles(session, label)}
    current = {
        entry["path"]: entry
        for entry in config.lookupFileInfo(
            session, label, sorted(existing_files & files.keys())
        )
    }
    for target, (content, data) in files.items():
        previous = current.get(target, {})
        init_sls = channel_type == "state" and target == "/init.sls"
        if _same_revision(previous, content, data, init_sls):
            continue
        if init_sls:
            config.updateInitSls(session, label, data)
        else:
            config.createOrUpdatePath(session, label, target, False, data)
    if host_ids:
        client.system.config.addChannels(session, host_ids, [label], False)
    for group in groups:
        client.systemgroup.subscribeConfigChannel(session, group, [label])


def _configuration_targets(client, session, source, label):
    hosts, groups = source.get("hosts", []), source.get("groups", [])
    if not isinstance(hosts, list) or not isinstance(groups, list):
        raise ValueError("hosts and groups must be arrays.")
    systems = (
        client.system.listSystems(session)
        if any(isinstance(host, str) for host in hosts)
        else []
    )
    host_ids = []
    for host in hosts:
        host_id = host
        if isinstance(host, str):
            matches = [system["id"] for system in systems if system["name"] == host]
            if len(matches) != 1:
                raise ValueError("Host must match exactly one Uyuni system: " + host)
            host_id = matches[0]
        if isinstance(host_id, bool) or not isinstance(host_id, int) or host_id <= 0:
            raise ValueError("Host must be a system name or positive system ID.")
        subscribed = client.system.config.listChannels(session, host_id)
        if host_id not in host_ids and not any(
            entry["label"] == label for entry in subscribed
        ):
            host_ids.append(host_id)
    missing_groups = []
    for group in dict.fromkeys(groups):
        subscribed = client.systemgroup.listAssignedConfigChannels(session, group)
        if not any(entry["label"] == label for entry in subscribed):
            missing_groups.append(group)
    return host_ids, missing_groups


def _same_revision(previous, content, data, init_sls):
    if not previous or previous.get("type") != ("sls" if init_sls else "file"):
        return False
    stored = previous.get("contents", "")
    stored = (
        base64.b64decode(stored)
        if previous.get("contents_enc64")
        else stored.encode("utf-8")
    )
    if stored != content:
        return False
    return init_sls or (
        str(previous.get("permissions_mode", "")).lstrip("0")
        == data["permissions"].lstrip("0")
        and all(previous.get(key) == data[key] for key in ("binary", "owner", "group"))
    )


def _sync_formula(checkout, source):
    formula = _slug(source["formula"])
    states = _source_path(checkout, source["states_path"])
    metadata = _source_path(checkout, source["metadata_path"])
    if not (states / "init.sls").is_file() or not (metadata / "form.yml").is_file():
        raise ValueError(
            "A Salt formula needs init.sls and form.yml in its selected directories."
        )

    destinations = []
    for root, directory in zip(_FORMULA_ROOTS, (states, metadata)):
        link = root / formula
        versions = root / ".uyuni-git" / formula
        if os.path.lexists(link) and (
            not link.is_symlink()
            or Path(os.readlink(link)).parent != versions.relative_to(root)
        ):
            raise ValueError("A formula already occupies " + str(link))
        version = sha256(
            (checkout.name + "/" + str(directory.relative_to(checkout))).encode()
        ).hexdigest()
        destinations.append((link, versions / version, directory))

    # Stage both trees before changing either of the paths Salt and Uyuni use.
    for link, version, directory in destinations:
        link.parent.mkdir(parents=True, exist_ok=True)
        for parent in (version.parent.parent, version.parent):
            parent.mkdir(exist_ok=True)
            parent.chmod(0o755)
        if not version.is_dir():
            with tempfile.TemporaryDirectory(dir=str(version.parent)) as temporary:
                tree = Path(temporary) / "tree"
                _copy_formula(directory, tree)
                tree.rename(version)

    published = []
    try:
        for link, version, _ in destinations:
            old_target = Path(os.readlink(link)) if link.is_symlink() else None
            new_target = version.relative_to(link.parent)
            if old_target != new_target:
                _publish_link(link, new_target)
                published.append((link, old_target))
    except OSError:
        for link, old_target in reversed(published):
            if old_target is None:
                link.unlink()
            else:
                _publish_link(link, old_target)
        raise


def _copy_formula(directory, tree):
    """Copy formula contents with permissions and labels for the Salt tree."""
    tree.mkdir()
    tree.chmod(0o755)
    # Creating files here inherits the destination's SELinux context.
    for source in directory.rglob("*"):
        target = tree / source.relative_to(directory)
        if source.is_dir():
            target.mkdir()
            target.chmod(0o755)
        else:
            shutil.copyfile(str(source), str(target))
            target.chmod(0o755 if source.stat().st_mode & 0o100 else 0o644)


def _publish_link(link, target):
    with tempfile.TemporaryDirectory(dir=str(link.parent)) as temporary:
        staged = Path(temporary) / "link"
        staged.symlink_to(target)
        staged.replace(link)
