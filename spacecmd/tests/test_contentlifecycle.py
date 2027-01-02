

from unittest.mock import MagicMock, patch

# pylint: disable-next=unused-import
from helpers import shell, assert_expect
import spacecmd.contentlifecycle


class TestSCContentLifecycle:
  
    def test_listprojects_noreturn(self, shell):
        """
        Test do_contentlifecycle_listprojects without data return.
        """
        shell.client.contentmanagement.listProjects = MagicMock(
            return_value=[
                {"label": "project-b"},
                {"label": "project-a"},
            ]
        )
        mprint = MagicMock()
        with patch("spacecmd.contentlifecycle.print", mprint):
            out = spacecmd.contentlifecycle.do_contentlifecycle_listprojects(
                shell, "", doreturn=False
            )

        assert shell.client.contentmanagement.listProjects.called
        assert mprint.called
        assert out is None
        assert_expect(mprint.call_args_list, "project-a\nproject-b")

    # pylint: disable-next=redefined-outer-name
    def test_listprojects_return(self, shell):
        """
        Test do_contentlifecycle_listprojects with data return.
        """
        shell.client.contentmanagement.listProjects = MagicMock(
            return_value=[
                {"label": "project-b"},
                {"label": "project-a"},
            ]
        )
        mprint = MagicMock()
        with patch("spacecmd.contentlifecycle.print", mprint):
            out = spacecmd.contentlifecycle.do_contentlifecycle_listprojects(
                shell, "", doreturn=True
            )

        assert not mprint.called
        assert out == ["project-b", "project-a"]


    def test_lookupproject_noargs(self, shell):
        """
        Test do_contentlifecycle_lookupproject with no arguments.
        """
        mprint = MagicMock()
        with patch("spacecmd.contentlifecycle.print", mprint):
            out = spacecmd.contentlifecycle.do_contentlifecycle_lookupproject(shell, "")

        assert out == 1
        assert not shell.client.contentmanagement.lookupProject.called

    # pylint: disable-next=redefined-outer-name
    def test_lookupproject_found(self, shell):
        """
        Test do_contentlifecycle_lookupproject with a valid project.
        """
        shell.client.contentmanagement.lookupProject = MagicMock(
            return_value={
                "label": "my-project",
                "name": "My Project",
                "description": "A test project",
                "orgId": 1,
            }
        )
        mprint = MagicMock()
        with patch("spacecmd.contentlifecycle.print", mprint):
            out = spacecmd.contentlifecycle.do_contentlifecycle_lookupproject(
                shell, "my-project"
            )

        assert out == 0
        assert shell.client.contentmanagement.lookupProject.called


    def test_createproject_no_label(self, shell):
        """
        Test do_contentlifecycle_createproject with missing label.
        """
        out = spacecmd.contentlifecycle.do_contentlifecycle_createproject(
            shell, "--name 'Test'"
        )
        assert out == 1
        assert not shell.client.contentmanagement.createProject.called

    # pylint: disable-next=redefined-outer-name
    def test_createproject_no_name(self, shell):
        """
        Test do_contentlifecycle_createproject with missing name.
        """
        out = spacecmd.contentlifecycle.do_contentlifecycle_createproject(
            shell, "--label test-label"
        )
        assert out == 1
        assert not shell.client.contentmanagement.createProject.called

    # pylint: disable-next=redefined-outer-name
    def test_createproject_success(self, shell):
        """
        Test do_contentlifecycle_createproject with valid args.
        """
        shell.client.contentmanagement.createProject = MagicMock(return_value={})
        out = spacecmd.contentlifecycle.do_contentlifecycle_createproject(
            shell, "--label my-proj --name 'My Project' --description 'desc'"
        )
        assert out == 0
        assert shell.client.contentmanagement.createProject.called
        call_args = shell.client.contentmanagement.createProject.call_args[0]
        assert call_args[1] == "my-proj"
        assert call_args[2] == "My Project"


    def test_deleteproject_noargs(self, shell):
        """
        Test do_contentlifecycle_deleteproject with no arguments.
        """
        out = spacecmd.contentlifecycle.do_contentlifecycle_deleteproject(shell, "")
        assert out == 1
        assert not shell.client.contentmanagement.removeProject.called

    # pylint: disable-next=redefined-outer-name
    def test_deleteproject_confirmed(self, shell):
        """
        Test do_contentlifecycle_deleteproject when user confirms.
        """
        shell.user_confirm = MagicMock(return_value=True)
        shell.client.contentmanagement.removeProject = MagicMock(return_value=1)
        out = spacecmd.contentlifecycle.do_contentlifecycle_deleteproject(
            shell, "my-proj"
        )
        assert out == 0
        assert shell.client.contentmanagement.removeProject.called

    # pylint: disable-next=redefined-outer-name
    def test_deleteproject_declined(self, shell):
        """
        Test do_contentlifecycle_deleteproject when user declines.
        """
        shell.user_confirm = MagicMock(return_value=False)
        shell.client.contentmanagement.removeProject = MagicMock(return_value=1)
        out = spacecmd.contentlifecycle.do_contentlifecycle_deleteproject(
            shell, "my-proj"
        )
        assert out == 0
        assert not shell.client.contentmanagement.removeProject.called


    def test_listenvironments_noargs(self, shell):
        """
        Test do_contentlifecycle_listenvironments with no arguments.
        """
        out = spacecmd.contentlifecycle.do_contentlifecycle_listenvironments(shell, "")
        assert out == 1
        assert not shell.client.contentmanagement.listProjectEnvironments.called

    # pylint: disable-next=redefined-outer-name
    def test_listenvironments_found(self, shell):
        """
        Test do_contentlifecycle_listenvironments with environments.
        """
        shell.client.contentmanagement.listProjectEnvironments = MagicMock(
            return_value=[
                {"label": "dev"},
                {"label": "test"},
                {"label": "prod"},
            ]
        )
        mprint = MagicMock()
        with patch("spacecmd.contentlifecycle.print", mprint):
            out = spacecmd.contentlifecycle.do_contentlifecycle_listenvironments(
                shell, "my-proj"
            )

        assert out is None
        assert shell.client.contentmanagement.listProjectEnvironments.called
        assert mprint.called

    # pylint: disable-next=redefined-outer-name
    def test_listenvironments_return(self, shell):
        """
        Test do_contentlifecycle_listenvironments with doreturn=True.
        """
        shell.client.contentmanagement.listProjectEnvironments = MagicMock(
            return_value=[
                {"label": "dev"},
                {"label": "prod"},
            ]
        )
        out = spacecmd.contentlifecycle.do_contentlifecycle_listenvironments(
            shell, "my-proj", doreturn=True
        )
        assert out == ["dev", "prod"]


    def test_createenvironment_missing_project(self, shell):
        """
        Test do_contentlifecycle_createenvironment without project label.
        """
        out = spacecmd.contentlifecycle.do_contentlifecycle_createenvironment(
            shell, "--label dev --name Dev"
        )
        assert out == 1
        assert not shell.client.contentmanagement.createEnvironment.called

    # pylint: disable-next=redefined-outer-name
    def test_createenvironment_success(self, shell):
        """
        Test do_contentlifecycle_createenvironment with valid args.
        """
        shell.client.contentmanagement.createEnvironment = MagicMock(return_value={})
        out = spacecmd.contentlifecycle.do_contentlifecycle_createenvironment(
            shell, "--project my-proj --label dev --name Development"
        )
        assert out == 0
        assert shell.client.contentmanagement.createEnvironment.called
        call_args = shell.client.contentmanagement.createEnvironment.call_args[0]
        assert call_args[1] == "my-proj"
        assert call_args[3] == "dev"

    def test_deleteenvironment_wrong_args(self, shell):
        """
        Test do_contentlifecycle_deleteenvironment with wrong number of args.
        """
        out = spacecmd.contentlifecycle.do_contentlifecycle_deleteenvironment(
            shell, "only-one-arg"
        )
        assert out == 1

    # pylint: disable-next=redefined-outer-name
    def test_deleteenvironment_confirmed(self, shell):
        """
        Test do_contentlifecycle_deleteenvironment when user confirms.
        """
        shell.user_confirm = MagicMock(return_value=True)
        shell.client.contentmanagement.removeEnvironment = MagicMock(return_value=1)
        out = spacecmd.contentlifecycle.do_contentlifecycle_deleteenvironment(
            shell, "my-proj dev"
        )
        assert out == 0
        assert shell.client.contentmanagement.removeEnvironment.called


    def test_attachsource_success(self, shell):
        """
        Test do_contentlifecycle_attachsource with valid args.
        """
        shell.client.contentmanagement.attachSource = MagicMock(return_value={})
        out = spacecmd.contentlifecycle.do_contentlifecycle_attachsource(
            shell, "--project my-proj --type software --label base-channel"
        )
        assert out == 0
        assert shell.client.contentmanagement.attachSource.called
        call_args = shell.client.contentmanagement.attachSource.call_args[0]
        assert call_args[1] == "my-proj"
        assert call_args[2] == "software"
        assert call_args[3] == "base-channel"

    # pylint: disable-next=redefined-outer-name
    def test_attachsource_missing_type(self, shell):
        """
        Test do_contentlifecycle_attachsource with missing type.
        """
        out = spacecmd.contentlifecycle.do_contentlifecycle_attachsource(
            shell, "--project my-proj --label base-channel"
        )
        assert out == 1

    # pylint: disable-next=redefined-outer-name
    def test_detachsource_success(self, shell):
        """
        Test do_contentlifecycle_detachsource with valid args.
        """
        shell.client.contentmanagement.detachSource = MagicMock(return_value=1)
        out = spacecmd.contentlifecycle.do_contentlifecycle_detachsource(
            shell, "--project my-proj --type software --label base-channel"
        )
        assert out == 0
        assert shell.client.contentmanagement.detachSource.called


    def test_listfilters_noreturn(self, shell):
        """
        Test do_contentlifecycle_listfilters without data return.
        """
        shell.client.contentmanagement.listFilters = MagicMock(
            return_value=[
                {
                    "id": 1,
                    "name": "filter-one",
                    "rule": "deny",
                    "entityType": "package",
                },
                {
                    "id": 2,
                    "name": "filter-two",
                    "rule": "allow",
                    "entityType": "erratum",
                },
            ]
        )
        mprint = MagicMock()
        with patch("spacecmd.contentlifecycle.print", mprint):
            out = spacecmd.contentlifecycle.do_contentlifecycle_listfilters(
                shell, "", doreturn=False
            )

        assert shell.client.contentmanagement.listFilters.called
        assert out is None

    # pylint: disable-next=redefined-outer-name
    def test_listfilters_return(self, shell):
        """
        Test do_contentlifecycle_listfilters with data return.
        """
        shell.client.contentmanagement.listFilters = MagicMock(
            return_value=[
                {
                    "id": 1,
                    "name": "filter-one",
                    "rule": "deny",
                    "entityType": "package",
                },
                {
                    "id": 2,
                    "name": "filter-two",
                    "rule": "allow",
                    "entityType": "erratum",
                },
            ]
        )
        out = spacecmd.contentlifecycle.do_contentlifecycle_listfilters(
            shell, "", doreturn=True
        )
        assert out == ["1", "2"]


    def test_attachfilter_success(self, shell):
        """
        Test do_contentlifecycle_attachfilter with valid args.
        """
        shell.client.contentmanagement.attachFilter = MagicMock(return_value={})
        out = spacecmd.contentlifecycle.do_contentlifecycle_attachfilter(
            shell, "my-proj 42"
        )
        assert out == 0
        shell.client.contentmanagement.attachFilter.assert_called_once_with(
            shell.session, "my-proj", 42
        )

    # pylint: disable-next=redefined-outer-name
    def test_attachfilter_bad_id(self, shell):
        """
        Test do_contentlifecycle_attachfilter with non-integer filter ID.
        """
        out = spacecmd.contentlifecycle.do_contentlifecycle_attachfilter(
            shell, "my-proj notanint"
        )
        assert out == 1
        assert not shell.client.contentmanagement.attachFilter.called

    # pylint: disable-next=redefined-outer-name
    def test_detachfilter_success(self, shell):
        """
        Test do_contentlifecycle_detachfilter with valid args.
        """
        shell.client.contentmanagement.detachFilter = MagicMock(return_value=1)
        out = spacecmd.contentlifecycle.do_contentlifecycle_detachfilter(
            shell, "my-proj 42"
        )
        assert out == 0
        shell.client.contentmanagement.detachFilter.assert_called_once_with(
            shell.session, "my-proj", 42
        )


    def test_buildproject_no_project(self, shell):
        """
        Test do_contentlifecycle_buildproject with missing project label.
        """
        out = spacecmd.contentlifecycle.do_contentlifecycle_buildproject(
            shell, "--message 'test build'"
        )
        assert out == 1
        assert not shell.client.contentmanagement.buildProject.called

    # pylint: disable-next=redefined-outer-name
    def test_buildproject_no_message(self, shell):
        """
        Test do_contentlifecycle_buildproject without a message.
        """
        shell.client.contentmanagement.buildProject = MagicMock(return_value=1)
        out = spacecmd.contentlifecycle.do_contentlifecycle_buildproject(
            shell, "--project my-proj"
        )
        assert out == 0
        shell.client.contentmanagement.buildProject.assert_called_once_with(
            shell.session, "my-proj"
        )

    # pylint: disable-next=redefined-outer-name
    def test_buildproject_with_message(self, shell):
        """
        Test do_contentlifecycle_buildproject with a message.
        """
        shell.client.contentmanagement.buildProject = MagicMock(return_value=1)
        out = spacecmd.contentlifecycle.do_contentlifecycle_buildproject(
            shell, "--project my-proj --message 'nightly build'"
        )
        assert out == 0
        shell.client.contentmanagement.buildProject.assert_called_once_with(
            shell.session, "my-proj", "nightly build"
        )


    def test_promoteproject_wrong_args(self, shell):
        """
        Test do_contentlifecycle_promoteproject with wrong number of args.
        """
        out = spacecmd.contentlifecycle.do_contentlifecycle_promoteproject(
            shell, "only-one-arg"
        )
        assert out == 1
        assert not shell.client.contentmanagement.promoteProject.called

    # pylint: disable-next=redefined-outer-name
    def test_promoteproject_success(self, shell):
        """
        Test do_contentlifecycle_promoteproject with valid args.
        """
        shell.client.contentmanagement.promoteProject = MagicMock(return_value=1)
        out = spacecmd.contentlifecycle.do_contentlifecycle_promoteproject(
            shell, "my-proj dev"
        )
        assert out == 0
        shell.client.contentmanagement.promoteProject.assert_called_once_with(
            shell.session, "my-proj", "dev"
        )
