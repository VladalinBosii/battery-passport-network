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

package org.eclipse.edc.virtualized.dataplane.battery.api;

import org.eclipse.edc.virtualized.dataplane.battery.model.DataResource;
import org.eclipse.edc.virtualized.dataplane.battery.model.ResourceKind;
import org.eclipse.edc.virtualized.dataplane.battery.model.SohReading;
import org.eclipse.edc.virtualized.dataplane.battery.store.BatteryDataStore;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the JSON views returned by the APIs, so all endpoints use the same envelope.
 */
final class ResourceViews {

    private ResourceViews() {
    }

    static Map<String, Object> metadata(DataResource resource) {
        var view = new LinkedHashMap<String, Object>();
        view.put("id", resource.id());
        view.put("kind", resource.kind().name());
        view.put("owner", resource.owner());
        view.put("version", resource.version());
        view.put("contentHash", resource.contentHash());
        view.put("createdAt", resource.createdAt());
        view.put("updatedAt", resource.updatedAt());
        return view;
    }

    static Map<String, Object> fullView(DataResource resource) {
        var view = metadata(resource);
        view.put("content", resource.content());
        return view;
    }

    /**
     * What a consumer with a valid contract receives. The owner (an internal participant context id) is not exposed.
     */
    static Map<String, Object> consumerView(DataResource resource, BatteryDataStore store, long since, int limit) {
        var view = fullView(resource);
        view.remove("owner");
        if (resource.kind() == ResourceKind.SOH_STREAM) {
            view.put("latest", toMap(store.latestReading(resource.id())));
            view.put("readings", store.readings(resource.id(), since, limit).stream().map(ResourceViews::toMap).toList());
        }
        return view;
    }

    static Map<String, Object> publicPassportView(DataResource resource) {
        var view = new LinkedHashMap<String, Object>();
        view.put("id", resource.id());
        view.put("version", resource.version());
        view.put("updatedAt", resource.updatedAt());
        view.put("accessLevel", "PUBLIC");
        view.putAll(resource.publicView());
        return view;
    }

    /**
     * One line of the public passport register: identification only, taken from the public section.
     */
    static Map<String, Object> publicSummary(DataResource resource) {
        var pub = resource.publicView();
        var summary = new LinkedHashMap<String, Object>();
        summary.put("id", resource.id());
        summary.put("updatedAt", resource.updatedAt());
        for (var key : List.of("batteryId", "batteryModel", "category", "status")) {
            summary.put(key, pub.get(key));
        }
        if (pub.get("identification") instanceof Map<?, ?> identification) {
            summary.put("manufacturer", identification.get("manufacturer"));
            summary.put("manufacturingPlace", identification.get("manufacturingPlace"));
        }
        if (pub.get("technical") instanceof Map<?, ?> technical) {
            summary.put("chemistry", technical.get("chemistry"));
        }
        return summary;
    }

    static Map<String, Object> toMap(SohReading reading) {
        if (reading == null) {
            return null;
        }
        var map = new LinkedHashMap<String, Object>();
        map.put("timestamp", reading.timestamp());
        map.put("stateOfHealth", reading.stateOfHealth());
        map.put("capacityAh", reading.capacityAh());
        map.put("cycleCount", reading.cycleCount());
        map.put("temperatureC", reading.temperatureC());
        if (reading.event() != null) {
            map.put("event", reading.event());
        }
        return map;
    }

    static List<Map<String, Object>> toMaps(List<SohReading> readings) {
        return readings.stream().map(ResourceViews::toMap).toList();
    }
}
