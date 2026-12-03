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

package com.metaformsystems.redline.battery.edc;

import java.util.Map;

/**
 * Reads asset properties from a catalog dataset. Depending on JSON-LD compaction a property arrives as
 * {@code endpointUrl}, {@code edc:endpointUrl} or with the full EDC namespace, and it may sit at the top level or in a
 * nested {@code properties} object. This helper hides those variations.
 */
public final class DatasetProperties {

    public static final String EDC_NAMESPACE = "https://w3id.org/edc/v0.0.1/ns/";

    private DatasetProperties() {
    }

    public static String get(Map<String, Object> properties, String key) {
        if (properties == null) {
            return null;
        }
        var direct = lookup(properties, key);
        if (direct != null) {
            return direct;
        }
        for (var nestedKey : new String[]{"properties", "edc:properties", EDC_NAMESPACE + "properties"}) {
            if (properties.get(nestedKey) instanceof Map<?, ?> nested) {
                @SuppressWarnings("unchecked")
                var value = lookup((Map<String, Object>) nested, key);
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private static String lookup(Map<String, Object> properties, String key) {
        for (var candidate : new String[]{key, "edc:" + key, EDC_NAMESPACE + key}) {
            var value = properties.get(candidate);
            if (value instanceof String s && !s.isBlank()) {
                return s;
            }
            if (value instanceof Map<?, ?> m && m.get("@value") instanceof String s && !s.isBlank()) {
                return s;
            }
        }
        return null;
    }
}
