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

package com.metaformsystems.redline.battery.calc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Null-safe accessors for JSON content held as {@code Map<String, Object>}.
 */
public final class JsonMaps {

    private JsonMaps() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object source, String key) {
        if (source instanceof Map<?, ?> m && m.get(key) instanceof Map<?, ?> value) {
            return (Map<String, Object>) value;
        }
        return Map.of();
    }

    /**
     * Follows a path of nested maps, for example {@code path(doc, "public", "carbonFootprint")}.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> path(Object source, String... keys) {
        Map<String, Object> current = source instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        for (var key : keys) {
            current = map(current, key);
        }
        return current;
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> list(Object source, String key) {
        var result = new ArrayList<Map<String, Object>>();
        if (source instanceof Map<?, ?> m && m.get(key) instanceof List<?> values) {
            for (var value : values) {
                if (value instanceof Map<?, ?> entry) {
                    result.add((Map<String, Object>) entry);
                }
            }
        }
        return result;
    }

    public static String string(Object source, String key) {
        if (source instanceof Map<?, ?> m && m.get(key) != null) {
            return String.valueOf(m.get(key));
        }
        return null;
    }

    public static double number(Object source, String key, double fallback) {
        if (source instanceof Map<?, ?> m) {
            var value = m.get(key);
            if (value instanceof Number n) {
                return n.doubleValue();
            }
            if (value instanceof String s && !s.isBlank()) {
                try {
                    return Double.parseDouble(s.trim());
                } catch (NumberFormatException ignored) {
                    return fallback;
                }
            }
        }
        return fallback;
    }

    public static Double numberOrNull(Object source, String key) {
        var value = number(source, key, Double.NaN);
        return Double.isNaN(value) ? null : value;
    }

    /**
     * Rounds for presentation: keeps the stored figures readable without losing meaningful precision.
     */
    public static double round(double value, int decimals) {
        var factor = Math.pow(10, decimals);
        return Math.round(value * factor) / factor;
    }
}
