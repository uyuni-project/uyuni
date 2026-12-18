<!--
SPDX-FileCopyrightText: 2026 SUSE LLC

SPDX-License-Identifier: Apache-2.0
-->

# The Uyuni server devcontainer

For people, not for AI agents: a privileged devcontainer with systemd as PID 1
and podman. At its first start it installs the latest stable Uyuni server and
deploys the code of your checkout on it. The Java test database runs next to
it. It is built from the `toolchain` stage of
[`sandbox/Containerfile`](../sandbox/Containerfile), so it has the same build
tools as the [sandbox](../sandbox/README.md).

Use it when you need a running server. To develop, alone or with AI agents,
use the sandbox: do not run agents here, the container is privileged and has
none of the protections of the sandbox. To choose, see
[the overview](../README.md).

## Prerequisites

- Linux, with docker and Docker Compose, or podman with `podman-compose` or
  its Docker compatibility socket. The container runs privileged.
- VS Code with the Dev Containers extension, or the devcontainer CLI.
- What a Uyuni server needs: at least 4 CPU cores and 16 GB of RAM for a test
  installation ([hardware requirements](https://www.uyuni-project.org/uyuni-docs/en/uyuni/installation-and-upgrade/hardware-requirements.html)),
  and disk for the images and the data of the server, much more if you
  synchronize repositories.
- The ports 443, 80, 4505 and 4506 free on your host.
- Or GitHub Codespaces: a machine with 4 cores for the tests, with 8 cores and
  32 GB of RAM for the server.

## Start it

In VS Code: "Dev Containers: Reopen in Container", then "Uyuni Dev Server (no
agents)". Or with the CLI, from the checkout:

```bash
devcontainer up --workspace-folder . --config .devcontainer/server/devcontainer.json
devcontainer exec --workspace-folder . --config .devcontainer/server/devcontainer.json bash
```

In GitHub Codespaces, create the codespace as
[GitHub Codespaces](#github-codespaces) says: it starts without the server.

## The container

It uses the image the "pre-built devcontainer" workflow publishes,
`ghcr.io/uyuni-project/uyuni/devcontainer-server`. To use an image built from
your checkout instead, build it under that name before you start:

```bash
docker compose -f .devcontainer/server/docker-compose.yml -f .devcontainer/server/docker-compose.build.yml build uyuni-dev
```

The workspace is in `/workspaces/uyuni`. You work as `dev`, with `sudo`
without password.

## The server

At the first start, `uyuni-server-setup`:

- writes the configuration of the Java tests;
- prepares the Maven and npm dependencies of the checkout;
- installs the server with `mgradm`;
- deploys the checkout on it ([Deploy your changes](#deploy-your-changes)).

This takes several minutes. The output is in
`~/.cache/uyuni-server-setup.log`, and the banner of each terminal says
whether the server runs. To keep the stable release without your code, start
VS Code with `UYUNI_SERVER_DEPLOY=false`.

To start without the server, use `UYUNI_SERVER_INSTALL=false`, the default in
GitHub Codespaces.

- Web UI: <https://localhost>, user `admin`, password `admin`.
- After a failure, run the step again: `uyuni-server-setup dependencies`, or
  `uyuni-server-setup server`, which deploys the checkout again.
- `uyuni-server-setup server` also installs a server that was skipped.
- `mgrctl` works without `sudo`: `mgrctl term` opens a shell in the server,
  `mgrctl exec -- <command>` runs a command there.
- `/etc/uyuni-tools/uyuni-tools.yaml` holds the settings of `mgradm`, for
  development only. For another release: remove the server
  (`sudo mgradm uninstall --force --purge-volumes`), set `tag` in the file
  (for example `2026.04`), then run `uyuni-server-setup server`. A rebuild
  goes back to the latest release.

The server runs in podman, inside the container. Its images and data are in a
volume (`docker volume ls --filter name=uyuni-server-containers`). When you
rebuild the container, the server is installed again from the images that the
volume keeps. To start from nothing, close the container and remove the volume.

## Deploy your changes

The server runs the stable release, with the code of your checkout deployed at
the first start. To try new changes, deploy them again from the checkout:

```bash
java/scripts/maven/deploy.sh all --mode container -R -r
```

`all` deploys Java (Tomcat and Taskomatic), the frontend and the Salt states;
`backend`, `frontend` and `salt` deploy one of them. `-R` builds first, `-r`
restarts Tomcat and Taskomatic. `mvn -f java deploy -Ddeploy.mode=container`
builds and deploys the backend in the same way.

`deploy.sh` does not cover the other parts, such as the Python backend, the
other Salt files, spacecmd and the reports: copy them by hand.

The `deploy-to-server` skill, a file of the repository
([`.agents/skills/deploy-to-server/SKILL.md`](../../.agents/skills/deploy-to-server/SKILL.md)),
gives for each part the copy command, what to restart and the check that
every file arrived. In the sandbox, an agent prepares these commands for you.

The deploy does not migrate the database: the server keeps the schema of the
stable release. Code that needs a newer schema does not start, and the health
check of the server then puts the stable release back (see
`schema/spacewalk/upgrade/next`).

## Debugging

Tomcat, Taskomatic and the search server accept a debugger on ports 8003, 8001
and 8002 (`debug: java: true` in `uyuni-tools.yaml`). In VS Code, copy
`.vscode/launch.json.template` to `.vscode/launch.json`, set `hostName` to
`localhost`, and start "Debug Tomcat".

## Ports on the host

| Port | Service |
| --- | --- |
| 443, 80 | web UI of the server |
| 4505, 4506 | Salt, for clients on other machines |

They listen on `localhost` only. For clients on other machines, start VS Code
with `UYUNI_SERVER_BIND=0.0.0.0`: the server then answers the whole network,
with the password `admin`. The ports must be free on the host. VS Code
forwards the web UI, the test database and the debug ports to `localhost`: the
PORTS tab shows on which port.

## Java tests

The test database is the `db` service, `db:5432` in the container. The first
start writes the test configuration for it, `java/buildconf/test/rhn.conf`;
`uyuni-server-setup dependencies` writes it again when it names another
database. Then follow the Maven steps of the `run-java-tests` skill
(`.agents/skills/run-java-tests/SKILL.md`).

## GitHub Codespaces

Not tested there yet. Create the codespace from
<https://codespaces.new/uyuni-project/uyuni?devcontainer_path=.devcontainer/server/devcontainer.json>,
or from the Codespaces tab of the repository page: "New with options", then
the configuration "Uyuni Dev Server (no agents)".

- The server is not installed: the codespace has the toolchain and the test
  database, for the Java tests. To install the server, run
  `uyuni-server-setup server` on a machine with 8 cores and 32 GB of RAM; the
  banner of the terminal gives the addresses of the web UI and of the debug
  ports.
- Codespaces does not forward the test database (`db:5432`): use it from the
  container.
- Codespaces bills your GitHub account, unless the organization pays for it:
  the free quota of a personal account is 120 core hours a month, which is 30
  hours on 4 cores and 15 on 8. Stop the codespace when you are done.
- GitHub stops a codespace after 30 minutes without input or output in a
  terminal: run long tests in a terminal, or raise the idle timeout in your
  settings (up to 4 hours).
- GitHub signs your commits if you enable "GPG verification" for the repository
  in your [Codespaces settings](https://github.com/settings/codespaces).
