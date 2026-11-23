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

package com.metaformsystems.redline.battery.service;

import com.metaformsystems.redline.battery.calc.RepurposePlanner;
import com.metaformsystems.redline.battery.config.BatteryProperties;
import com.metaformsystems.redline.battery.edc.EdcDataAcquisitionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Repurposing (UC1, Art. 77(7) of Regulation (EU) 2023/1542): builds a new industrial battery from used EV batteries.
 * <p>
 * The repurposer usually belongs to another dataspace than the original manufacturer. It joins the manufacturer's
 * dataspace with the legitimate-interest role, which gives it the credential needed to see and contract the restricted
 * passports and SoH streams. Everything after the user picks the batteries runs automatically: fetching, validation,
 * creation of the new passport with links to the originals, and publication.
 */
@Service
public class RepurposeService {

    private static final Logger log = LoggerFactory.getLogger(RepurposeService.class);

    private final EdcDataAcquisitionService acquisitionService;
    private final BatteryProductService productService;
    private final BatteryProperties properties;

    public RepurposeService(EdcDataAcquisitionService acquisitionService, BatteryProductService productService, BatteryProperties properties) {
        this.acquisitionService = acquisitionService;
        this.productService = productService;
        this.properties = properties;
    }

    public record SourceRef(String providerDid, String passportAssetId, String sohAssetId) {
    }

    /**
     * @param dataspaceId              dataspace in which the new passport is published (industrial)
     * @param batteryId                id of the new battery
     * @param batteryModel             model name of the new battery
     * @param manufacturingPlace       where it was assembled
     * @param ownProcessKgCo2ePerUnit  emissions of the repurposing process itself
     * @param expectedLifetimeCycles   expected cycles in the second life
     * @param sources                  the EV batteries to reuse
     * @param inputs                   new components (for example a steel rack), rolled up like any other input
     * @param dismantling              dismantling information of the new battery
     * @param dryRun                   only fetch and check, do not create anything
     */
    public record Request(Long dataspaceId, String batteryId, String batteryModel, String manufacturingPlace,
                          Double ownProcessKgCo2ePerUnit, Double expectedLifetimeCycles, List<SourceRef> sources,
                          List<BatteryProductService.InputSpec> inputs, Map<String, Object> dismantling, boolean dryRun,
                          List<String> audience) {
    }

    public record Step(String name, String status, String detail) {
    }

    public record Result(boolean accepted, boolean created, Long productId, String passportResourceId,
                         List<String> problems, List<String> warnings, List<Step> steps, Map<String, Object> technical,
                         List<Map<String, Object>> links) {
    }

    public Result repurpose(Long participantId, Request request) {
        if (request.sources() == null || request.sources().isEmpty()) {
            throw new IllegalArgumentException("Select at least one source battery");
        }
        if (!request.dryRun() && !StringUtils.hasText(request.batteryId())) {
            throw new IllegalArgumentException("batteryId of the new battery is required");
        }

        var steps = new ArrayList<Step>();
        var sources = new ArrayList<RepurposePlanner.Source>();
        var fetchProblems = new ArrayList<String>();
        for (var ref : request.sources()) {
            try {
                var passport = acquisitionService.fetch(participantId, ref.providerDid(), ref.passportAssetId(), Map.of());
                steps.add(new Step("Passport " + ref.passportAssetId(), "OK", "version " + passport.version()));
                Map<String, Object> soh = Map.of();
                if (StringUtils.hasText(ref.sohAssetId())) {
                    var stream = acquisitionService.fetch(participantId, ref.providerDid(), ref.sohAssetId(), Map.of("limit", "1"));
                    soh = stream.body();
                    steps.add(new Step("State of health " + ref.sohAssetId(), "OK", "latest reading received"));
                }
                sources.add(new RepurposePlanner.Source(ref.providerDid(), ref.passportAssetId(), passport.content(), passport.version(), soh));
            } catch (RuntimeException e) {
                steps.add(new Step("Source " + ref.passportAssetId(), "FAILED", e.getMessage()));
                fetchProblems.add(ref.passportAssetId() + ": " + e.getMessage());
            }
        }

        var plan = RepurposePlanner.plan(sources, properties.minStateOfHealth());
        var problems = new ArrayList<>(fetchProblems);
        problems.addAll(plan.problems());
        var accepted = problems.isEmpty() && plan.accepted();
        steps.add(new Step("Suitability check", accepted ? "OK" : "REJECTED",
                accepted ? "all batteries can be combined" : String.join("; ", problems)));

        if (!accepted || request.dryRun()) {
            return new Result(accepted, false, null, null, problems, plan.warnings(), steps, plan.technical(), plan.links());
        }

        var spec = new LinkedHashMap<String, Object>();
        spec.put("batteryId", request.batteryId());
        spec.put("batteryModel", request.batteryModel());
        spec.put("category", "INDUSTRIAL");
        spec.put("manufacturingPlace", request.manufacturingPlace());
        spec.putAll(plan.technical());
        if (request.expectedLifetimeCycles() != null) {
            spec.put("expectedLifetimeCycles", request.expectedLifetimeCycles());
        }
        spec.put("initialStateOfHealth", 100);
        spec.put("ownProcessKgCo2ePerUnit", request.ownProcessKgCo2ePerUnit() == null ? 0 : request.ownProcessKgCo2ePerUnit());
        spec.put("methodology", "Repurposing process and new components only; the original batteries' footprint stays with their passports");
        spec.put("materials", plan.materials());
        spec.put("substancesOfConcern", plan.substances());
        spec.put("linkedPassports", plan.links());
        spec.put("embodiedCarbonOfOriginalsKgCo2e", plan.embodiedCarbonKgCo2e());
        spec.put("dismantling", request.dismantling() == null ? Map.of() : request.dismantling());
        if (request.audience() != null && !request.audience().isEmpty()) {
            spec.put(BatteryProductService.AUDIENCE, request.audience());
        }
        spec.put("performance", Map.of("secondLife", true, "basis", "Capacity = sum of rated capacity x state of health of each original pack"));

        var product = productService.createPassport(participantId, request.dataspaceId(), spec, BatteryProductService.STATUS_REPURPOSED,
                request.inputs(), true);
        steps.add(new Step("New passport", "OK", product.getResourceId() + " version " + product.getPublishedVersion()));
        log.info("Repurposed battery {} created from {} original batteries", product.getResourceId(), plan.links().size());

        return new Result(true, true, product.getId(), product.getResourceId(), List.of(), plan.warnings(), steps, plan.technical(), plan.links());
    }
}
