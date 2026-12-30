# pylint: disable=missing-module-docstring
#
# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: GPL-3.0-or-later

# NOTE: the 'self' variable is an instance of SpacewalkShell

# unused argument
# pylint: disable=W0613

# invalid function name
# pylint: disable=C0103

import base64
import gettext
import logging
import os
import re
from operator import itemgetter
from xmlrpc import client as xmlrpclib

from spacecmd.i18n import _N
from spacecmd.utils import (
    editor,
    filter_results,
    get_argument_parser,
    max_length,
    parse_command_arguments,
    parse_time_input,
    prompt_user,
    read_file,
    tab_completer,
)

translation = gettext.translation("spacecmd", fallback=True)
_ = translation.gettext


def tab_complete_actionchains(self, text):
    """Tab-complete action chain labels."""
    try:
        return tab_completer(self.do_actionchain_list("", True), text)
    except xmlrpclib.Fault:
        return []


def _resolve_system_ids(self, system_args):
    """Resolve SSM or system name/glob arguments into [(name, id), ...] pairs."""
    if not system_args:
        return []

    if re.match("ssm", system_args[0], re.I):
        systems = self.ssm.keys()
    else:
        systems = self.expand_systems(system_args)

    if not systems:
        logging.warning(_N("No systems selected"))
        return []

    resolved = []
    for system in sorted(systems):
        system_id = self.get_system_id(system)
        if system_id:
            resolved.append((system, system_id))
        else:
            logging.warning(_N("Could not find system ID for %s"), system)
    return resolved


def _resolve_package_ids(self, package_args):
    """Resolve package names/patterns or numeric IDs into a sorted ID list."""
    package_ids = set()
    all_names = None

    for item in package_args:
        if item.isdigit():
            package_ids.add(int(item))
            continue

        direct_ids = self.get_package_id(item)
        if direct_ids:
            package_ids.update(direct_ids)
            continue

        if all_names is None:
            all_names = self.get_package_names(True)

        matches = filter_results(all_names, [item], True)
        found = False
        for name in matches:
            matched_ids = self.get_package_id(name)
            if matched_ids:
                package_ids.update(matched_ids)
                found = True
        if not found:
            logging.warning(_N("No packages found matching %s"), item)

    return sorted(package_ids)


def _resolve_errata_ids(self, errata_args):
    """Resolve errata advisories/patterns or numeric IDs into a sorted ID list."""
    errata_ids = set()

    for item in errata_args:
        if item.isdigit():
            errata_ids.add(int(item))
            continue

        advisories = self.expand_errata([item])
        if not advisories:
            logging.warning(_N("No errata found matching %s"), item)
            continue

        for advisory in advisories:
            erratum_id = self.get_erratum_id(advisory)
            if erratum_id:
                errata_ids.add(erratum_id)
            else:
                logging.warning(_N("Could not resolve erratum %s"), advisory)

    return sorted(errata_ids)


def _add_simple_system_action(self, args, help_fn, rpc_method, action_noun):
    """Add a per-system action (reboot or apply highstate) to an action chain."""
    arg_parser = get_argument_parser()
    parsed_args, _options = parse_command_arguments(args, arg_parser)

    if len(parsed_args) < 2:
        help_fn()
        return 1

    chain_label = parsed_args[0]
    systems = _resolve_system_ids(self, parsed_args[1:])
    if not systems:
        return 1

    added = 0
    for system_name, system_id in systems:
        try:
            action_id = rpc_method(self.session, system_id, chain_label)
            print(
                _("Added %s (action ID %i) to '%s' for %s")
                % (action_noun, action_id, chain_label, system_name)
            )
            added += 1
        except xmlrpclib.Fault as exc:
            logging.error(
                _N("Failed to add %s for %s: %s"),
                action_noun,
                system_name,
                exc.faultString,
            )

    return 0 if added else 1


def _add_package_action(self, args, help_fn, rpc_method, action_noun):
    """Add a package action (install/remove/upgrade/verify) to an action chain."""
    arg_parser = get_argument_parser()
    parsed_args, _options = parse_command_arguments(args, arg_parser)

    if len(parsed_args) < 3:
        help_fn()
        return 1

    chain_label = parsed_args[0]
    systems = _resolve_system_ids(self, [parsed_args[1]])
    if not systems:
        return 1

    package_ids = _resolve_package_ids(self, parsed_args[2:])
    if not package_ids:
        logging.warning(_N("No valid packages resolved"))
        return 1

    added = 0
    for system_name, system_id in systems:
        try:
            action_id = rpc_method(
                self.session, system_id, package_ids, chain_label
            )
            print(
                _("Added %s (action ID %i) to '%s' for %s")
                % (action_noun, action_id, chain_label, system_name)
            )
            added += 1
        except xmlrpclib.Fault as exc:
            logging.error(
                _N("Failed to add %s for %s: %s"),
                action_noun,
                system_name,
                exc.faultString,
            )

    return 0 if added else 1


def _is_interactive_options(options):
    """Return True when no named CLI flags were passed."""
    return not any(
        val for key, val in options.__dict__.items() if key != "leftovers"
    )


def _parse_start_time(self, options):
    """Resolve --start-time interactively or from CLI flags."""
    if _is_interactive_options(options) and self.options.yes is not True:
        start_time = prompt_user(_("Start Time [now]:"))
        return parse_time_input(start_time)

    return parse_time_input(options.start_time or "now")


####################


def help_actionchain_list(self):
    print(_("actionchain_list: List available action chains"))
    print(_("usage: actionchain_list"))


def do_actionchain_list(self, args, doreturn=False):
    chains = self.client.actionchain.listChains(self.session)

    if doreturn:
        return sorted([c.get("label") for c in chains])

    if not chains:
        return None

    sorted_chains = sorted(chains, key=itemgetter("label"))
    label_len = max_length([c.get("label") for c in sorted_chains], minimum=12)

    print(
        "%s  %s"
        % (
            _("Action Chain").ljust(label_len),
            _("Entries"),
        )
    )
    print("%s  -------" % ("-" * label_len))

    for chain in sorted_chains:
        print(
            "%s  %s"
            % (
                chain.get("label").ljust(label_len),
                str(chain.get("entrycount", 0)).rjust(7),
            )
        )

    return None


####################


def help_actionchain_listactions(self):
    print(_("actionchain_listactions: List actions in an action chain"))
    print(_("usage: actionchain_listactions CHAIN"))


def complete_actionchain_listactions(self, text, line, beg, end):
    if len(line.split(" ")) == 2:
        return self.tab_complete_actionchains(text)
    return []


def do_actionchain_listactions(self, args, doreturn=False):
    arg_parser = get_argument_parser()
    parsed_args, _options = parse_command_arguments(args, arg_parser)

    if len(parsed_args) != 1:
        self.help_actionchain_listactions()
        return None if doreturn else 1

    chain_label = parsed_args[0]
    try:
        entries = self.client.actionchain.listChainActions(
            self.session, chain_label
        )
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to list actions: %s"), exc.faultString)
        return [] if doreturn else 1

    if doreturn:
        return entries

    if not entries:
        return 0

    type_len = max_length(
        [str(e.get("type") or "") for e in entries], minimum=10
    )
    label_len = max_length(
        [str(e.get("label") or "") for e in entries], minimum=10
    )

    print(
        "%s  %s  %s  %s  %s"
        % (
            _("ID").ljust(8),
            _("Type").ljust(type_len),
            _("Label").ljust(label_len),
            _("Earliest").ljust(20),
            _("Creator"),
        )
    )
    print(
        "%s  %s  %s  %s  -------"
        % ("-" * 8, "-" * type_len, "-" * label_len, "-" * 20)
    )

    for entry in entries:
        print(
            "%s  %s  %s  %s  %s"
            % (
                str(entry.get("id", "")).ljust(8),
                str(entry.get("type") or "").ljust(type_len),
                str(entry.get("label") or "").ljust(label_len),
                str(entry.get("earliest") or "").ljust(20),
                entry.get("cuid") or "",
            )
        )

    return 0


####################


def help_actionchain_create(self):
    print(_("actionchain_create: Create an action chain"))
    print(_("usage: actionchain_create [LABEL]"))


def do_actionchain_create(self, args):
    arg_parser = get_argument_parser()
    parsed_args, _options = parse_command_arguments(args, arg_parser)

    if len(parsed_args) > 1:
        self.help_actionchain_create()
        return 1

    if parsed_args:
        label = parsed_args[0]
    else:
        label = prompt_user(_("Label:"), noblank=True)

    try:
        chain_id = self.client.actionchain.createChain(self.session, label)
        print(_("Created action chain '%s' (ID %i)") % (label, chain_id))
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to create action chain: %s"), exc.faultString)
        return 1

    return 0


####################


def help_actionchain_delete(self):
    print(_("actionchain_delete: Delete action chains"))
    print(_("usage: actionchain_delete CHAIN ..."))


def complete_actionchain_delete(self, text, line, beg, end):
    return self.tab_complete_actionchains(text)


def do_actionchain_delete(self, args):
    arg_parser = get_argument_parser()
    parsed_args, _options = parse_command_arguments(args, arg_parser)

    if not parsed_args:
        self.help_actionchain_delete()
        return 1

    available = self.do_actionchain_list("", True)
    chains = filter_results(available, parsed_args)

    if not chains:
        logging.warning(_N("No action chains matched"))
        return 1

    print(_("Action Chains"))
    print("-------------")
    print("\n".join(sorted(chains)))

    if not self.user_confirm(_("Delete these action chains [y/N]:")):
        return 1

    errors = 0
    for chain in chains:
        try:
            self.client.actionchain.deleteChain(self.session, chain)
            logging.info(_N("Deleted action chain %s"), chain)
        except xmlrpclib.Fault as exc:
            logging.error(
                _N("Failed to delete action chain '%s': %s"),
                chain,
                exc.faultString,
            )
            errors += 1

    return 1 if errors else 0


####################


def help_actionchain_rename(self):
    print(_("actionchain_rename: Rename an action chain"))
    print(_("usage: actionchain_rename OLD_LABEL NEW_LABEL"))


def complete_actionchain_rename(self, text, line, beg, end):
    if len(line.split(" ")) == 2:
        return self.tab_complete_actionchains(text)
    return []


def do_actionchain_rename(self, args):
    arg_parser = get_argument_parser()
    parsed_args, _options = parse_command_arguments(args, arg_parser)

    if len(parsed_args) != 2:
        self.help_actionchain_rename()
        return 1

    old_label, new_label = parsed_args
    try:
        self.client.actionchain.renameChain(self.session, old_label, new_label)
        print(_("Renamed action chain '%s' to '%s'") % (old_label, new_label))
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to rename action chain: %s"), exc.faultString)
        return 1

    return 0


####################


def help_actionchain_removeaction(self):
    print(_("actionchain_removeaction: Remove actions from an action chain"))
    print(_("usage: actionchain_removeaction CHAIN ACTION_ID ..."))


def complete_actionchain_removeaction(self, text, line, beg, end):
    parts = line.split(" ")
    if len(parts) == 2:
        return self.tab_complete_actionchains(text)
    if len(parts) > 2:
        try:
            entries = self.do_actionchain_listactions(parts[1], True) or []
            return tab_completer([str(e.get("id")) for e in entries], text)
        except xmlrpclib.Fault:
            return []
    return []


def do_actionchain_removeaction(self, args):
    arg_parser = get_argument_parser()
    parsed_args, _options = parse_command_arguments(args, arg_parser)

    if len(parsed_args) < 2:
        self.help_actionchain_removeaction()
        return 1

    chain_label = parsed_args[0]
    action_ids = []
    for raw_id in parsed_args[1:]:
        try:
            action_ids.append(int(raw_id))
        except ValueError:
            logging.warning(_N('"%s" is not a valid action ID'), raw_id)

    if not action_ids:
        logging.warning(_N("No valid action IDs specified"))
        return 1

    if not self.user_confirm(
        _("Remove action(s) %s from '%s' [y/N]:")
        % (", ".join(str(aid) for aid in action_ids), chain_label)
    ):
        return 1

    removed = 0
    for action_id in action_ids:
        try:
            self.client.actionchain.removeAction(
                self.session, chain_label, action_id
            )
            removed += 1
        except xmlrpclib.Fault as exc:
            logging.error(
                _N("Failed to remove action %i from '%s': %s"),
                action_id,
                chain_label,
                exc.faultString,
            )

    print(_("Removed %i action(s) from '%s'") % (removed, chain_label))
    return 0 if removed == len(action_ids) else 1


####################


def help_actionchain_schedule(self):
    print(_("actionchain_schedule: Schedule an action chain"))
    print(_("""usage: actionchain_schedule [options] CHAIN

options:
  -s START_TIME
"""))


def complete_actionchain_schedule(self, text, line, beg, end):
    return self.tab_complete_actionchains(text)


def do_actionchain_schedule(self, args):
    arg_parser = get_argument_parser()
    arg_parser.add_argument("-s", "--start-time")
    parsed_args, options = parse_command_arguments(args, arg_parser)

    if len(parsed_args) != 1:
        self.help_actionchain_schedule()
        return 1

    chain_label = parsed_args[0]
    start_time = _parse_start_time(self, options)

    print(_("Action Chain: %s") % chain_label)
    print(_("Start Time:   %s") % start_time)

    if not self.user_confirm(_("Schedule this action chain [y/N]:")):
        return 1

    try:
        self.client.actionchain.scheduleChain(
            self.session, chain_label, start_time
        )
        print(_("Scheduled action chain '%s'") % chain_label)
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to schedule action chain: %s"), exc.faultString)
        return 1

    return 0


####################


def help_actionchain_addreboot(self):
    print(_("actionchain_addreboot: Add a system reboot to an action chain"))
    print(_("usage: actionchain_addreboot CHAIN <SYSTEMS>"))
    print("")
    print(self.HELP_SYSTEM_OPTS)


def complete_actionchain_addreboot(self, text, line, beg, end):
    if len(line.split(" ")) == 2:
        return self.tab_complete_actionchains(text)
    return self.tab_complete_systems(text)


def do_actionchain_addreboot(self, args):
    return _add_simple_system_action(
        self,
        args,
        self.help_actionchain_addreboot,
        self.client.actionchain.addSystemReboot,
        "system reboot",
    )


####################


def help_actionchain_addapplyhighstate(self):
    print(
        _(
            "actionchain_addapplyhighstate: Add a Salt highstate to an action chain"
        )
    )
    print(_("usage: actionchain_addapplyhighstate CHAIN <SYSTEMS>"))
    print("")
    print(self.HELP_SYSTEM_OPTS)


def complete_actionchain_addapplyhighstate(self, text, line, beg, end):
    if len(line.split(" ")) == 2:
        return self.tab_complete_actionchains(text)
    return self.tab_complete_systems(text)


def do_actionchain_addapplyhighstate(self, args):
    return _add_simple_system_action(
        self,
        args,
        self.help_actionchain_addapplyhighstate,
        self.client.actionchain.addApplyHighstate,
        "apply highstate",
    )


####################


def help_actionchain_adderrata(self):
    print(_("actionchain_adderrata: Add errata updates to an action chain"))
    print(_("""usage: actionchain_adderrata [options] CHAIN <SYSTEMS> <ERRATA ...>

options:
  -r, --only-relevant
"""))
    print(self.HELP_SYSTEM_OPTS)


def complete_actionchain_adderrata(self, text, line, beg, end):
    parts = line.split(" ")
    if len(parts) == 2:
        return self.tab_complete_actionchains(text)
    if len(parts) == 3:
        return self.tab_complete_systems(text)
    return self.tab_complete_errata(text)


def do_actionchain_adderrata(self, args):
    arg_parser = get_argument_parser()
    arg_parser.add_argument("-r", "--only-relevant", action="store_true")
    parsed_args, options = parse_command_arguments(args, arg_parser)

    if len(parsed_args) < 3:
        self.help_actionchain_adderrata()
        return 1

    chain_label = parsed_args[0]
    systems = _resolve_system_ids(self, [parsed_args[1]])
    if not systems:
        return 1

    errata_ids = _resolve_errata_ids(self, parsed_args[2:])
    if not errata_ids:
        logging.warning(_N("No valid errata resolved"))
        return 1

    system_ids = [sid for _, sid in systems]
    try:
        if options.only_relevant:
            action_id = self.client.actionchain.addErrataUpdate(
                self.session, system_ids, errata_ids, chain_label, True
            )
        else:
            action_id = self.client.actionchain.addErrataUpdate(
                self.session, system_ids, errata_ids, chain_label
            )
        print(
            _("Added errata update (action ID %i) to '%s'")
            % (action_id, chain_label)
        )
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to add errata update: %s"), exc.faultString)
        return 1

    return 0


####################


def help_actionchain_addpackageinstall(self):
    print(
        _(
            "actionchain_addpackageinstall: Add package installation to an action chain"
        )
    )
    print(
        _("usage: actionchain_addpackageinstall CHAIN <SYSTEM> <PACKAGE ...>")
    )
    print("")
    print(self.HELP_SYSTEM_OPTS)


def complete_actionchain_addpackageinstall(self, text, line, beg, end):
    parts = line.split(" ")
    if len(parts) == 2:
        return self.tab_complete_actionchains(text)
    if len(parts) == 3:
        return self.tab_complete_systems(text)
    return tab_completer(self.get_package_names(True), text)


def do_actionchain_addpackageinstall(self, args):
    return _add_package_action(
        self,
        args,
        self.help_actionchain_addpackageinstall,
        self.client.actionchain.addPackageInstall,
        "package install",
    )


####################


def help_actionchain_addpackageremove(self):
    print(
        _(
            "actionchain_addpackageremove: Add package removal to an action chain"
        )
    )
    print(
        _("usage: actionchain_addpackageremove CHAIN <SYSTEM> <PACKAGE ...>")
    )
    print("")
    print(self.HELP_SYSTEM_OPTS)


def complete_actionchain_addpackageremove(self, text, line, beg, end):
    return self.complete_actionchain_addpackageinstall(text, line, beg, end)


def do_actionchain_addpackageremove(self, args):
    return _add_package_action(
        self,
        args,
        self.help_actionchain_addpackageremove,
        self.client.actionchain.addPackageRemoval,
        "package removal",
    )


####################


def help_actionchain_addpackageupgrade(self):
    print(
        _(
            "actionchain_addpackageupgrade: Add package upgrade to an action chain"
        )
    )
    print(
        _("usage: actionchain_addpackageupgrade CHAIN <SYSTEM> <PACKAGE ...>")
    )
    print("")
    print(self.HELP_SYSTEM_OPTS)


def complete_actionchain_addpackageupgrade(self, text, line, beg, end):
    return self.complete_actionchain_addpackageinstall(text, line, beg, end)


def do_actionchain_addpackageupgrade(self, args):
    return _add_package_action(
        self,
        args,
        self.help_actionchain_addpackageupgrade,
        self.client.actionchain.addPackageUpgrade,
        "package upgrade",
    )


####################


def help_actionchain_addpackageverify(self):
    print(
        _(
            "actionchain_addpackageverify: Add package verification to an action chain"
        )
    )
    print(_("usage: actionchain_addpackageverify CHAIN <SYSTEM> <PACKAGE ...>"))
    print("")
    print(self.HELP_SYSTEM_OPTS)


def complete_actionchain_addpackageverify(self, text, line, beg, end):
    return self.complete_actionchain_addpackageinstall(text, line, beg, end)


def do_actionchain_addpackageverify(self, args):
    return _add_package_action(
        self,
        args,
        self.help_actionchain_addpackageverify,
        self.client.actionchain.addPackageVerify,
        "package verification",
    )


####################


def help_actionchain_addscript(self):
    print(_("actionchain_addscript: Add a remote script to an action chain"))
    print(_("""usage: actionchain_addscript [options] CHAIN <SYSTEMS>

options:
  -u USER
  -g GROUP
  -t TIMEOUT
  -l LABEL
  -f FILE
"""))
    print(self.HELP_SYSTEM_OPTS)


def complete_actionchain_addscript(self, text, line, beg, end):
    if len(line.split(" ")) == 2:
        return self.tab_complete_actionchains(text)
    return self.tab_complete_systems(text)


def do_actionchain_addscript(self, args):
    arg_parser = get_argument_parser()
    arg_parser.add_argument("-u", "--user")
    arg_parser.add_argument("-g", "--group")
    arg_parser.add_argument("-t", "--timeout")
    arg_parser.add_argument("-l", "--label")
    arg_parser.add_argument("-f", "--file")
    parsed_args, options = parse_command_arguments(args, arg_parser)

    if len(parsed_args) < 2:
        self.help_actionchain_addscript()
        return 1

    chain_label = parsed_args[0]
    systems = _resolve_system_ids(self, parsed_args[1:])
    if not systems:
        return 1

    keep_script_file = True
    if _is_interactive_options(options):
        user = prompt_user(_("User [root]:")) or "root"
        group = prompt_user(_("Group [root]:")) or "root"
        try:
            raw_timeout = prompt_user(_("Timeout (in seconds) [600]:"))
            timeout = int(raw_timeout) if raw_timeout else 600
        except ValueError:
            logging.error(_N("Invalid timeout"))
            return 1
        label = prompt_user(_("Label/Short Description [default]:")) or None
        script_file = prompt_user(_("Script File [create]:"))
        if script_file:
            script_contents = read_file(os.path.abspath(script_file))
        else:
            script_contents, script_file = editor("#!/bin/bash")
            keep_script_file = False
        if not script_contents:
            logging.error(_N("No script provided"))
            return 1
    else:
        user = options.user or "root"
        group = options.group or "root"
        label = options.label or None
        try:
            timeout = int(options.timeout) if options.timeout else 600
        except ValueError:
            logging.error(_N("Invalid timeout"))
            return 1
        if not options.file:
            logging.error(_N("A script file is required"))
            return 1
        script_file = options.file
        script_contents = read_file(script_file)

    encoded_script = base64.b64encode(script_contents.encode("utf-8")).decode(
        "utf-8"
    )

    added = 0
    for system_name, system_id in systems:
        try:
            if label:
                action_id = self.client.actionchain.addScriptRun(
                    self.session,
                    system_id,
                    chain_label,
                    label,
                    user,
                    group,
                    timeout,
                    encoded_script,
                )
            else:
                action_id = self.client.actionchain.addScriptRun(
                    self.session,
                    system_id,
                    chain_label,
                    user,
                    group,
                    timeout,
                    encoded_script,
                )
            print(
                _("Added script run (action ID %i) to '%s' for %s")
                % (action_id, chain_label, system_name)
            )
            added += 1
        except xmlrpclib.Fault as exc:
            logging.error(
                _N("Failed to add script run for %s: %s"),
                system_name,
                exc.faultString,
            )

    if not keep_script_file and script_file:
        try:
            os.remove(script_file)
        except OSError as exc:
            logging.warning(
                _N("Could not remove temporary file %s: %s"),
                script_file,
                str(exc),
            )

    return 0 if added else 1


####################


def help_actionchain_addconfigdeploy(self):
    print(
        _(
            "actionchain_addconfigdeploy: Add configuration deployment to an "
            "action chain"
        )
    )
    print(_("""usage: actionchain_addconfigdeploy [options] CHAIN <SYSTEMS>

options:
  -c CHANNEL
  -p FILE_PATH
  -r REVISION
"""))
    print(self.HELP_SYSTEM_OPTS)


def complete_actionchain_addconfigdeploy(self, text, line, beg, end):
    if len(line.split(" ")) == 2:
        return self.tab_complete_actionchains(text)
    return self.tab_complete_systems(text)


def do_actionchain_addconfigdeploy(self, args):
    arg_parser = get_argument_parser()
    arg_parser.add_argument("-c", "--channel")
    arg_parser.add_argument("-p", "--path")
    arg_parser.add_argument("-r", "--revision")
    parsed_args, options = parse_command_arguments(args, arg_parser)

    if len(parsed_args) < 2:
        self.help_actionchain_addconfigdeploy()
        return 1

    chain_label = parsed_args[0]
    systems = _resolve_system_ids(self, parsed_args[1:])
    if not systems:
        return 1

    channel = options.channel
    file_path = options.path
    revision = options.revision

    if _is_interactive_options(options):
        if not channel:
            channel = prompt_user(_("Configuration Channel:"), noblank=True)
        if not file_path:
            file_path = prompt_user(_("File Path:"), noblank=True)
        if not revision:
            revision = prompt_user(_("Revision [latest]:")) or None

    if not channel or not file_path:
        logging.error(_N("Configuration channel and file path are required"))
        return 1

    if revision is not None:
        try:
            revision = int(revision)
        except ValueError:
            logging.error(_N("Invalid revision: %s"), revision)
            return 1
    else:
        details = self.client.configchannel.lookupFileInfo(
            self.session, channel, [file_path]
        )
        if not details:
            logging.error(
                _N("Could not find '%s' in configuration channel '%s'"),
                file_path,
                channel,
            )
            return 1
        revision = details[0].get("revision")

    specifiers = [
        {
            "channelLabel": channel,
            "filePath": file_path,
            "revision": revision,
        }
    ]

    added = 0
    for system_name, system_id in systems:
        try:
            self.client.actionchain.addConfigurationDeployment(
                self.session, chain_label, system_id, specifiers
            )
            print(
                _("Added configuration deployment to '%s' for %s")
                % (chain_label, system_name)
            )
            added += 1
        except xmlrpclib.Fault as exc:
            logging.error(
                _N("Failed to add configuration deployment for %s: %s"),
                system_name,
                exc.faultString,
            )

    return 0 if added else 1
