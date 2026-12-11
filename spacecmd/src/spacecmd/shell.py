# pylint: disable=missing-module-docstring
#
# SPDX-License-Identifier: GPL-3.0-or-later
#
# This program is free software; you can redistribute it and/or modify
# it under the terms of the GNU General Public License as published by
# the Free Software Foundation; either version 3 of the License, or
# (at your option) any later version.
#
# This program is distributed in the hope that it will be useful,
# but WITHOUT ANY WARRANTY; without even the implied warranty of
# MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
# GNU General Public License for more details.
#
# You should have received a copy of the GNU General Public License
# along with this program; if not, write to the Free Software
# Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Copyright 2013 Aron Parsons <aronparsons@gmail.com>
#

# NOTE: the 'self' variable is an instance of SpacewalkShell

# wildcard import
# pylint: disable=W0401,W0614

# unused argument
# pylint: disable=W0613

# invalid function name
# pylint: disable=C0103

# use of exec
# pylint: disable=W0122

import atexit
import gettext
import logging
import os
import readline
import re
import shlex
import sys
from cmd import Cmd
from spacecmd.i18n import _N
from spacecmd.utils import *

translation = gettext.translation("spacecmd", fallback=True)
try:
    _ = translation.ugettext
except AttributeError:
    _ = translation.gettext


class UnknownCallException(Exception):

    def __init__(self):
        Exception.__init__(self)


# pylint: disable-next=missing-class-docstring
class SpacewalkShell(Cmd):
    __module_list = [
        "activationkey",
        "configchannel",
        "cryptokey",
        "custominfo",
        "distribution",
        "errata",
        "filepreservation",
        "group",
        "kickstart",
        "misc",
        "org",
        "package",
        "proxy",
        "repo",
        "report",
        "schedule",
        "snippet",
        "softwarechannel",
        "ssm",
        "api",
        "system",
        "user",
        "utils",
        "scap",
    ]
    if sys.version_info >= (3, 6):
        __module_list.append("gitsource")

    # a SyntaxError is thrown if we don't wrap this in an 'exec'
    for module in __module_list:
        # pylint: disable-next=consider-using-f-string
        exec("from spacecmd.%s import *" % module)

    # maximum length of history file
    HISTORY_LENGTH = 1024

    cmdqueue = []
    completekey = "tab"
    stdout = sys.stdout
    prompt_template = "spacecmd {SSM:##}> "
    current_line = ""

    # do nothing on an empty line
    # pylint: disable-next=unnecessary-lambda-assignment
    emptyline = lambda self: None

    def __init__(self, options, conf_dir, config_parser):
        Cmd.__init__(self)

        self.session = ""
        self.current_user = ""
        self.server = ""
        self.ssm = {}
        self.config = {}

        self.postcmd(False, "")

        # make the options available everywhere
        self.options = options

        # make the configuration file available everywhere
        self.config_parser = config_parser

        # this is used when loading and saving caches
        self.conf_dir = conf_dir

        self.history_file = os.path.join(self.conf_dir, "history")

        try:
            # don't split on hyphens or colons during tab completion
            newdelims = readline.get_completer_delims()
            newdelims = re.sub(r"[:\-/]", "", newdelims)
            readline.set_completer_delims(newdelims)

            if not options.nohistory:
                try:
                    if os.path.isfile(self.history_file):
                        readline.read_history_file(self.history_file)

                    readline.set_history_length(self.HISTORY_LENGTH)

                    # always write the history file on exit
                    atexit.register(readline.write_history_file, self.history_file)
                except IOError:
                    logging.error(_N("Could not read history file"))
        # pylint: disable=broad-except
        except Exception as exc:
            logging.error(_N("Exception occurred: %s"), exc)
            sys.exit(1)

    # handle shell exits and history substitution
    def precmd(self, line):
        # disable too-many-return-statements warning
        # pylint: disable=R0911

        # remove leading/trailing whitespace
        line = line.strip()

        # don't do anything on empty lines
        if line == "":
            return ""

        # terminate the shell
        if re.match("quit|exit|eof", line, re.I):
            print("")
            sys.exit(0)

        # don't attempt to login for some commands
        if re.match("help|login|logout|history|clear", line, re.I):
            # login required for clear_caches or it fails with:
            # "SpacewalkShell instance has no attribute 'system_cache_file'"
            if not re.match("clear_caches", line, re.I):
                return line

        # Handle initial org and user creation
        # Get 'self.client' object without login or session caching
        if re.match("org_createfirst", line, re.I):
            self.do_login("")
            return line

        # login before attempting to run a command
        if not self.session:
            # disable no-member error message
            # pylint: disable=E1101
            self.do_login("")
            if self.session == "":
                return ""

        parts = shlex.split(line)

        if parts:
            command = parts[0]
        else:
            return ""

        # print(the help message for a command if the user passed --help)
        if "--help" in parts or "-h" in parts:
            # pylint: disable-next=consider-using-f-string
            return "help %s" % command

        # should we look for an item in the history?
        if command[0] != "!" or len(command) < 2:
            return line

        # remove the '!*' line from the history
        # disable no-member error message
        # pylint: disable=E1101
        self.remove_last_history_item()

        history_match = False

        if command[1] == "!":
            # repeat the last command
            line = readline.get_history_item(readline.get_current_history_length())
            if line:
                history_match = True
            else:
                logging.warning(_N("%s: event not found"), command)
                return ""

        # attempt to find a numbered history item
        if not history_match:
            try:
                number = int(command[1:])
                line = readline.get_history_item(number)
                if line:
                    history_match = True
                else:
                    # pylint: disable-next=broad-exception-raised
                    raise Exception
            except IndexError:
                pass
            except ValueError:
                pass

        # attempt to match the beginning of the string with a history item
        if not history_match:
            history_range = range(1, readline.get_current_history_length())
            history_range.reverse()

            for i in history_range:
                item = readline.get_history_item(i)
                if re.match(command[1:], item):
                    line = item
                    history_match = True
                    break

        # append the arguments to the substituted command
        if history_match:
            if parts[1:]:
                for arg in parts[1:]:
                    # pylint: disable-next=consider-using-f-string
                    line += " '%s'" % arg

            readline.add_history(line)
            print(line)
            return line
        else:
            logging.warning(_N("%s: event not found"), command)
            return ""

    # update the prompt with the SSM size
    # pylint: disable=arguments-differ
    # pylint: disable-next=arguments-renamed,arguments-renamed
    def postcmd(self, cmdresult, cmd):
        logging.debug("command=%s, return_value=%s", cmd, repr(cmdresult))
        self.prompt = self.prompt_template.replace("##", str(len(self.ssm)))

    def default(self, line):
        Cmd.default(self, line)
        raise UnknownCallException
