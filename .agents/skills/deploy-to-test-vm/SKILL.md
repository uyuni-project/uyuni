---
name: deploy-to-test-vm
description: Deploy local Java, frontend, Salt, Python and schema changes to an external Uyuni test VM (container install with mgradm/mgrctl). Use only when the user explicitly asks to deploy, push or try the current state on a named test VM.
argument-hint: "[fqdn] [backend|frontend|webapp|salt|all]"
disable-model-invocation: true
---

# Deploying to an external test VM

For a development VM that runs the Uyuni server as containers (`mgradm` /
`mgrctl`, podman). Never use it for a production server. The user gives the
FQDN. Never put a password into a command, file, log or commit.

All commands run from the repository root. Deploying changes the VM.

In the commands below, `vm <fqdn> ...` stands for
`${CLAUDE_SKILL_DIR}/scripts/vm.sh <fqdn> ...`. The helper derives the SSH
socket path itself, so every Bash call is self-contained (shell variables
do not persist between calls). `vm <fqdn> run '<cmd>'` runs `<cmd>` as root
on the VM and passes stdin through.

## 0. Confirm and check

Before touching the VM, confirm with the user: the FQDN, what to deploy
(`backend`, `frontend`, `webapp`, `salt`, `all`, Python), whether schema
scripts are to be applied, and whether the health-check setting may be
changed (step 2). Check that the tools exist: `command -v ssh ssh-keygen`.

## 1. Open one SSH connection (key based)

Test VMs usually have a dummy password and no key. Use a dedicated key that
only lives in this sandbox:

```bash
test -f ~/.ssh/uyuni-test-vm || ssh-keygen -t ed25519 -N '' -C uyuni-test-vm -f ~/.ssh/uyuni-test-vm
```

Install the public key once per VM. `ssh-copy-id` needs a terminal for the
password prompt, which `!` and the Bash tool do not provide, so do it on the
host. Copy the **public** key into the repository root (the private key
stays in the sandbox), and ask the user to run on the host, from the
repository root:

```bash
cp ~/.ssh/uyuni-test-vm.pub uyuni-test-vm.pub
```

```
ssh-copy-id -f -i uyuni-test-vm.pub root@<fqdn>
```

`-f` is required: without it `ssh-copy-id` looks for the private key next to
the `.pub` file on the host and fails. When the user confirms, delete
`uyuni-test-vm.pub` again so it does not end up in a commit. Do not run
`ssh-copy-id` yourself or with `!`: it cannot read the password there.
If the user prefers to type the dummy password into the session, the
fallback is `! SSHPASS='<password>' sshpass -e ssh-copy-id -f -i ~/.ssh/uyuni-test-vm.pub -o StrictHostKeyChecking=accept-new -o PubkeyAuthentication=no root@<fqdn>`
(the password then appears in the transcript, so only for a dummy password).

Then open the master connection and check it. `vm.sh open` trusts the host
key on first contact (`accept-new`), which is fine for a development VM:

```bash
${CLAUDE_SKILL_DIR}/scripts/vm.sh <fqdn> open
${CLAUDE_SKILL_DIR}/scripts/vm.sh <fqdn> run 'mgrctl --version; podman ps --format "{{.Names}} {{.Status}}"'
```

`java/scripts/maven/deploy.sh` re-uses the same control socket, so it needs
no credentials. Close the connection at the end with `vm <fqdn> close`.
Commands inside the server container go through `mgrctl exec`; for scripts
with quoting use stdin:
`echo '<commands>' | vm <fqdn> run "mgrctl exec -i -- sh -s"`.

## 2. One-time: ask before changing the health check

The server container is started with `--health-on-failure=stop`. A Tomcat
restart takes longer than the health check tolerates, so podman stops the
container and systemd re-creates it from the image: **the whole deployment
is lost** (the symptom is the old `rhn.jar` and missing new features after a
restart). Check the current setting:

```bash
vm <fqdn> run 'podman inspect uyuni-server --format "{{.Config.HealthcheckOnFailureAction}}"'
```

If it says `stop`, **ask the user** whether the VM may be changed to
`--health-on-failure=none` (reasonable for a development machine). Show
the current file first (`vm <fqdn> run 'cat /etc/systemd/system/uyuni-server.service.d/custom.conf'`)
and only continue if it holds no other settings than the one that is
replaced, or merge the line by hand. After a yes, back up and change
`custom.conf` (the later `${PODMAN_EXTRA_ARGS}` overrides the earlier flag)
and restart the server container (the database is a separate container and
keeps its data):

```bash
vm <fqdn> run '
  cp /etc/systemd/system/uyuni-server.service.d/custom.conf /root/custom.conf.bak-$(date +%Y%m%d) &&
  printf "[Service]\nEnvironment=\"PODMAN_EXTRA_ARGS=--health-on-failure=none\"\n" \
     > /etc/systemd/system/uyuni-server.service.d/custom.conf &&
  systemctl daemon-reload && systemctl restart uyuni-server.service'
```

Wait until `podman healthcheck run uyuni-server` succeeds (a few minutes)
before deploying. Everything deployed earlier is gone after this restart.

## 3. Schema changes

Deploying files does not change the database. A server that was installed
from released packages has only the schema of its package, so the
unreleased migration scripts in `schema/spacewalk/upgrade/next/` must be
applied by hand. They are written to be re-applicable. List the scripts
this branch added or changed and **ask the user to confirm the list**
before running anything against the VM database:

```bash
git diff --name-only --diff-filter=ACMR master -- schema/spacewalk/upgrade/next/
```

Apply the confirmed files in numeric order from your workstation through
the host's `mgradm`. Stop at the first failure and report it; never skip a
failing migration:

```bash
set -e
for f in <confirmed files>; do
  echo "== $f"
  ${CLAUDE_SKILL_DIR}/scripts/vm.sh <fqdn> run 'mgradm support sql' < "$f" || { echo "FAILED: $f" >&2; exit 1; }
done
```

(`mgradm support sql` reads the SQL from stdin; `-i` is interactive, a file
argument and `-o out.log` also work. For the report database add the
report-db option of `mgradm support sql`; see `--help`. Verify these
options on the VM.)

Notes:
- Edited migrations are not re-applied by a restart of an older package; a
  table that an earlier version of the script created stays. If a script was
  changed in an incompatible way, the VM database has to be re-created.
  That destroys its data: only suggest it, and do it only after the user
  agrees.
- Rows from `schema/spacewalk/common/data/*.sql` (RBAC namespaces and
  endpoints, ...) are only loaded at installation. For a changed route or
  API method the matching migration in `upgrade/next/` must exist and be
  applied, otherwise the Tomcat log shows `RbacRouteValidator` errors
  ("endpoints missing RBAC mappings") and menu entries stay hidden.
- Check afterwards, for example:
  `echo "select count(*) from <table>;" | vm <fqdn> run 'mgradm support sql'`.

## 4. Java and JavaScript

`deploy.sh` builds, copies into the container and restarts. The run takes a
few minutes: start it with the Bash tool's `run_in_background` and read
`java/core/target/deploy.log` when it finishes:

```bash
java/scripts/maven/deploy.sh <type> -h <fqdn> -m remote-container [-R] [-r] -v \
    > java/core/target/deploy.log 2>&1
```

| `<type>` | Deploys |
|---|---|
| `backend` | webapp and jars (Tomcat and Taskomatic) |
| `frontend` | `web/html/src/dist` |
| `webapp` | backend and frontend |
| `salt` | Salt states, modules, reactor |
| `all` | backend, frontend and salt |
| `restart-only` | nothing, only restarts services |

Options: `-R` rebuilds first (`mvn package`, `npm run build`), `-r` restarts
Tomcat and Taskomatic (`--restart-tomcat`, `--restart-taskomatic` for one).
Java needs the one-time Maven setup (see `run-java-tests`). Without `-R` the
last build is deployed, so build after every code change.

Verify instead of trusting the exit code. Resolve the one local jar of the
current version first (`ls -t java/webapp/target/webapp-*/WEB-INF/lib/core-*.jar | head -1`),
then compare it with the jar in the container:

```bash
sha1sum <that jar>
echo 'sha1sum /usr/share/rhn/lib/rhn.jar; systemctl is-active tomcat taskomatic' \
  | ${CLAUDE_SKILL_DIR}/scripts/vm.sh <fqdn> run "mgrctl exec -i -- sh -s"
```

The two checksums must match. Tomcat needs a few minutes to start; look in
`/var/log/rhn/rhn_web_ui.log` for `RbacRouteValidator` messages and errors.
The frontend needs no restart; a reload of the page (hard reload if
cached) is enough. Pure Java changes in Taskomatic jobs need the Taskomatic
restart.

## 5. Salt states and modules

`deploy.sh salt` (or `all`) copies the states, grains, beacons, modules,
`susemanager/modules` and the reactor. No restart is needed on the server
for states. Minions load changed modules and grains on their next state run
or after `saltutil.sync_all`; an action chain syncs them itself at the start.
Reactor changes need a restart of the salt master in the container
(`systemctl restart salt-master`). Check on the server:
`salt '<minion>' saltutil.sync_all` and then apply the state.

## 6. Python code

`deploy.sh` does not copy Python. Copy the changed files into the
installed package, using the container's Python path (find it first):

```bash
echo 'python3 -c "import spacewalk, uyuni, susemanager; print(spacewalk.__path__, uyuni.__path__, susemanager.__path__)"' \
  | ${CLAUDE_SKILL_DIR}/scripts/vm.sh <fqdn> run "mgrctl exec -i -- sh -s"
```

Typical mapping (verify with the output above): `python/spacewalk/<dir>` ->
`<site-packages>/spacewalk/<dir>`, `python/uyuni` -> `<site-packages>/uyuni`,
`susemanager/src` -> `<site-packages>/susemanager`. Copy with the same tar
pattern as `deploy.sh` (`tar c -C <dir> . | ssh ... mgrctl exec -i -- tar xf - -C <dest> --no-same-owner`,
using `-o ControlPath=$HOME/.ssh/manager-build-tunnel-<fqdn>-root`),
one directory at a time, never with `--delete` on a parent directory. Then
restart what uses the code: Python scripts started per call (`mgr-sync`,
`spacewalk-repo-sync`, ...) need nothing; long running services (for
example `spacewalk-search`, `rhn-search`, `salt-master` for modules
imported by it, `apache2` for the XMLRPC/backend pages) need
`systemctl restart <service>` in the container. Syntax check first with
`python3 -m py_compile`, and run `run-python-lint`.

## 7. After the deployment

Report to the user: what was deployed (commit or working tree state), what
was verified (checksums, services active, log checks) and what was not
(for example the UI). Close the SSH control socket with `vm <fqdn> close`
(also when a step failed). Mention every manual change made on the VM
(health check, schema scripts).
