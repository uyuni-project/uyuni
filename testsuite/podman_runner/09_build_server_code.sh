#!/bin/bash

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: MIT

set -xe

if [[ "$(uname)" == "Darwin" ]]; then
  PODMAN_CMD="podman"
else
  PODMAN_CMD="sudo -i podman"
fi

$PODMAN_CMD exec server bash -c "cp /testsuite/podman_runner/debug_logging.properties /etc/tomcat/logging.properties"

# Create missing directories that will be created by the new RPM https://github.com/uyuni-project/uyuni/pull/7651
$PODMAN_CMD exec server bash -c "[ -d /usr/share/susemanager/www ] || mkdir -p /usr/share/susemanager/www"
$PODMAN_CMD exec server bash -c "[ -d /usr/share/susemanager/www/htdocs ] || mkdir -p /usr/share/susemanager/www/htdocs"
$PODMAN_CMD exec server bash -c "[ -d /usr/share/susemanager/www/tomcat/webapps ] || mkdir -p /usr/share/susemanager/www/tomcat/webapps"

# WORKAROUND: If ivy build fails, try again, because 50% of times fails when
# downloading the new jar files from download.opensuse.org.
# 
# build.opensuse.org publishes our packages into download.opensuse.org. However,
# this is not a "static" directory. If packages get rebuild, old packages are
# removed, new packages are published and new metadata is created. Then, the
# whole thing is updated in the download.opensuse.org mirrors all around the
# world.
#
# Packages from devel repos can get rebuild any time, i.e. when their
# dependencies are updates (i.e. java).
# 
# Thus, the repos from devel projects that are published into
# download.opensuse.org, are not stable, their metadata can get rebuilt at any
# time, packages are removed, etc. and plus, this takes time to be propagated,
# so mirrors are very often outdated, have outdated metadata or outdated
# packages, or both.
#
# So, we can not consider download.opensuse.org reliable for devel projects.
# While we do not have a mirror for the jar files, the easiest workaround is
# to try again and hope it succeeds.

# The loop runs on the host: "sudo -i" would expand the variables before they reach the container.
MAX_WAIT=900
ATTEMPT=0
START_TIME=$(date +%s)
ivy_deadline_check() {
    ELAPSED_SECONDS=$(($(date +%s) - START_TIME))
    if [ "$ELAPSED_SECONDS" -ge "$MAX_WAIT" ]; then
        echo "Ant Ivy build failed: Timed out after $((MAX_WAIT / 60)) minutes." >&2
        echo "Check GH Runner IP:" >&2
        curl https://api.ipify.org ||:
        exit 1
    fi
}
while ! $PODMAN_CMD exec server bash -c "cd /java && ant -f manager-build.xml ivy"; do
    ivy_deadline_check
    # Back off (15s, 30s, ... capped at 120s): retrying at once hammers a host that is already rejecting this runner.
    ATTEMPT=$((ATTEMPT + 1))
    DELAY=$((ATTEMPT * 15 > 120 ? 120 : ATTEMPT * 15))
    # Never sleep past the deadline, and re-check it before starting another attempt.
    REMAINING=$((MAX_WAIT - ELAPSED_SECONDS))
    [ "$DELAY" -gt "$REMAINING" ] && DELAY=$REMAINING
    echo "Ant Ivy build failed. Retrying in $DELAY seconds (Elapsed: $ELAPSED_SECONDS/$MAX_WAIT seconds)"
    sleep "$DELAY"
    ivy_deadline_check
done
echo "Ant Ivy build succeeded."
###

$PODMAN_CMD exec server bash -c "rctomcat stop"
$PODMAN_CMD exec server bash -c "cd /java && ant -f manager-build.xml -Ddeploy.mode=local refresh-branding-jar deploy"
$PODMAN_CMD exec server bash -c "cd /java && ant -f manager-build.xml apidoc-jsp"
$PODMAN_CMD exec server bash -c "mkdir /usr/share/susemanager/www/tomcat/webapps/rhn/apidoc/ && rsync -av /java/build/reports/apidocs/jsp/ /usr/share/susemanager/www/tomcat/webapps/rhn/apidoc/"
$PODMAN_CMD exec server bash -c "set -xe;npm --prefix web ci --ignore-scripts --save=false --omit=dev;npm --prefix web run build -- --check-spec=false; rsync -a web/html/src/dist/ /usr/share/susemanager/www/htdocs/"
$PODMAN_CMD exec server bash -c "rctomcat restart"
$PODMAN_CMD exec server bash -c "rctaskomatic restart"

# Python backend: install the code and the configuration defaults from the checkout.
# rhn.conf is skipped: it is a template, filled in when the RPM is built.
$PODMAN_CMD exec server bash -c "for d in common server upload_server satellite_tools; do rsync -a --include='*/' --include='*.py' --exclude='*' /python/spacewalk/\$d/ /usr/lib/python3.13/site-packages/spacewalk/\$d/; done"
$PODMAN_CMD exec server bash -c "install -m 0755 /susemanager/src/mgr-create-bootstrap-repo /usr/sbin/mgr-create-bootstrap-repo"
$PODMAN_CMD exec server bash -c "cp /python/spacewalk/rhn-conf/rhn_server*.conf /usr/share/rhn/config-defaults/"
$PODMAN_CMD exec server bash -c "systemctl restart apache2"

# Python backend: install the code and the configuration defaults from the checkout.
# rhn.conf is skipped: it is a template, filled in when the RPM is built.
$PODMAN_CMD exec server bash -c "for d in common server upload_server satellite_tools; do rsync -a --include='*/' --include='*.py' --exclude='*' /python/spacewalk/\$d/ /usr/lib/python3.13/site-packages/spacewalk/\$d/; done"
$PODMAN_CMD exec server bash -c "cp /python/spacewalk/rhn-conf/rhn_server*.conf /usr/share/rhn/config-defaults/"
$PODMAN_CMD exec server bash -c "systemctl restart apache2"

# Create the first user with the new code, as the released code may not work with the new schema.
# 07_server_setup.sh skips this step by passing an empty ADMIN_PASS to 00-mgrSetup.sh.
timeout 360 bash -c "until $PODMAN_CMD exec server curl -kfs https://localhost/rhn/Login.do > /dev/null 2>&1; do sleep 5; done"
$PODMAN_CMD exec server bash -c "curl -ks -o /tmp/curl_out \
    --data-urlencode 'orgName=SUSE Test' \
    --data-urlencode 'adminLogin=admin' \
    --data-urlencode 'adminPassword=admin' \
    --data-urlencode 'firstName=Admin' \
    --data-urlencode 'lastName=Admin' \
    --data-urlencode 'email=a@b.com' \
    https://localhost/rhn/manager/api/org/createFirst; \
    cat /tmp/curl_out; echo; grep -q '^{\"success\":true' /tmp/curl_out"

# mgr-push
$PODMAN_CMD exec server bash -c "cp /client/tools/mgr-push/*.py /usr/lib/python3.13/site-packages/rhnpush/"
$PODMAN_CMD exec server bash -c "cp /client/tools/mgr-push/rhnpushrc /etc/sysconfig/rhn/rhnpushrc"

$PODMAN_CMD exec server bash -c "cd /susemanager-utils/susemanager-sls/; cp -R modules/* /usr/share/susemanager/modules; cp -R salt/* /usr/share/susemanager/salt; cp -R src/modules/* /usr/share/susemanager/salt/_modules; cp -R src/grains/* /usr/share/susemanager/salt/_grains; cp -R src/states/* /usr/share/susemanager/salt/_states; cp -R src/beacons/* /usr/share/susemanager/salt/_beacons; cp -R salt-ssh/* /usr/share/susemanager/salt-ssh"
$PODMAN_CMD exec server bash -c "cd /susemanager/; cp src/mgr-salt-ssh /usr/bin/; chmod a+x /usr/bin/mgr-salt-ssh"
$PODMAN_CMD exec server bash -c "cd /susemanager/src; cp mgr_sync/*.py /usr/lib/python3.13/site-packages/spacewalk/susemanager/mgr_sync/; cp *.py /usr/lib/python3.13/site-packages/spacewalk/susemanager/; mv /usr/lib/python3.13/site-packages/spacewalk/susemanager/mgr_bootstrap_data.py /usr/share/susemanager/"
