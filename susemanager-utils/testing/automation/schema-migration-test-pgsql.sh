#! /bin/sh

# SPDX-FileCopyrightText: 2026 SUSE LLC
#
# SPDX-License-Identifier: Apache-2.0

SCRIPT=$(basename ${0})
EXECUTOR="${EXECUTOR:=docker}"

if [ -z ${PRODUCT+x} ];then
    VPRODUCT="VERSION.Uyuni"
else
    VPRODUCT="VERSION.${PRODUCT}"
fi

while getopts 'P:ph' option
do
    case ${option} in
        P) VPRODUCT="VERSION.${OPTARG}" ;;
        p) EXECUTOR="podman" ;;
        h) echo "Usage ${SCRIPT} [-P PRODUCT]";exit 2;;
    esac
done

HERE=`dirname $0`

if [ ! -f ${HERE}/${VPRODUCT} ];then
   echo "${VPRODUCT} does not exist"
   exit 3
fi

echo "Loading ${VPRODUCT}"
. ${HERE}/${VPRODUCT}
GITROOT=`readlink -f ${HERE}/../../../`

# File created by Gitarro (in parent dir) or GitHub Actions (in repo root)
if [ -f "${GITROOT}/.gitarro_pr.json" ]; then
  GITARRO_JSON="${GITROOT}/.gitarro_pr.json"
else
  GITARRO_JSON="${GITROOT}/../.gitarro_pr.json"
  if [ -f "${GITARRO_JSON}" ]; then
    cp "${GITARRO_JSON}" "${GITROOT}"
  fi
fi
GITARRO_JSON_CONTAINER="/manager/.gitarro_pr.json"

# we need a special (old) baseimage to migrate to current schema
$EXECUTOR pull $REGISTRY/$PGSQL_CONTAINER

# Check if we run for PR or not
if [ -f ${GITARRO_JSON} ]; then
  echo "Running from PR"
  IDEMPOTENCY_PARAMS=" -p ${GITARRO_JSON_CONTAINER}"
else 
  echo "Running from Branch"
  IDEMPOTENCY_PARAMS=" -v ${IDEMPOTENCY_SCHEMA_BASE_VERSION}"  
fi

INITIAL_CMD="/manager/susemanager-utils/testing/automation/initial-objects.sh"
MIGRATION_TEST="/manager/susemanager-utils/testing/docker/scripts/schema_migration_test_pgsql.sh \"${SCHEMA_PACKAGES}\""
IDEMPOTENCY_TEST="/manager/susemanager-utils/testing/docker/scripts/schema_idempotency_test_pgsql.py ${IDEMPOTENCY_PARAMS}"
SCRATCH_VS_UPGRADE_TEST="/manager/susemanager-utils/testing/docker/scripts/schema_scratch_vs_upgrade_test_pgsql.py"
CHOWN_CMD="/manager/susemanager-utils/testing/automation/chown-objects.sh $(id -u) $(id -g)"

$EXECUTOR run --privileged --rm=true -v "$GITROOT:/manager" $REGISTRY/$PGSQL_CONTAINER /bin/bash -c "${INITIAL_CMD}; ${MIGRATION_TEST} && ${IDEMPOTENCY_TEST} && ${SCRATCH_VS_UPGRADE_TEST}; RET=\${?}; ${CHOWN_CMD} && exit \${RET}"
