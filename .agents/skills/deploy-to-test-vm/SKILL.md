---
name: deploy-to-test-vm
description: Deploy local Java, frontend, Salt, Python and schema changes to an external Uyuni test VM (container install). Use when asked to deploy, push or try the current state on a test server.
---

# Deploying to an external test VM

For a development VM that runs the Uyuni server as containers (`mgradm` /
`mgrctl`, podman). Never use it for a production server. The user gives the
FQDN and the SSH credentials; do not write the password into files, logs or
commits.

All commands run from the repository root. Deploying changes the VM, so
only do it when the user asked for it.

## 1. Open one SSH connection

`java/scripts/maven/deploy.sh` re-uses an SSH control socket, so a
password prompt appears at most once. Open the master connection yourself
(`sshpass -e` reads the password from the environment, so it does not show
in the process list):

```bash
export SSHPASS='<password>' H=<fqdn>
SOCK=$HOME/.ssh/manager-build-tunnel-$H-root
sshpass -e ssh -M -f -N -C -o StrictHostKeyChecking=accept-new \
    -o ControlPath=$SOCK root@$H
ssh -o ControlPath=$SOCK root@$H 'mgrctl --version; podman ps --format "{{.Names}} {{.Status}}"'
```

With SSH keys, `sshpass` is not needed. Close the connection at the end with
`ssh -O exit -o ControlPath=$SOCK root@$H`. Put further remote commands in
`ssh -o ControlPath=$SOCK root@$H '...'`. Commands inside the server
container go through `mgrctl exec`; for scripts with quoting use stdin:
`echo '<commands>' | ssh -o ControlPath=$SOCK root@$H "mgrctl exec -i -- sh -s"`.

## 2. One-time: ask before changing the health check

The server container is started with `--health-on-failure=stop`. A Tomcat
restart takes longer than the health check tolerates, so podman stops the
container and systemd re-creates it from the image: **the whole deployment
is lost** (the symptom is the old `rhn.jar` and missing new features after a
restart). Check the current setting:

```bash
ssh -o ControlPath=$SOCK root@$H 'podman inspect uyuni-server --format "{{.Config.HealthcheckOnFailureAction}}"'
```

If it says `stop`, **ask the user** whether the VM may be changed to
`--health-on-failure=none` (reasonable for a development machine). Only
after a yes, back up and change `custom.conf` (the later
`${PODMAN_EXTRA_ARGS}` overrides the earlier flag) and restart the server
container (the database is a separate container and keeps its data):

```bash
ssh -o ControlPath=$SOCK root@$H '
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
applied by hand. They are written to be re-applicable, so apply all that
changed, in numeric order, from your workstation through the host's
`mgradm`:

```bash
for f in schema/spacewalk/upgrade/next/<NNN>-*.sql; do
  echo "== $f"
  ssh -o ControlPath=$SOCK root@$H 'mgradm support sql' < "$f"
done
```

(`mgradm support sql` reads the SQL from stdin; `-i` is interactive, a file
argument and `-o out.log` also work. For the report database add the
report-db option of `mgradm support sql`; see `--help`.)

Notes:
- Edited migrations are not re-applied by a restart of an older package; a
  table that an earlier version of the script created stays. Re-create the
  VM database if a script was changed in an incompatible way.
- Rows from `schema/spacewalk/common/data/*.sql` (RBAC namespaces and
  endpoints, ...) are only loaded at installation. For a changed route or
  API method the matching migration in `upgrade/next/` must exist and be
  applied, otherwise the Tomcat log shows `RbacRouteValidator` errors
  ("endpoints missing RBAC mappings") and menu entries stay hidden.
- Check afterwards, for example:
  `echo "select count(*) from <table>;" | ssh -o ControlPath=$SOCK root@$H 'mgradm support sql'`.

## 4. Java and JavaScript

`deploy.sh` builds, copies into the container and restarts:

```bash
java/scripts/maven/deploy.sh <type> -h $H -m remote-container [-R] [-r] -v \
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
last build is deployed, so build after every code change. The run takes a
few minutes: start it in the background and read the log afterwards.

Verify instead of trusting the exit code:

```bash
sha1sum java/webapp/target/webapp-*/WEB-INF/lib/core-*.jar
echo 'sha1sum /usr/share/rhn/lib/rhn.jar; systemctl is-active tomcat taskomatic' \
  | ssh -o ControlPath=$SOCK root@$H "mgrctl exec -i -- sh -s"
```

The two checksums must match (use the jar of the current version). Tomcat
needs a few minutes to start; look in `/var/log/rhn/rhn_web_ui.log` for
`RbacRouteValidator` messages and errors. The frontend needs no restart; a
reload of the page (hard reload if cached) is enough. Pure Java changes in
Taskomatic jobs need the Taskomatic restart.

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
  | ssh -o ControlPath=$SOCK root@$H "mgrctl exec -i -- sh -s"
```

Typical mapping (verify with the output above): `python/spacewalk/<dir>` ->
`<site-packages>/spacewalk/<dir>`, `python/uyuni` -> `<site-packages>/uyuni`,
`susemanager/src` -> `<site-packages>/susemanager`. Copy with the same tar
pattern as `deploy.sh` (`tar c -C <dir> . | ssh ... mgrctl exec -i -- tar xf - -C <dest> --no-same-owner`),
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
(for example the UI). Close the SSH control socket if you opened it. Mention
every manual change made on the VM (health check, schema scripts).
