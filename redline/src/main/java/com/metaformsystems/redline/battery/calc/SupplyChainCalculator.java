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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static com.metaformsystems.redline.battery.calc.JsonMaps.list;
import static com.metaformsystems.redline.battery.calc.JsonMaps.map;
import static com.metaformsystems.redline.battery.calc.JsonMaps.number;
import static com.metaformsystems.redline.battery.calc.JsonMaps.round;
import static com.metaformsystems.redline.battery.calc.JsonMaps.string;

/**
 * Rolls supplier declarations up into the figures of the product that consumes them (UC2).
 * <p>
 * Every product (a material declaration or a battery) has its own data (own process emissions, own materials, own
 * substances) and zero or more inputs. Each input is a supplier declaration fetched over the dataspace, used
 * {@code quantity} times per unit of the product. The result is per unit of the product:
 * <ul>
 *     <li>carbon footprint = own process emissions + sum(quantity x supplier total per unit)</li>
 *     <li>materials = own materials + sum(quantity x supplier materials), merged by material name</li>
 *     <li>substances of concern = union, with the component they come from</li>
 * </ul>
 * The calculation is pure, so the same inputs always give the same output and it can be tested in isolation.
 */
public final class SupplyChainCalculator {

    private SupplyChainCalculator() {
    }

    /**
     * One input of a product as used by the calculation.
     *
     * @param component          what the input is, for example "Battery housing"
     * @param supplierDid        DID of the supplier
     * @param assetId            the supplier's declaration asset
     * @param quantity           how many units of the input go into one unit of the product
     * @param declaration        the fetched declaration content, or null if it could not be fetched
     * @param declarationVersion version of the fetched declaration, 0 if unknown
     */
    public record Input(String component, String supplierDid, String assetId, double quantity,
                        Map<String, Object> declaration, long declarationVersion) {
    }

    /**
     * @param ownData product's own data: {@code ownProcessKgCo2ePerUnit}, {@code materials}, {@code substancesOfConcern}
     * @param inputs  the product's inputs
     * @return the rolled-up figures, in the same shape a material declaration publishes them
     */
    public static Map<String, Object> rollUp(Map<String, Object> ownData, List<Input> inputs) {
        var own = number(ownData, "ownProcessKgCo2ePerUnit", 0);
        var materials = new TreeMap<String, double[]>(); // name -> {massKg, recycledMassKg}
        var substances = new ArrayList<Map<String, Object>>();
        var contributions = new ArrayList<Map<String, Object>>();
        var missing = new ArrayList<String>();

        addMaterials(materials, list(ownData, "materials"), 1.0);
        addSubstances(substances, list(ownData, "substancesOfConcern"), "own production", false);

        var inputsTotal = 0.0;
        for (var input : inputs) {
            if (input.declaration() == null || input.declaration().isEmpty()) {
                missing.add(input.component());
                continue;
            }
            var perUnit = number(map(input.declaration(), "carbonFootprint"), "totalKgCo2ePerUnit", 0);
            var contribution = perUnit * input.quantity();
            inputsTotal += contribution;

            var line = new LinkedHashMap<String, Object>();
            line.put("component", input.component());
            line.put("supplierDid", input.supplierDid());
            line.put("supplierName", string(map(input.declaration(), "supplier"), "name"));
            line.put("declarationAssetId", input.assetId());
            line.put("declarationVersion", input.declarationVersion());
            line.put("quantity", input.quantity());
            line.put("kgCo2ePerUnit", round(perUnit, 4));
            line.put("kgCo2e", round(contribution, 3));
            contributions.add(line);

            addMaterials(materials, list(input.declaration(), "materials"), input.quantity());
            addSubstances(substances, list(input.declaration(), "substancesOfConcern"), input.component(), true);
        }

        var carbon = new LinkedHashMap<String, Object>();
        carbon.put("ownProcessKgCo2ePerUnit", round(own, 3));
        carbon.put("inputsKgCo2ePerUnit", round(inputsTotal, 3));
        carbon.put("totalKgCo2ePerUnit", round(own + inputsTotal, 3));
        carbon.put("contributions", contributions);

        var result = new LinkedHashMap<String, Object>();
        result.put("carbonFootprint", carbon);
        result.put("materials", materialList(materials));
        result.put("substancesOfConcern", substances);
        result.put("inputsComplete", missing.isEmpty());
        result.put("missingInputs", missing);
        return result;
    }

    /**
     * Recycled share per material (0..1), taken from a rolled-up materials list. Materials that are not present are
     * left out rather than reported as 0, because "not declared" and "0 % recycled" mean different things.
     */
    public static Map<String, Object> recycledShares(List<Map<String, Object>> materials, List<String> materialNames) {
        var result = new LinkedHashMap<String, Object>();
        for (var name : materialNames) {
            for (var material : materials) {
                if (name.equalsIgnoreCase(string(material, "material"))) {
                    result.put(name, number(material, "recycledShare", 0));
                }
            }
        }
        return result;
    }

    static void addMaterials(Map<String, double[]> target, List<Map<String, Object>> materials, double factor) {
        for (var material : materials) {
            var name = string(material, "material");
            if (name == null || name.isBlank()) {
                continue;
            }
            var mass = number(material, "massKg", 0) * factor;
            var share = clampShare(number(material, "recycledShare", 0));
            var totals = target.computeIfAbsent(name.trim().toLowerCase(Locale.ROOT), k -> new double[2]);
            totals[0] += mass;
            totals[1] += mass * share;
        }
    }

    /**
     * @param overrideLocation true for supplier substances: the location becomes the component they arrive in, which
     *                         is what the next tier needs to know (where in my product is it?)
     */
    private static void addSubstances(List<Map<String, Object>> target, List<Map<String, Object>> substances, String location,
                                      boolean overrideLocation) {
        for (var substance : substances) {
            var entry = new LinkedHashMap<String, Object>(substance);
            if (overrideLocation) {
                entry.put("location", location);
            } else {
                entry.putIfAbsent("location", location);
            }
            var duplicate = target.stream().anyMatch(existing ->
                    equalsIgnoreCase(string(existing, "name"), string(entry, "name"))
                            && equalsIgnoreCase(string(existing, "location"), string(entry, "location")));
            if (!duplicate) {
                target.add(entry);
            }
        }
    }

    static List<Map<String, Object>> materialList(Map<String, double[]> materials) {
        var result = new ArrayList<Map<String, Object>>();
        materials.forEach((name, totals) -> {
            var line = new LinkedHashMap<String, Object>();
            line.put("material", name);
            line.put("massKg", round(totals[0], 4));
            line.put("recycledMassKg", round(totals[1], 4));
            line.put("recycledShare", totals[0] > 0 ? round(totals[1] / totals[0], 4) : 0.0);
            result.add(line);
        });
        return result;
    }

    private static double clampShare(double share) {
        if (Double.isNaN(share)) {
            return 0;
        }
        return Math.max(0, Math.min(1, share));
    }

    private static boolean equalsIgnoreCase(String a, String b) {
        return a == null ? b == null : a.equalsIgnoreCase(b);
    }
}
