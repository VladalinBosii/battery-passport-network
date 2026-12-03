--
--  Copyright (c) 2026 Metaform Systems, Inc.
--
--  This program and the accompanying materials are made available under the
--  terms of the Apache License, Version 2.0 which is available at
--  https://www.apache.org/licenses/LICENSE-2.0
--
--  SPDX-License-Identifier: Apache-2.0
--
--  Contributors:
--       Metaform Systems, Inc. - initial API and implementation
--

-- THIS SCHEMA HAS BEEN WRITTEN AND TESTED ONLY FOR POSTGRES

CREATE TABLE IF NOT EXISTS battery_resource (
    id            VARCHAR PRIMARY KEY,
    owner         VARCHAR NOT NULL,
    kind          VARCHAR NOT NULL,
    version       BIGINT  NOT NULL,
    content_hash  VARCHAR NOT NULL,
    content       JSONB   NOT NULL,
    created_at    BIGINT  NOT NULL,
    updated_at    BIGINT  NOT NULL
);

CREATE INDEX IF NOT EXISTS battery_resource_owner_kind_idx ON battery_resource (owner, kind);

CREATE TABLE IF NOT EXISTS battery_soh_reading (
    resource_id      VARCHAR          NOT NULL REFERENCES battery_resource (id) ON DELETE CASCADE,
    ts               BIGINT           NOT NULL,
    state_of_health  DOUBLE PRECISION NOT NULL,
    capacity_ah      DOUBLE PRECISION NOT NULL,
    cycle_count      BIGINT           NOT NULL,
    temperature_c    DOUBLE PRECISION NOT NULL,
    event            VARCHAR,
    PRIMARY KEY (resource_id, ts)
);
