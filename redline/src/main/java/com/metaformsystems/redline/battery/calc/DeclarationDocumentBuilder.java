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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.metaformsystems.redline.battery.calc.JsonMaps.map;
import static com.metaformsystems.redline.battery.calc.JsonMaps.numberOrNull;
import static com.metaformsystems.redline.battery.calc.JsonMaps.string;

/**
 * Builds the material declaration a supplier publishes (UC2). Its carbon footprint, materials and substances are the
 * supplier's own data plus everything rolled up from the supplier's own suppliers, so a declaration can itself be an
 * input of the next tier (steel mill → housing maker → battery maker).
 */
public final class DeclarationDocumentBuilder {

    private DeclarationDocumentBuilder() {
    }

    public static Map<String, Object> build(String declarationId, Map<String, Object> spec, Map<String, Object> rollUp) {
        var safeSpec = spec == null ? Map.<String, Object>of() : spec;
        var safeRollUp = rollUp == null ? Map.<String, Object>of() : rollUp;

        var document = new LinkedHashMap<String, Object>();
        document.put("declarationId", declarationId);
        document.put("component", string(safeSpec, "component"));
        document.put("unit", string(safeSpec, "unit") != null ? string(safeSpec, "unit") : "piece");
        document.put("massKgPerUnit", numberOrNull(safeSpec, "massKgPerUnit"));
        document.put("supplier", map(safeSpec, "supplier"));
        document.put("productionSite", string(safeSpec, "productionSite"));
        document.put("steelRoute", string(safeSpec, "steelRoute"));
        document.put("methodology", string(safeSpec, "methodology"));
        document.put("verification", string(safeSpec, "verification"));
        document.put("carbonFootprint", map(safeRollUp, "carbonFootprint"));
        document.put("materials", safeRollUp.getOrDefault("materials", List.of()));
        document.put("substancesOfConcern", safeRollUp.getOrDefault("substancesOfConcern", List.of()));
        document.put("inputsComplete", safeRollUp.getOrDefault("inputsComplete", true));
        document.put("missingInputs", safeRollUp.getOrDefault("missingInputs", List.of()));
        return document;
    }
}
