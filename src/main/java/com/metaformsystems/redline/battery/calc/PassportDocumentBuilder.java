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
import java.util.Set;

import static com.metaformsystems.redline.battery.calc.JsonMaps.list;
import static com.metaformsystems.redline.battery.calc.JsonMaps.map;
import static com.metaformsystems.redline.battery.calc.JsonMaps.number;
import static com.metaformsystems.redline.battery.calc.JsonMaps.numberOrNull;
import static com.metaformsystems.redline.battery.calc.JsonMaps.round;
import static com.metaformsystems.redline.battery.calc.JsonMaps.string;

/**
 * Builds the battery passport document from the operator's own data and the rolled-up supply chain figures.
 * <p>
 * The document has two sections that map to the access levels of Annex XIII of Regulation (EU) 2023/1542:
 * {@code public} (point 1, shown when the QR code is scanned) and {@code legitimateInterest} (points 2 and 4, only
 * served through an EDC contract to holders of the legitimate-interest credential). Section names follow the
 * DIN DKE SPEC 99100 categories in simplified form.
 */
public final class PassportDocumentBuilder {

    public static final String SECTION_PUBLIC = "public";
    public static final String SECTION_RESTRICTED = "legitimateInterest";

    /**
     * Materials for which Art. 8 sets recycled content targets.
     */
    public static final List<String> RECYCLED_CONTENT_MATERIALS = List.of("cobalt", "lithium", "nickel", "lead");

    private static final Set<String> CRITICAL_RAW_MATERIALS = Set.of("cobalt", "lithium", "natural graphite", "graphite", "nickel", "manganese");

    private PassportDocumentBuilder() {
    }

    /**
     * Everything the builder needs.
     *
     * @param passportId     passport (and EDC asset) id
     * @param status         ORIGINAL, REPURPOSED, REMANUFACTURED or WASTE
     * @param spec           the operator's own data (identification, technical data, own process emissions, ...)
     * @param rollUp         output of {@link SupplyChainCalculator#rollUp}
     * @param linkedPassports links to original passports (repurposed batteries), may be empty
     * @param stateOfHealth  reference to the live SoH stream: {@code assetId}, {@code providerDid}; may be empty
     */
    public record Input(String passportId, String status, Map<String, Object> spec, Map<String, Object> rollUp,
                        List<Map<String, Object>> linkedPassports, Map<String, Object> stateOfHealth) {
    }

    public static Map<String, Object> build(Input input) {
        var spec = input.spec() == null ? Map.<String, Object>of() : input.spec();
        var rollUp = input.rollUp() == null ? Map.<String, Object>of() : input.rollUp();
        var carbon = map(rollUp, "carbonFootprint");
        var materials = list(rollUp, "materials");
        var substances = list(rollUp, "substancesOfConcern");
        var links = input.linkedPassports() == null ? List.<Map<String, Object>>of() : input.linkedPassports();

        var document = new LinkedHashMap<String, Object>();
        document.put(SECTION_PUBLIC, publicSection(input, spec, carbon, materials, substances, links));
        document.put(SECTION_RESTRICTED, restrictedSection(input, spec, rollUp, carbon, materials, substances, links));
        return document;
    }

    private static Map<String, Object> publicSection(Input input, Map<String, Object> spec, Map<String, Object> carbon,
                                                     List<Map<String, Object>> materials, List<Map<String, Object>> substances,
                                                     List<Map<String, Object>> links) {
        var section = new LinkedHashMap<String, Object>();
        section.put("passportId", input.passportId());
        section.put("batteryId", string(spec, "batteryId"));
        section.put("batteryModel", string(spec, "batteryModel"));
        section.put("category", string(spec, "category"));
        section.put("status", input.status());

        var identification = new LinkedHashMap<String, Object>();
        identification.put("manufacturer", map(spec, "manufacturer"));
        identification.put("manufacturingDate", string(spec, "manufacturingDate"));
        identification.put("manufacturingPlace", string(spec, "manufacturingPlace"));
        identification.put("weightKg", numberOrNull(spec, "weightKg"));
        section.put("identification", identification);

        var technical = new LinkedHashMap<String, Object>();
        technical.put("chemistry", string(spec, "chemistry"));
        technical.put("ratedCapacityAh", numberOrNull(spec, "ratedCapacityAh"));
        technical.put("nominalVoltageV", numberOrNull(spec, "nominalVoltageV"));
        technical.put("ratedEnergyKWh", numberOrNull(spec, "ratedEnergyKWh"));
        technical.put("expectedLifetimeCycles", numberOrNull(spec, "expectedLifetimeCycles"));
        section.put("technical", technical);

        var total = number(carbon, "totalKgCo2ePerUnit", 0);
        var energy = number(spec, "ratedEnergyKWh", 0);
        var carbonPublic = new LinkedHashMap<String, Object>();
        carbonPublic.put("totalKgCo2e", round(total, 1));
        carbonPublic.put("kgCo2ePerKWh", energy > 0 ? round(total / energy, 2) : null);
        carbonPublic.put("supplyChainShare", total > 0 ? round(number(carbon, "inputsKgCo2ePerUnit", 0) / total, 3) : null);
        carbonPublic.put("methodology", string(spec, "methodology"));
        carbonPublic.put("performanceClass", "not yet assigned (delegated act pending)");
        section.put("carbonFootprint", carbonPublic);

        section.put("recycledContent", SupplyChainCalculator.recycledShares(materials, RECYCLED_CONTENT_MATERIALS));

        var hazardous = new ArrayList<Map<String, Object>>();
        for (var substance : substances) {
            var entry = new LinkedHashMap<String, Object>();
            entry.put("name", string(substance, "name"));
            entry.put("casNumber", string(substance, "casNumber"));
            if (hazardous.stream().noneMatch(h -> String.valueOf(h.get("name")).equals(String.valueOf(entry.get("name"))))) {
                hazardous.add(entry);
            }
        }
        section.put("hazardousSubstances", hazardous);

        var critical = new ArrayList<String>();
        for (var material : materials) {
            var name = string(material, "material");
            if (name != null && CRITICAL_RAW_MATERIALS.contains(name.toLowerCase())) {
                critical.add(name);
            }
        }
        section.put("criticalRawMaterials", critical);
        section.put("originalPassportCount", links.size());
        section.put("restrictedDataNotice",
                "Detailed composition, dismantling information and battery-specific data (Annex XIII points 2 and 4) "
                        + "are available to persons with a legitimate interest through an EDC contract.");
        return section;
    }

    private static Map<String, Object> restrictedSection(Input input, Map<String, Object> spec, Map<String, Object> rollUp,
                                                         Map<String, Object> carbon, List<Map<String, Object>> materials,
                                                         List<Map<String, Object>> substances, List<Map<String, Object>> links) {
        var section = new LinkedHashMap<String, Object>();
        section.put("detailedComposition", materials);
        section.put("substancesOfConcern", substances);

        var supplyChain = new LinkedHashMap<String, Object>();
        supplyChain.put("ownProcessKgCo2e", carbon.get("ownProcessKgCo2ePerUnit"));
        supplyChain.put("inputsKgCo2e", carbon.get("inputsKgCo2ePerUnit"));
        supplyChain.put("contributions", carbon.getOrDefault("contributions", List.of()));
        supplyChain.put("inputsComplete", rollUp.getOrDefault("inputsComplete", true));
        supplyChain.put("missingInputs", rollUp.getOrDefault("missingInputs", List.of()));
        section.put("supplyChain", supplyChain);

        section.put("dismantling", map(spec, "dismantling"));
        section.put("performance", map(spec, "performance"));
        section.put("stateOfHealth", input.stateOfHealth() == null ? Map.of() : input.stateOfHealth());
        section.put("linkedPassports", links);
        if (spec.containsKey("embodiedCarbonOfOriginalsKgCo2e")) {
            section.put("embodiedCarbonOfOriginalsKgCo2e", spec.get("embodiedCarbonOfOriginalsKgCo2e"));
        }
        return section;
    }
}
