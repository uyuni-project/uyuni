# Environment and reproduction prerequisites

The recorded run used a retained local Uyuni lab with stopped containers
`uyuni-eval-server` and `uyuni-eval-db`, their volumes, and Docker network
`uyuni-eval-net`. The bundle's setup script creates a disposable
`uyuni-vex-e2e-server`, starts the retained PostgreSQL database when needed,
and mounts source from the current checkout. It never targets an external
Uyuni instance. Ports 8443 and 8080 must be available.

The checkout must contain commit
`9027c0c3a59995aaf2154dea66e4b17829c076d0` and the production VEX
source under `java/core/src/main` and `python/spacewalk/server/vex/vex` must
match that commit. The server image is
`ghcr.io/uyuni-project/uyuni/ci-test-server-all-in-one-dev:master`, as in the
recorded run. It needs Java, Python 3, and psycopg2. The existing lab must
contain system `leap156-eval` (ID 1000010002), CPE
`cpe:/o:opensuse:leap:15.6`, and installed `curl`
`8.14.1-150600.4.40.1`. The lab's standard CI administrator account must be
usable; `scripts/bootstrap_account.py` reads its definition from the checked
out test suite at runtime and creates a dedicated account through
`user.create`, assigning the local organization administrator role needed to
see the target system. No administrator credential is copied into this bundle.

The source checkout is an unavoidable dependency: the scripts compile the
production Java classes, copy the real Python parser, and use the checkout's
container entrypoint and test certificate generator. Paths within the bundle
are resolved relative to `softwarex-validation/`; temporary runtime state is
confined to `/tmp/uyuni-vex-softwarex/`. The preserved evidence documents the
2026-12-14 run; a new run may differ if the retained lab or mutable container
image changes. Cleanup removes the dedicated account and synthetic rows, then
the disposable server and temporary runtime. It restores the database's
original running/stopped state.
