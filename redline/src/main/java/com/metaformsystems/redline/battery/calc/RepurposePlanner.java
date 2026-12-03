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
import java.util.Map;
import java.util.TreeMap;

import static com.metaformsystems.redline.battery.calc.JsonMaps.list;
import static com.metaformsystems.redline.battery.calc.JsonMaps.map;
import static com.metaformsystems.redline.battery.calc.JsonMaps.number;
import static com.metaformsystems.redline.battery.calc.JsonMaps.path;
import static com.metaformsystems.redline.battery.calc.JsonMaps.round;
import static com.metaformsystems.redline.battery.calc.JsonMaps.string;

/**
 * Checks whether a set of used EV batteries can be combined into one repurposed industrial battery and works out the
 * data of the new battery (UC1). Pure logic: it only looks at the fetched passports and state-of-health data.
 * <p>
 * Assumptions, stated so they can be challenged: the packs are connected in parallel (same nominal voltage, capacities
 * add up), and the usable capacity of each pack is its rated capacity times its current state of health.
 */
public final class RepurposePlanner {

    private RepurposePlanner() {
    }

    /**
     * One source battery as fetched over the dataspace.
     *
     * @param providerDid    DID of the original economic operator
     * @param passportAssetId the original passport asset
     * @param passport       full passport content (public and legitimateInterest sections)
     * @param passportVersion version of the fetched passport
     * @param stateOfHealth  fetched SoH stream view; its {@code latest} entry is used
     */
    public record Source(String providerDid, String passportAssetId, Map<String, Object> passport, long passportVersion,
                         Map<String, Object> stateOfHealth) {
    }

    /**
     * @param accepted   true if the batteries can be combined
     * @param problems   reasons for rejection (empty if accepted)
     * @param warnings   things worth knowing that do not block the repurposing
     * @param technical  technical data of the new battery
     * @param materials  combined materials of the source batteries
     * @param substances combined substances of concern
     * @param links      links to the original passports
     * @param embodiedCarbonKgCo2e carbon footprint of the original batteries, for information only
     */
    public record Plan(boolean accepted, List<String> problems, List<String> warnings, Map<String, Object> technical,
                       List<Map<String, Object>> materials, List<Map<String, Object>> substances,
                       List<Map<String, Object>> links, double embodiedCarbonKgCo2e) {
    }

    public static Plan plan(List<Source> sources, double minStateOfHealth) {
        var problems = new ArrayList<String>();
        var warnings = new ArrayList<String>();
        if (sources == null || sources.isEmpty()) {
            problems.add("Select at least one source battery");
            return new Plan(false, problems, warnings, Map.of(), List.of(), List.of(), List.of(), 0);
        }

        String chemistry = null;
        Double voltage = null;
        var capacity = 0.0;
        var energy = 0.0;
        var weight = 0.0;
        var embodied = 0.0;
        var materials = new TreeMap<String, double[]>();
        var substances = new ArrayList<Map<String, Object>>();
        var links = new ArrayList<Map<String, Object>>();

        for (var source : sources) {
            var publicPart = map(source.passport(), PassportDocumentBuilder.SECTION_PUBLIC);
            var restricted = map(source.passport(), PassportDocumentBuilder.SECTION_RESTRICTED);
            var technical = map(publicPart, "technical");
            var batteryId = string(publicPart, "batteryId");
            var label = batteryId != null ? batteryId : source.passportAssetId();

            if (publicPart.isEmpty()) {
                problems.add(label + ": passport could not be read");
                continue;
            }
            if (restricted.isEmpty()) {
                problems.add(label + ": restricted passport data is missing (legitimate-interest access required)");
            }
            var status = string(publicPart, "status");
            if ("WASTE".equalsIgnoreCase(status)) {
                problems.add(label + ": battery is declared waste and cannot be repurposed");
            }

            var latest = map(source.stateOfHealth(), "latest");
            if (latest.isEmpty()) {
                problems.add(label + ": no state-of-health reading available");
                continue;
            }
            var soh = number(latest, "stateOfHealth", 0);
            if (soh < minStateOfHealth) {
                problems.add("%s: state of health %.1f %% is below the minimum of %.1f %%".formatted(label, soh, minStateOfHealth));
            }
            var event = string(latest, "event");
            if (event != null && event.toUpperCase().contains("ACCIDENT")) {
                problems.add(label + ": an accident was reported, the battery needs a safety assessment first");
            }

            var thisChemistry = string(technical, "chemistry");
            if (chemistry == null) {
                chemistry = thisChemistry;
            } else if (thisChemistry == null || !chemistry.equalsIgnoreCase(thisChemistry)) {
                problems.add("%s: chemistry %s does not match %s".formatted(label, thisChemistry, chemistry));
            }
            var thisVoltage = number(technical, "nominalVoltageV", 0);
            if (voltage == null) {
                voltage = thisVoltage;
            } else if (voltage > 0 && Math.abs(thisVoltage - voltage) / voltage > 0.05) {
                problems.add("%s: nominal voltage %.0f V differs from %.0f V by more than 5 %%".formatted(label, thisVoltage, voltage));
            }

            var ratedCapacity = number(technical, "ratedCapacityAh", 0);
            var ratedEnergy = number(technical, "ratedEnergyKWh", 0);
            capacity += ratedCapacity * soh / 100.0;
            energy += ratedEnergy * soh / 100.0;
            weight += number(map(publicPart, "identification"), "weightKg", 0);
            embodied += number(map(publicPart, "carbonFootprint"), "totalKgCo2e", 0);

            SupplyChainCalculator.addMaterials(materials, list(restricted, "detailedComposition"), 1.0);
            for (var substance : list(restricted, "substancesOfConcern")) {
                var entry = new LinkedHashMap<String, Object>(substance);
                entry.put("location", "original battery " + label);
                substances.add(entry);
            }

            if (soh < minStateOfHealth + 5 && soh >= minStateOfHealth) {
                warnings.add("%s is close to the minimum state of health (%.1f %%)".formatted(label, soh));
            }

            var link = new LinkedHashMap<String, Object>();
            link.put("passportId", string(publicPart, "passportId"));
            link.put("passportAssetId", source.passportAssetId());
            link.put("passportVersion", source.passportVersion());
            link.put("batteryId", batteryId);
            link.put("providerDid", source.providerDid());
            link.put("manufacturer", string(path(publicPart, "identification", "manufacturer"), "name"));
            link.put("stateOfHealthAtRepurposing", round(soh, 2));
            link.put("cycleCountAtRepurposing", (long) number(latest, "cycleCount", 0));
            link.put("ratedEnergyKWh", ratedEnergy);
            links.add(link);
        }

        var technical = new LinkedHashMap<String, Object>();
        technical.put("chemistry", chemistry);
        technical.put("nominalVoltageV", voltage);
        technical.put("ratedCapacityAh", round(capacity, 1));
        technical.put("ratedEnergyKWh", round(energy, 2));
        technical.put("weightKg", round(weight, 1));

        return new Plan(problems.isEmpty(), problems, warnings, technical,
                SupplyChainCalculator.materialList(materials), substances, links, round(embodied, 1));
    }
}
