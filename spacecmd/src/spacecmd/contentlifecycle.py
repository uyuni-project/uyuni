
import gettext

try:
    from xmlrpc import client as xmlrpclib
except ImportError:
    import xmlrpclib
from spacecmd.i18n import _N
from spacecmd.utils import *

translation = gettext.translation("spacecmd", fallback=True)
try:
    _ = translation.ugettext
except AttributeError:
    _ = translation.gettext



def help_contentlifecycle_listprojects(self):
    print(_("contentlifecycle_listprojects: List all Content Lifecycle Projects"))
    print(_("usage: contentlifecycle_listprojects"))


def do_contentlifecycle_listprojects(self, args, doreturn=False):
    projects = self.client.contentmanagement.listProjects(self.session)
    labels = [p.get("label") for p in projects]

    if doreturn:
        return labels
    if labels:
        print("\n".join(sorted(labels)))

    return None


def help_contentlifecycle_lookupproject(self):
    print(
        _("contentlifecycle_lookupproject: Show details of a Content Lifecycle Project")
    )
    print(_("usage: contentlifecycle_lookupproject <project_label>"))


def complete_contentlifecycle_lookupproject(self, text, line, beg, end):
    return tab_completer(self.do_contentlifecycle_listprojects("", True), text)


def do_contentlifecycle_lookupproject(self, args):
    arg_parser = get_argument_parser()

    
    (args, _options) = parse_command_arguments(args, arg_parser)

    if not args:
        self.help_contentlifecycle_lookupproject()
        return 1

    try:
        project = self.client.contentmanagement.lookupProject(self.session, args[0])
    except xmlrpclib.Fault:
        logging.error(_N("Could not find project '%s'") % args[0])
        return 1

    print(_("Label:       %s") % project.get("label"))
    print(_("Name:        %s") % project.get("name"))
    print(_("Description: %s") % (project.get("description") or ""))
    print(_("Org:         %s") % project.get("orgId"))

    return 0



def help_contentlifecycle_createproject(self):
    print(_("contentlifecycle_createproject: Create a Content Lifecycle Project"))
    print(
        _(
            """usage: contentlifecycle_createproject <options>

options:
  -l, --label        project label (required)
  -n, --name         project name (required)
  -d, --description  project description
"""
        )
    )


def do_contentlifecycle_createproject(self, args):
    arg_parser = get_argument_parser()
    arg_parser.add_argument("-l", "--label")
    arg_parser.add_argument("-n", "--name")
    arg_parser.add_argument("-d", "--description", default="")

    (args, options) = parse_command_arguments(args, arg_parser)

    if is_interactive(options):
        options.label = prompt_user(_("Label:"), noblank=True)
        options.name = prompt_user(_("Name:"), noblank=True)
        options.description = prompt_user(_("Description:"))
    else:
        if not options.label:
            logging.error(_N("A label is required"))
            return 1
        if not options.name:
            logging.error(_N("A name is required"))
            return 1

    try:
        self.client.contentmanagement.createProject(
            self.session,
            options.label,
            options.name,
            options.description,
        )
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to create project: %s") % exc.faultString)
        return 1

    return 0


####################


def help_contentlifecycle_deleteproject(self):
    print(_("contentlifecycle_deleteproject: Delete a Content Lifecycle Project"))
    print(_("usage: contentlifecycle_deleteproject <project_label>"))


def complete_contentlifecycle_deleteproject(self, text, line, beg, end):
    return tab_completer(self.do_contentlifecycle_listprojects("", True), text)


def do_contentlifecycle_deleteproject(self, args):
    arg_parser = get_argument_parser()

    # pylint: disable-next=unused-variable
    (args, _options) = parse_command_arguments(args, arg_parser)

    if not args:
        self.help_contentlifecycle_deleteproject()
        return 1

    if self.user_confirm(_("Delete project '%s' [y/N]:") % args[0]):
        try:
            self.client.contentmanagement.removeProject(self.session, args[0])
        except xmlrpclib.Fault as exc:
            logging.error(_N("Failed to delete project: %s") % exc.faultString)
            return 1

    return 0



def help_contentlifecycle_listenvironments(self):
    print(
        _(
            "contentlifecycle_listenvironments: List environments in a Content Lifecycle Project"
        )
    )
    print(_("usage: contentlifecycle_listenvironments <project_label>"))


def complete_contentlifecycle_listenvironments(self, text, line, beg, end):
    return tab_completer(self.do_contentlifecycle_listprojects("", True), text)


def do_contentlifecycle_listenvironments(self, args, doreturn=False):
    arg_parser = get_argument_parser()

    # pylint: disable-next=unused-variable
    (args, _options) = parse_command_arguments(args, arg_parser)

    if not args:
        self.help_contentlifecycle_listenvironments()
        return 1

    try:
        envs = self.client.contentmanagement.listProjectEnvironments(
            self.session, args[0]
        )
    except xmlrpclib.Fault:
        logging.error(_N("Could not find project '%s'") % args[0])
        return 1

    labels = [e.get("label") for e in envs]

    if doreturn:
        return labels
    if labels:
        print("\n".join(labels))
    else:
        print(_("No environments found"))

    return None



def help_contentlifecycle_createenvironment(self):
    print(
        _(
            "contentlifecycle_createenvironment: Create an environment in a Content Lifecycle Project"
        )
    )
    print(
        _(
            """usage: contentlifecycle_createenvironment <options>

options:
  -p, --project      project label (required)
  -l, --label        environment label (required)
  -n, --name         environment name (required)
  -d, --description  environment description
  --predecessor      label of the predecessor environment (optional)
"""
        )
    )


def complete_contentlifecycle_createenvironment(self, text, line, beg, end):
    return tab_completer(self.do_contentlifecycle_listprojects("", True), text)


def do_contentlifecycle_createenvironment(self, args):
    arg_parser = get_argument_parser()
    arg_parser.add_argument("-p", "--project")
    arg_parser.add_argument("-l", "--label")
    arg_parser.add_argument("-n", "--name")
    arg_parser.add_argument("-d", "--description", default="")
    arg_parser.add_argument("--predecessor", default="")

    (args, options) = parse_command_arguments(args, arg_parser)

    if is_interactive(options):
        options.project = prompt_user(_("Project label:"), noblank=True)
        options.label = prompt_user(_("Environment label:"), noblank=True)
        options.name = prompt_user(_("Environment name:"), noblank=True)
        options.description = prompt_user(_("Description:"))
        options.predecessor = prompt_user(
            _("Predecessor environment label (leave blank for first):")
        )
    else:
        if not options.project:
            logging.error(_N("A project label is required"))
            return 1
        if not options.label:
            logging.error(_N("An environment label is required"))
            return 1
        if not options.name:
            logging.error(_N("An environment name is required"))
            return 1

    try:
        self.client.contentmanagement.createEnvironment(
            self.session,
            options.project,
            options.predecessor,
            options.label,
            options.name,
            options.description,
        )
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to create environment: %s") % exc.faultString)
        return 1

    return 0


####################


def help_contentlifecycle_deleteenvironment(self):
    print(
        _(
            "contentlifecycle_deleteenvironment: Delete an environment from a Content Lifecycle Project"
        )
    )
    print(
        _(
            "usage: contentlifecycle_deleteenvironment <project_label> <environment_label>"
        )
    )


def complete_contentlifecycle_deleteenvironment(self, text, line, beg, end):
    if len(line.split(" ")) <= 2:
        return tab_completer(self.do_contentlifecycle_listprojects("", True), text)
    return None


def do_contentlifecycle_deleteenvironment(self, args):
    arg_parser = get_argument_parser()

    # pylint: disable-next=unused-variable
    (args, _options) = parse_command_arguments(args, arg_parser)

    if len(args) != 2:
        self.help_contentlifecycle_deleteenvironment()
        return 1

    project_label, env_label = args

    if self.user_confirm(
        _("Delete environment '%s' from project '%s' [y/N]:")
        % (env_label, project_label)
    ):
        try:
            self.client.contentmanagement.removeEnvironment(
                self.session, project_label, env_label
            )
        except xmlrpclib.Fault as exc:
            logging.error(_N("Failed to delete environment: %s") % exc.faultString)
            return 1

    return 0




def help_contentlifecycle_listsources(self):
    print(
        _(
            "contentlifecycle_listsources: List sources attached to a Content Lifecycle Project"
        )
    )
    print(_("usage: contentlifecycle_listsources <project_label>"))


def complete_contentlifecycle_listsources(self, text, line, beg, end):
    return tab_completer(self.do_contentlifecycle_listprojects("", True), text)


def do_contentlifecycle_listsources(self, args):
    arg_parser = get_argument_parser()

    # pylint: disable-next=unused-variable
    (args, _options) = parse_command_arguments(args, arg_parser)

    if not args:
        self.help_contentlifecycle_listsources()
        return 1

    try:
        sources = self.client.contentmanagement.listProjectSources(
            self.session, args[0]
        )
    except xmlrpclib.Fault:
        logging.error(_N("Could not find project '%s'") % args[0])
        return 1

    if sources:
        for src in sources:
            print(_("Type:  %s") % src.get("type"))
            print(
                _("Label: %s") % src.get("softwareChannelLabel", src.get("label", ""))
            )
            print(_("State: %s") % src.get("state"))
            print("")
    else:
        print(_("No sources found"))

    return 0



def help_contentlifecycle_attachsource(self):
    print(
        _(
            "contentlifecycle_attachsource: Attach a source to a Content Lifecycle Project"
        )
    )
    print(
        _(
            """usage: contentlifecycle_attachsource <options>

options:
  -p, --project  project label (required)
  -t, --type     source type, e.g. 'software' (required)
  -l, --label    source label, e.g. software channel label (required)
"""
        )
    )


def complete_contentlifecycle_attachsource(self, text, line, beg, end):
    return tab_completer(self.do_contentlifecycle_listprojects("", True), text)


def do_contentlifecycle_attachsource(self, args):
    arg_parser = get_argument_parser()
    arg_parser.add_argument("-p", "--project")
    arg_parser.add_argument("-t", "--type")
    arg_parser.add_argument("-l", "--label")

    (args, options) = parse_command_arguments(args, arg_parser)

    if is_interactive(options):
        options.project = prompt_user(_("Project label:"), noblank=True)
        options.type = prompt_user(_("Source type (e.g. software):"), noblank=True)
        options.label = prompt_user(_("Source label:"), noblank=True)
    else:
        if not options.project:
            logging.error(_N("A project label is required"))
            return 1
        if not options.type:
            logging.error(_N("A source type is required"))
            return 1
        if not options.label:
            logging.error(_N("A source label is required"))
            return 1

    try:
        self.client.contentmanagement.attachSource(
            self.session,
            options.project,
            options.type,
            options.label,
        )
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to attach source: %s") % exc.faultString)
        return 1

    return 0



def help_contentlifecycle_detachsource(self):
    print(
        _(
            "contentlifecycle_detachsource: Detach a source from a Content Lifecycle Project"
        )
    )
    print(
        _(
            """usage: contentlifecycle_detachsource <options>

options:
  -p, --project  project label (required)
  -t, --type     source type, e.g. 'software' (required)
  -l, --label    source label (required)
"""
        )
    )


def complete_contentlifecycle_detachsource(self, text, line, beg, end):
    return tab_completer(self.do_contentlifecycle_listprojects("", True), text)


def do_contentlifecycle_detachsource(self, args):
    arg_parser = get_argument_parser()
    arg_parser.add_argument("-p", "--project")
    arg_parser.add_argument("-t", "--type")
    arg_parser.add_argument("-l", "--label")

    (args, options) = parse_command_arguments(args, arg_parser)

    if is_interactive(options):
        options.project = prompt_user(_("Project label:"), noblank=True)
        options.type = prompt_user(_("Source type:"), noblank=True)
        options.label = prompt_user(_("Source label:"), noblank=True)
    else:
        if not options.project:
            logging.error(_N("A project label is required"))
            return 1
        if not options.type:
            logging.error(_N("A source type is required"))
            return 1
        if not options.label:
            logging.error(_N("A source label is required"))
            return 1

    try:
        self.client.contentmanagement.detachSource(
            self.session,
            options.project,
            options.type,
            options.label,
        )
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to detach source: %s") % exc.faultString)
        return 1

    return 0



def help_contentlifecycle_listfilters(self):
    print(_("contentlifecycle_listfilters: List all Content Lifecycle Filters"))
    print(_("usage: contentlifecycle_listfilters"))


def do_contentlifecycle_listfilters(self, args, doreturn=False):
    filters = self.client.contentmanagement.listFilters(self.session)

    if doreturn:
        return [str(f.get("id")) for f in filters]

    if filters:
        for flt in filters:
            print(_("ID:          %s") % flt.get("id"))
            print(_("Name:        %s") % flt.get("name"))
            print(_("Rule:        %s") % flt.get("rule"))
            print(_("Entity type: %s") % flt.get("entityType"))
            print("")
    else:
        print(_("No filters found"))

    return None



def help_contentlifecycle_listprojectfilters(self):
    print(
        _(
            "contentlifecycle_listprojectfilters: List filters attached to a Content Lifecycle Project"
        )
    )
    print(_("usage: contentlifecycle_listprojectfilters <project_label>"))


def complete_contentlifecycle_listprojectfilters(self, text, line, beg, end):
    return tab_completer(self.do_contentlifecycle_listprojects("", True), text)


def do_contentlifecycle_listprojectfilters(self, args):
    arg_parser = get_argument_parser()

    # pylint: disable-next=unused-variable
    (args, _options) = parse_command_arguments(args, arg_parser)

    if not args:
        self.help_contentlifecycle_listprojectfilters()
        return 1

    try:
        filters = self.client.contentmanagement.listProjectFilters(
            self.session, args[0]
        )
    except xmlrpclib.Fault:
        logging.error(_N("Could not find project '%s'") % args[0])
        return 1

    if filters:
        for pf in filters:
            flt = pf.get("filter", pf)
            print(_("ID:          %s") % flt.get("id"))
            print(_("Name:        %s") % flt.get("name"))
            print(_("Rule:        %s") % flt.get("rule"))
            print(_("Entity type: %s") % flt.get("entityType"))
            print(_("State:       %s") % pf.get("state", ""))
            print("")
    else:
        print(_("No filters attached to this project"))

    return 0


def help_contentlifecycle_attachfilter(self):
    print(
        _(
            "contentlifecycle_attachfilter: Attach a filter to a Content Lifecycle Project"
        )
    )
    print(_("usage: contentlifecycle_attachfilter <project_label> <filter_id>"))


def complete_contentlifecycle_attachfilter(self, text, line, beg, end):
    if len(line.split(" ")) <= 2:
        return tab_completer(self.do_contentlifecycle_listprojects("", True), text)
    return None


def do_contentlifecycle_attachfilter(self, args):
    arg_parser = get_argument_parser()

    # pylint: disable-next=unused-variable
    (args, _options) = parse_command_arguments(args, arg_parser)

    if len(args) != 2:
        self.help_contentlifecycle_attachfilter()
        return 1

    project_label = args[0]
    try:
        filter_id = int(args[1])
    except ValueError:
        logging.error(_N("Filter ID must be an integer"))
        return 1

    try:
        self.client.contentmanagement.attachFilter(
            self.session, project_label, filter_id
        )
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to attach filter: %s") % exc.faultString)
        return 1

    return 0




def help_contentlifecycle_detachfilter(self):
    print(
        _(
            "contentlifecycle_detachfilter: Detach a filter from a Content Lifecycle Project"
        )
    )
    print(_("usage: contentlifecycle_detachfilter <project_label> <filter_id>"))


def complete_contentlifecycle_detachfilter(self, text, line, beg, end):
    if len(line.split(" ")) <= 2:
        return tab_completer(self.do_contentlifecycle_listprojects("", True), text)
    return None


def do_contentlifecycle_detachfilter(self, args):
    arg_parser = get_argument_parser()

    # pylint: disable-next=unused-variable
    (args, _options) = parse_command_arguments(args, arg_parser)

    if len(args) != 2:
        self.help_contentlifecycle_detachfilter()
        return 1

    project_label = args[0]
    try:
        filter_id = int(args[1])
    except ValueError:
        logging.error(_N("Filter ID must be an integer"))
        return 1

    try:
        self.client.contentmanagement.detachFilter(
            self.session, project_label, filter_id
        )
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to detach filter: %s") % exc.faultString)
        return 1

    return 0




def help_contentlifecycle_buildproject(self):
    print(_("contentlifecycle_buildproject: Build a Content Lifecycle Project"))
    print(
        _(
            """usage: contentlifecycle_buildproject <options>

options:
  -p, --project  project label (required)
  -m, --message  build message (optional)
"""
        )
    )


def complete_contentlifecycle_buildproject(self, text, line, beg, end):
    return tab_completer(self.do_contentlifecycle_listprojects("", True), text)


def do_contentlifecycle_buildproject(self, args):
    arg_parser = get_argument_parser()
    arg_parser.add_argument("-p", "--project")
    arg_parser.add_argument("-m", "--message", default="")

    (args, options) = parse_command_arguments(args, arg_parser)

    if is_interactive(options):
        options.project = prompt_user(_("Project label:"), noblank=True)
        options.message = prompt_user(_("Build message (optional):"))
    else:
        if not options.project:
            logging.error(_N("A project label is required"))
            return 1

    try:
        if options.message:
            self.client.contentmanagement.buildProject(
                self.session, options.project, options.message
            )
        else:
            self.client.contentmanagement.buildProject(self.session, options.project)
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to build project: %s") % exc.faultString)
        return 1

    return 0



def help_contentlifecycle_promoteproject(self):
    print(
        _(
            "contentlifecycle_promoteproject: Promote a Content Lifecycle Project to the next environment"
        )
    )
    print(
        _("usage: contentlifecycle_promoteproject <project_label> <environment_label>")
    )


def complete_contentlifecycle_promoteproject(self, text, line, beg, end):
    if len(line.split(" ")) <= 2:
        return tab_completer(self.do_contentlifecycle_listprojects("", True), text)
    return None


def do_contentlifecycle_promoteproject(self, args):
    arg_parser = get_argument_parser()

    # pylint: disable-next=unused-variable
    (args, _options) = parse_command_arguments(args, arg_parser)

    if len(args) != 2:
        self.help_contentlifecycle_promoteproject()
        return 1

    project_label, env_label = args

    try:
        self.client.contentmanagement.promoteProject(
            self.session, project_label, env_label
        )
    except xmlrpclib.Fault as exc:
        logging.error(_N("Failed to promote project: %s") % exc.faultString)
        return 1

    return 0
