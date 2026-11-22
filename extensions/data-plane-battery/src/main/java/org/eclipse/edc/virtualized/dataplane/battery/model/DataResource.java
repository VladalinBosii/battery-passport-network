/*
 *  Copyright (c) 2026 Metaform Systems, Inc.
 *
 *  This program and the accompanying materials are made available under the
 *  terms of the Apache License, Version 2.0 which is available at
 *  https://www.apache.org/licenses/LICENSE-2.0
 *
 *  SPDX-License-Identifier: Apache-2.0
 *
 *  Contributors:
 *       Metaform Systems, Inc. - initial API and implementation
 *
 */

package org.eclipse.edc.virtualized.dataplane.battery.model;

import java.util.Map;

/**
 * A data product that a participant serves through the shared data plane. The id is identical to the EDC asset id,
 * which is what the Siglet token's dataset claim refers to.
 *
 * @param id               resource id (= EDC asset id)
 * @param owner            participant context id of the economic operator that owns the data
 * @param kind             what the content is
 * @param version          incremented by the store on every content change
 * @param contentHash      SHA-256 of the canonical JSON content, used by consumers to detect changes cheaply
 * @param content          the JSON content
 * @param createdAt        epoch millis
 * @param updatedAt        epoch millis
 */
public record DataResource(
        String id,
        String owner,
        ResourceKind kind,
        long version,
        String contentHash,
        Map<String, Object> content,
        long createdAt,
        long updatedAt
) {

    public static final String PUBLIC_SECTION = "public";

    /**
     * Returns the part of a passport that anyone may see when scanning the QR code (Annex XIII point 1). Only passports
     * have a public part; for all other kinds an empty map is returned.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> publicView() {
        if (kind != ResourceKind.PASSPORT || content == null) {
            return Map.of();
        }
        var section = content.get(PUBLIC_SECTION);
        if (section instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }
}
