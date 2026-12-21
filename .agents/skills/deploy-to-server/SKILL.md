---
name: deploy-to-server
description: Deploy the changes of the checkout to a running Uyuni server (the one of the server devcontainer, or a remote one such as a sumaform server) - java/scripts/maven/deploy.sh for Java, the frontend and Salt, copies for the other parts, then the restarts and a check that every file arrived. Use when asked to "deploy", "deploy to the server", "try it on the server" or "update the server with my changes".
---

# Deploying to a server

Deploy what changed, part by part. List the changed files
(`git diff --name-only <base>`, `git status --short`) and map each one to a
row of [Parts](#parts); run each deploy command once, even when several rows
have it. Files that are not part of the server need nothing: tests,
`testsuite/`, `rel-eng/`, `.github/`, `.devcontainer/`, `*.spec`, changelog
fragments and documentation. Any other file that no row covers is a missing
part: say so, and propose the row to add to this skill.

## Target

| Where you run | `MODE` | `server`, which runs a command in the server |
| --- | --- | --- |
| server devcontainer, on the server it installed | `--mode container` | `server() { mgrctl exec -i -- "$@"; }` |
| your host, on a remote server with `mgrctl` and SSH as root, such as `server.tf.local` of sumaform | `--mode remote-container --host <fqdn>` | `server() { ssh root@<fqdn> mgrctl exec -i -- "$@"; }` |
| your host, on a server in Kubernetes, with `helm` and `kubectl` set up for its cluster | `--mode kubectl --namespace $NS` | `server() { kubectl exec -i -n "$NS" "$POD" -c uyuni -- "$@"; }` |
| sandbox devcontainer | no server is reachable | build, then hand over the rest |

In Kubernetes, find the namespace of the `uyuni` helm release, and ask the
user for it when there is none, then the server pod:

```bash
NS=$(helm list -A -f '^uyuni$' --no-headers | awk '{print $2}')
POD=$(kubectl get pod -n "$NS" -l 'app.kubernetes.io/part-of=uyuni,app.kubernetes.io/component=server' -o name)
```

In the sandbox, build what changed (`mvn -f java package`,
`npm --prefix web run build -- --check-spec=false`) and hand over the deploy
commands below, without `-R`: the checkout is shared with the server
devcontainer, so what you build here is already there.

Set `MODE`, define `server`, then these helpers, in the same shell. Give
`server` plain arguments, without spaces, quotes or shell operators: over SSH
they go through two shells.

```bash
# Print the files missing on the server or differing from the local ones;
# silent when the two trees match
check() {  # check <local directory> <server directory>
    (cd "$1" && find . -type f -not -path '*/__pycache__/*' -print0 | xargs -0 sha256sum) |
        sed "s|  \./|  ${2%/}/|" | server sha256sum --quiet -c -
}
# Copy a directory to the server, then check it: overwrites files, deletes
# nothing, keeps the owner and permissions of the directories already there
copy() {  # copy <local directory> <server directory>
    server mkdir -p "$2"
    tar -C "$1" --exclude=__pycache__ -cf - . |
        server tar -xf - -C "$2" --no-same-owner --no-overwrite-dir
    check "$1" "$2"
}
# Copy files to one directory of the server
copy_files() {  # copy_files <server directory> <file>...
    local dir=$1 tmp status
    shift
    tmp=$(mktemp -d) || return
    cp "$@" "$tmp" && copy "$tmp" "$dir"
    status=$?
    rm -rf "$tmp"
    return $status
}
SITE=$(echo 'import sysconfig; print(sysconfig.get_path("purelib"))' | server python3 -)
```

Before copying a part, check that the server has it where the row says:
`server rpm -qf <server directory>` names the package. When the path differs,
use the server's and fix the row; when the server does not have the package,
skip the part.

## Parts

The Salt paths are in `susemanager-utils/susemanager-sls/`.

| Changed files | Deploy | Afterwards |
| --- | --- | --- |
| `java/` (not `java/conf/`), `branding/` | `java/scripts/maven/deploy.sh backend $MODE -R -r`; for `branding/`, `mvn -f branding install` first | `-r` restarts Tomcat and Taskomatic |
| `web/html/src/`, `web/package.json`, `web/package-lock.json` | `java/scripts/maven/deploy.sh frontend $MODE -R`; for the package files, `npm --prefix web install` first | reload the page |
| Salt: `salt/`, `reactor/`, `modules/`, `src/grains/`, `src/beacons/`, `src/modules/` | `java/scripts/maven/deploy.sh salt $MODE` | for `modules/` (pillar, tops, runners, engines, roster): `server systemctl restart salt-master salt-api`; for `src/`: the clients get them with the `util.syncall` state (`server salt <minion> state.apply util.syncall`) |
| Salt: `src/states/` | `copy_files /usr/share/susemanager/salt/_states` with its `*.py` files but `__init__.py` | the clients get them with the `util.syncall` state |
| Salt: `salt-ssh/`, `formulas/`, `scap/` | `copy` each one to `/usr/share/susemanager/<same name>` | nothing |
| Salt: `formula_metadata/` | `copy` to `/srv/formula_metadata` | nothing |
| `python/spacewalk/`, `python/uyuni/`, `susemanager/src/`, the scripts and `*.py` of `utils/` | stage them with their install rules ([below](#stage-the-python-packages)) | `server systemctl reload apache2` |
| `python/rhn/` | `copy_files "$SITE/rhn" python/rhn/*.py` | `server systemctl reload apache2` |
| `python/uyuni-cobbler-helper/` | `copy_files "$SITE" python/uyuni-cobbler-helper/uyuni_cobbler_helper.py` | `server systemctl restart cobblerd` |
| `client/tools/mgr-push/` | `copy_files "$SITE/rhnpush" client/tools/mgr-push/*.py` | nothing |
| `spacecmd/` | `copy_files "$SITE/spacecmd" spacecmd/src/spacecmd/*.py`; `copy_files /usr/bin spacecmd/src/bin/spacecmd` | nothing |
| `spacewalk/certs-tools/` | `copy_files "$SITE/certs" spacewalk/certs-tools/*.py` | nothing |
| `susemanager-utils/mgr-libmod/` | `copy susemanager-utils/mgr-libmod/mgrlibmod "$SITE/mgrlibmod"`; `copy_files /usr/bin susemanager-utils/mgr-libmod/scripts/mgr-libmod` | nothing |
| `utils/spacewalk-common-channels*.ini` | `copy_files /etc/rhn` with them | nothing |
| `reporting/` | `copy_files /usr/share/spacewalk reporting/reports.py`; `copy` `reporting/reports/data` and `reporting/reports/legacy` to `/usr/share/spacewalk/reports/<same name>`; `copy_files /usr/bin reporting/spacewalk-report` | nothing |
| `susemanager-sync-data/` | `copy_files /usr/share/susemanager/oval` with `oval.config.json`; `copy_files /usr/share/susemanager/scc` with the three other JSON files | used at the next product refresh |

`deploy.sh` does not check what it copied: check its parts too, for example
`check web/html/src/dist /usr/share/susemanager/www/htdocs` and
`check susemanager-utils/susemanager-sls/salt /usr/share/susemanager/salt`.

### Stage the Python packages

Build from a copy, so that nothing is left in the checkout. Keep only the
`make` lines of the packages that changed:

```bash
work=$(mktemp -d) stage=$(mktemp -d)
cp -a python/spacewalk python/uyuni susemanager utils "$work/"
make -C "$work/spacewalk" -f Makefile.backend install-code PREFIX="$stage" PYTHON_BIN=python3 SPACEWALK_ROOT="$SITE/spacewalk" MANDIR=/usr/share/man
make -C "$work/uyuni" -f Makefile.common-libs install PREFIX="$stage" PYTHON_BIN=python3 SPACEWALK_ROOT="$SITE/uyuni"
make -C "$work/susemanager/src" install PREFIX="$stage" PYTHON_BIN=python3 SPACEWALK_ROOT="$SITE/spacewalk" MANDIR=/usr/share/man
make -C "$work/utils" install PREFIX="$stage" ROOT="$SITE" MANDIR=/usr/share/man
rm -rf "$stage/usr/share/locale"   # unless the translations (po/) changed
copy "$stage" /
rm -rf "$work" "$stage"
```

## Before and after

- **Schema:** the deploy does not migrate the database, on purpose: the
  server upgrades its schema through its own mechanism, and an agent should
  not run database migrations. When
  `schema/spacewalk/upgrade/next` or `schema/reportdb/upgrade/next` has
  files, or the checkout has upgrade directories that the server lacks
  (`server ls /usr/share/susemanager/db/schema-upgrade`, and
  `reportdb-schema-upgrade`), report that the code may need them and that the
  server does not have them, and let the user decide.
- **Deleted and renamed files:** the copies delete nothing. For each file that
  `git diff --name-status --diff-filter=DR <base>` shows (the old name for a
  rename) in a part copied with `copy` or `copy_files`, remove the file the
  row maps it to, and check it is gone: `server rm -f <path>`, then
  `server test ! -e <path>`.
- **Check:** the helpers print nothing. After a restart, wait until the web UI
  answers: `server curl -kfs -o /dev/null https://localhost/rhn/Login.do`.
  Whether it answers or not, look for errors in the logs of what you deployed:
  `server tail -n 50 <log>` with `/var/log/rhn/rhn_web_ui.log` (Tomcat),
  `/var/log/rhn/rhn_taskomatic_daemon.log`, `/var/log/apache2/error_log`
  (Python) or `/var/log/salt/master`.
- **Report:** what you deployed and restarted, the parts that no row covers,
  and what could not be deployed.

## Not deployed

| Part | Why | Instead |
| --- | --- | --- |
| database schema | migrations change the database, the deploy only copies files | the acceptance tests of the pull request: CI sets up its server with the schema of the checkout |
| configuration defaults (`/usr/share/rhn/config-defaults`, from `java/conf/`, `web/conf/` and others) | the specs change values while packaging | set the new key in `/etc/rhn/rhn.conf` on the server, then restart what reads it |
| setup and admin scripts, systemd units, `/etc` files, Cobbler snippets | they act when a server is set up | a new server |
| search server, API documentation pages | their own builds | the packages |
