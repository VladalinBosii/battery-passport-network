#!/usr/bin/env bash
#
#  Copyright (c) 2026 Metaform Systems, Inc.
#
#  This program and the accompanying materials are made available under the
#  terms of the Apache License, Version 2.0 which is available at
#  https://www.apache.org/licenses/LICENSE-2.0
#
#  SPDX-License-Identifier: Apache-2.0
#
# Builds the four images of the Battery Passport Network demo and loads them into the KinD cluster.
# Expects the four repositories next to each other, each on branch demo/battery-dpp:
#
#   <workspace>/jad-mod   <workspace>/redline-mod   <workspace>/edc-public-participant-portal-mod   <workspace>/cfm
#
# Usage (from jad-mod):  ./scripts/build-battery-images.sh [--skip-tests]
set -euo pipefail

WORKSPACE="${WORKSPACE:-$(cd "$(dirname "$0")/../.." && pwd)}"
CLUSTER="${KIND_CLUSTER:-edcv}"
TAG="${TAG:-battery-dpp}"
REGISTRY="${REGISTRY:-ghcr.io/vladalinbosii}"
GRADLE_ARGS=()
RUN_TESTS=1
if [[ "${1:-}" == "--skip-tests" ]]; then
  GRADLE_ARGS+=("-x" "test")
  RUN_TESTS=0
fi

log() { echo -e "\n=== $*"; }
need() { [[ -d "$1" ]] || { echo "Missing $1 (set WORKSPACE)"; exit 1; }; }

need "$WORKSPACE/jad-mod"
need "$WORKSPACE/redline-mod"
need "$WORKSPACE/edc-public-participant-portal-mod"
need "$WORKSPACE/cfm"

log "1/4 Data plane with the battery extension"
(cd "$WORKSPACE/jad-mod" && ./gradlew "${GRADLE_ARGS[@]}" :extensions:data-plane-battery:build :launchers:dataplane:dockerize)
docker tag ghcr.io/metaform/jad/dataplane:latest "$REGISTRY/dataplane:$TAG"

log "2/4 Redline"
(cd "$WORKSPACE/redline-mod" && ./gradlew "${GRADLE_ARGS[@]}" build && docker build -t "$REGISTRY/redline-mod:$TAG" .)

log "3/4 Portal"
(cd "$WORKSPACE/edc-public-participant-portal-mod" && docker build -t "$REGISTRY/edc-public-participant-portal-mod:$TAG" .)

log "4/4 CFM tenant manager (join with roles)"
(cd "$WORKSPACE/cfm" && { [[ $RUN_TESTS == 0 ]] || go test ./tmanager/...; } \
  && docker build -f docker/Dockerfile.tmanager.dockerfile -t "$REGISTRY/tmanager:$TAG" .)

log "Loading images into KinD cluster $CLUSTER"
for image in dataplane redline-mod edc-public-participant-portal-mod tmanager; do
  kind load docker-image "$REGISTRY/$image:$TAG" -n "$CLUSTER"
done

log "Done. Restart running deployments to pick up the new images:"
echo "kubectl -n edc-v rollout restart deployment/dataplane deployment/redline deployment/jad-web-ui deployment/cfm-tenant-manager"
