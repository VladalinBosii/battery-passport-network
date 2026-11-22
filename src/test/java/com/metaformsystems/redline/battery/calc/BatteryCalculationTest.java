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

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.metaformsystems.redline.battery.calc.JsonMaps.list;
import static com.metaformsystems.redline.battery.calc.JsonMaps.map;
import static com.metaformsystems.redline.battery.calc.JsonMaps.number;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class BatteryCalculationTest {

    /**
     * HelixSteel: 1 kg of scrap-based steel coil, 0.7 kg CO2e/kg, 75 % recycled.
     */
    private static final Map<String, Object> STEEL_DECLARATION = DeclarationDocumentBuilder.build("helix-coil",
            Map.of("component", "Hot-dip galvanised steel coil", "unit", "kg",
                    "supplier", Map.of("name", "HelixSteel", "did", "did:web:helix"),
                    "ownProcessKgCo2ePerUnit", 0.7,
                    "materials", List.of(Map.of("material", "steel", "massKg", 1.0, "recycledShare", 0.75)),
                    "substancesOfConcern", List.of(Map.of("name", "Lead", "casNumber", "7439-92-1", "concentrationPercent", 0.02))),
            SupplyChainCalculator.rollUp(Map.of(
                    "ownProcessKgCo2ePerUnit", 0.7,
                    "materials", List.of(Map.of("material", "steel", "massKg", 1.0, "recycledShare", 0.75)),
                    "substancesOfConcern", List.of(Map.of("name", "Lead", "casNumber", "7439-92-1", "concentrationPercent", 0.02))),
                    List.of()));

    @Test
    void steelDeclarationCarriesItsOwnFigures() {
        assertThat(number(map(STEEL_DECLARATION, "carbonFootprint"), "totalKgCo2ePerUnit", -1)).isEqualTo(0.7);
        assertThat(list(STEEL_DECLARATION, "materials")).singleElement()
                .satisfies(m -> assertThat(m).containsEntry("material", "steel").containsEntry("recycledShare", 0.75));
    }

    @Test
    void housingRollsUpSteelInput() {
        // FrameForge: 92 kg coil per housing (scrap included) + 18 kg CO2e own process
        var rollUp = SupplyChainCalculator.rollUp(Map.of("ownProcessKgCo2ePerUnit", 18.0),
                List.of(new SupplyChainCalculator.Input("Steel coil", "did:web:helix", "helix-coil", 92, STEEL_DECLARATION, 3)));

        var carbon = map(rollUp, "carbonFootprint");
        assertThat(number(carbon, "inputsKgCo2ePerUnit", 0)).isCloseTo(64.4, within(1e-6));
        assertThat(number(carbon, "totalKgCo2ePerUnit", 0)).isCloseTo(82.4, within(1e-6));
        assertThat(list(carbon, "contributions")).singleElement()
                .satisfies(c -> assertThat(c).containsEntry("supplierName", "HelixSteel").containsEntry("declarationVersion", 3L));
        assertThat(list(rollUp, "materials")).singleElement()
                .satisfies(m -> assertThat(number(m, "massKg", 0)).isEqualTo(92.0));
        assertThat(list(rollUp, "substancesOfConcern")).singleElement()
                .satisfies(s -> assertThat(s).containsEntry("location", "Steel coil"));
        assertThat(rollUp).containsEntry("inputsComplete", true);
    }

    @Test
    void missingInputIsReportedNotSilentlyZero() {
        var rollUp = SupplyChainCalculator.rollUp(Map.of("ownProcessKgCo2ePerUnit", 5.0),
                List.of(new SupplyChainCalculator.Input("Rack", "did:web:frame", "rack-1", 1, null, 0)));

        assertThat(rollUp).containsEntry("inputsComplete", false);
        assertThat(rollUp.get("missingInputs")).isEqualTo(List.of("Rack"));
        assertThat(number(map(rollUp, "carbonFootprint"), "totalKgCo2ePerUnit", 0)).isEqualTo(5.0);
    }

    @Test
    void materialsMergeAndRecycledShareIsMassWeighted() {
        var rollUp = SupplyChainCalculator.rollUp(Map.of(
                        "materials", List.of(
                                Map.of("material", "Lithium", "massKg", 10.0, "recycledShare", 0.1),
                                Map.of("material", "lithium", "massKg", 30.0, "recycledShare", 0.3))),
                List.of());

        assertThat(list(rollUp, "materials")).singleElement().satisfies(m -> {
            assertThat(number(m, "massKg", 0)).isEqualTo(40.0);
            assertThat(number(m, "recycledShare", 0)).isCloseTo(0.25, within(1e-9));
        });
    }

    @Test
    void passportSplitsPublicAndRestrictedData() {
        var spec = Map.<String, Object>of(
                "batteryId", "CEL-ESS-0001", "category", "INDUSTRIAL", "chemistry", "LFP",
                "ratedEnergyKWh", 200.0, "manufacturer", Map.of("name", "Cellara Energy"),
                "dismantling", Map.of("steps", List.of("Remove cover")));
        var rollUp = SupplyChainCalculator.rollUp(Map.of("ownProcessKgCo2ePerUnit", 10_000.0,
                        "materials", List.of(Map.of("material", "lithium", "massKg", 12.0, "recycledShare", 0.06))),
                List.of(new SupplyChainCalculator.Input("Housing", "did:web:frame", "housing-1", 1,
                        Map.of("carbonFootprint", Map.of("totalKgCo2ePerUnit", 82.4)), 2)));

        var doc = PassportDocumentBuilder.build(new PassportDocumentBuilder.Input("pp-1", "ORIGINAL", spec, rollUp, List.of(),
                Map.of("assetId", "soh-1")));

        var pub = map(doc, PassportDocumentBuilder.SECTION_PUBLIC);
        var restricted = map(doc, PassportDocumentBuilder.SECTION_RESTRICTED);
        assertThat(pub).containsEntry("batteryId", "CEL-ESS-0001").doesNotContainKey("dismantling");
        assertThat(number(map(pub, "carbonFootprint"), "totalKgCo2e", 0)).isEqualTo(10082.4);
        assertThat(number(map(pub, "carbonFootprint"), "kgCo2ePerKWh", 0)).isEqualTo(50.41);
        assertThat(map(pub, "recycledContent")).containsOnlyKeys("lithium");
        assertThat(pub.get("criticalRawMaterials")).isEqualTo(List.of("lithium"));
        assertThat(map(restricted, "dismantling")).containsKey("steps");
        assertThat(map(restricted, "stateOfHealth")).containsEntry("assetId", "soh-1");
    }

    private static RepurposePlanner.Source evBattery(String id, double soh, String chemistry, double voltage, String event) {
        var passport = PassportDocumentBuilder.build(new PassportDocumentBuilder.Input("pp-" + id, "ORIGINAL",
                Map.of("batteryId", id, "chemistry", chemistry, "nominalVoltageV", voltage, "ratedCapacityAh", 200.0,
                        "ratedEnergyKWh", 80.0, "weightKg", 450.0, "manufacturer", Map.of("name", "VoltaMotors")),
                SupplyChainCalculator.rollUp(Map.of("ownProcessKgCo2ePerUnit", 6000.0,
                        "materials", List.of(Map.of("material", "nickel", "massKg", 30.0, "recycledShare", 0.1))), List.of()),
                List.of(), Map.of()));
        var latest = new java.util.HashMap<String, Object>(Map.of("stateOfHealth", soh, "cycleCount", 900));
        if (event != null) {
            latest.put("event", event);
        }
        return new RepurposePlanner.Source("did:web:volta", "pp-" + id, passport, 4, Map.of("latest", latest));
    }

    @Test
    void repurposeCombinesHealthyPacks() {
        var plan = RepurposePlanner.plan(List.of(evBattery("A", 82, "NMC811", 400, null), evBattery("B", 78, "NMC811", 400, null)), 70);

        assertThat(plan.accepted()).isTrue();
        assertThat(number(plan.technical(), "ratedCapacityAh", 0)).isEqualTo(320.0);
        assertThat(number(plan.technical(), "ratedEnergyKWh", 0)).isEqualTo(128.0);
        assertThat(plan.links()).hasSize(2).first().satisfies(l -> assertThat(l)
                .containsEntry("stateOfHealthAtRepurposing", 82.0)
                .containsEntry("passportVersion", 4L)
                .containsEntry("manufacturer", "VoltaMotors"));
        assertThat(plan.materials()).singleElement().satisfies(m -> assertThat(number(m, "massKg", 0)).isEqualTo(60.0));
        assertThat(plan.embodiedCarbonKgCo2e()).isEqualTo(12000.0);
    }

    @Test
    void repurposeRejectsUnsuitablePacks() {
        var plan = RepurposePlanner.plan(List.of(
                evBattery("A", 82, "NMC811", 400, null),
                evBattery("B", 60, "NMC811", 400, null),
                evBattery("C", 85, "LFP", 400, null),
                evBattery("D", 90, "NMC811", 800, null),
                evBattery("E", 90, "NMC811", 400, "ACCIDENT")), 70);

        assertThat(plan.accepted()).isFalse();
        assertThat(plan.problems()).hasSize(4)
                .anySatisfy(p -> assertThat(p).contains("B").contains("below the minimum"))
                .anySatisfy(p -> assertThat(p).contains("chemistry LFP"))
                .anySatisfy(p -> assertThat(p).contains("nominal voltage"))
                .anySatisfy(p -> assertThat(p).contains("accident"));
    }

    @Test
    void repurposeNeedsAtLeastOneSource() {
        assertThat(RepurposePlanner.plan(List.of(), 70).accepted()).isFalse();
    }
}
