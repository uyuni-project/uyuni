#!/usr/bin/env bash
# Recreate the stopped local Uyuni server with this checkout's bind mounts.
set -euo pipefail

runtime_dir="${1:?Usage: start_lab.sh /absolute/runtime-directory}"
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
image_name="ghcr.io/uyuni-project/uyuni/ci-test-server-all-in-one-dev:master"

mkdir -p "$runtime_dir/ssl" "$runtime_dir/tmp"
runtime_dir="$(cd "$runtime_dir" && pwd)"
docker inspect uyuni-eval-server uyuni-eval-db >/dev/null
test "$(docker inspect --format '{{.State.Running}}' uyuni-eval-server)" = false || {
    echo 'Original Uyuni server is running; use it instead of this temporary container.' >&2
    exit 2
}
test "$(docker inspect --format '{{.State.Running}}' uyuni-eval-db)" = true \
    && echo true > "$runtime_dir/db-was-running" \
    || { echo false > "$runtime_dir/db-was-running"; docker start uyuni-eval-db; }
db_ready=false
for _ in $(seq 1 30); do
    if docker exec uyuni-eval-db pg_isready >/dev/null 2>&1; then
        db_ready=true
        break
    fi
    sleep 2
done
test "$db_ready" = true || { echo 'Uyuni database did not become ready.' >&2; exit 2; }

docker run --rm --network uyuni-eval-net \
    -v "$repo_root/testsuite:/testsuite:ro" \
    -v "$runtime_dir/ssl:/ssl" -v "$runtime_dir/tmp:/tmp" \
    "$image_name" bash /testsuite/podman_runner/generate_certificates.sh

docker run -d --name uyuni-vex-e2e-server --hostname server \
    --network uyuni-eval-net --network-alias server --privileged --cgroupns=host \
    --volumes-from uyuni-eval-server -p 8443:443 -p 8080:80 \
    -v "$repo_root/spacewalk/setup/share/tomcat_java_opts_suse.conf:/etc/tomcat/conf.d/tomcat_java_opts_suse.conf" \
    -v "$repo_root/package.json:/package.json" \
    -v "$repo_root/susemanager-utils:/susemanager-utils" \
    -v "$repo_root/containers/server-image/root/usr/lib/entrypoint-lib.sh:/usr/lib/entrypoint-lib.sh" \
    -v "$repo_root/package-lock.json:/package-lock.json" \
    -v "$repo_root/schema/spacewalk/spacewalk-schema-upgrade:/usr/bin/spacewalk-schema-upgrade" \
    -v "$repo_root/schema/spacewalk/upgrade:/usr/share/susemanager/db/schema-upgrade" \
    -v "$repo_root/schema/reportdb/upgrade:/usr/share/susemanager/db/reportdb-schema-upgrade" \
    -v "$repo_root/.npmrc:/.npmrc" \
    -v "$repo_root/containers/server-image/root/docker-entrypoint-init.d:/docker-entrypoint-init.d" \
    -v "$repo_root/java:/java" -v "$repo_root/susemanager:/susemanager" \
    -v "$repo_root/testsuite:/testsuite" \
    -v "$repo_root/spacewalk/uyuni-setup-reportdb/bin/uyuni-setup-reportdb-user:/usr/bin/uyuni-setup-reportdb-user" \
    -v "$repo_root/spacewalk/setup/share/tomcat_java_opts.conf:/etc/tomcat/conf.d/tomcat_java_opts.conf" \
    -v "$repo_root/python/billingdataservice/billing-data-service.service:/usr/lib/systemd/system/billing-data-service.service" \
    -v "$repo_root/web:/web" -v "$repo_root/client:/client" \
    -v "$repo_root/java/conf/default/rhn_taskomatic_daemon.conf:/usr/share/rhn/config-defaults/rhn_taskomatic_daemon.conf" \
    -v "$repo_root/branding:/branding" \
    -v "$runtime_dir/ssl/ca.crt:/usr/share/susemanager/salt/certs/RHN-ORG-TRUSTED-SSL-CERT" \
    -v "$runtime_dir/ssl/ca.crt:/etc/pki/trust/anchors/LOCAL-RHN-ORG-TRUSTED-SSL-CERT" \
    -v "$runtime_dir/ssl/server.key:/etc/pki/tls/private/spacewalk.key" \
    -v "$runtime_dir/ssl/server.crt:/etc/pki/tls/certs/spacewalk.crt" \
    -v "$runtime_dir/ssl/ca.crt:/etc/pki/trust/anchors/DB-RHN-ORG-TRUSTED-SSL-CERT" \
    -v "$runtime_dir/ssl/ca.crt:/srv/www/htdocs/pub/RHN-ORG-TRUSTED-SSL-CERT" \
    -v "$runtime_dir/tmp:/tmp" \
    "$image_name" /docker-entrypoint-init

server_ready=false
for _ in $(seq 1 60); do
    if test "$(docker inspect --format '{{.State.Health.Status}}' uyuni-vex-e2e-server)" = healthy; then
        server_ready=true
        break
    fi
    sleep 2
done
test "$server_ready" = true || { echo 'Temporary Uyuni server did not become healthy.' >&2; exit 2; }
