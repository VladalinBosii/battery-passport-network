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

package com.metaformsystems.redline.battery.api;

import com.metaformsystems.redline.battery.domain.ProductKind;
import com.metaformsystems.redline.battery.edc.AcquisitionException;
import com.metaformsystems.redline.battery.edc.NoAccessException;
import com.metaformsystems.redline.battery.edc.EdcDataAcquisitionService;
import com.metaformsystems.redline.battery.service.BatteryDiscoveryService;
import com.metaformsystems.redline.battery.service.BatteryProductService;
import com.metaformsystems.redline.battery.service.RepurposeService;
import com.metaformsystems.redline.battery.service.SupplyChainSyncService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * UI API of the Battery Passport Network. All paths are scoped to one participant, like the rest of the Redline UI API.
 */
@RestController
@Tag(name = "Battery passport", description = "Battery passports, material declarations, live state of health, repurposing")
@RequestMapping(value = "/api/ui/service-providers/{providerId}/tenants/{tenantId}/participants/{participantId}/battery",
        produces = MediaType.APPLICATION_JSON_VALUE)
public class BatteryController {

    private final BatteryProductService productService;
    private final SupplyChainSyncService syncService;
    private final RepurposeService repurposeService;
    private final BatteryDiscoveryService discoveryService;
    private final EdcDataAcquisitionService acquisitionService;

    public BatteryController(BatteryProductService productService, SupplyChainSyncService syncService,
                             RepurposeService repurposeService, BatteryDiscoveryService discoveryService,
                             EdcDataAcquisitionService acquisitionService) {
        this.productService = productService;
        this.syncService = syncService;
        this.repurposeService = repurposeService;
        this.discoveryService = discoveryService;
        this.acquisitionService = acquisitionService;
    }

    // ---------------------------------------------------------------- request bodies

    public record CreateDeclarationRequest(Long dataspaceId, Map<String, Object> spec, List<BatteryProductService.InputSpec> inputs) {
    }

    public record CreatePassportRequest(Long dataspaceId, Map<String, Object> spec, List<BatteryProductService.InputSpec> inputs,
                                        Boolean withSohStream) {
    }

    // ---------------------------------------------------------------- own products

    @GetMapping("products")
    @Operation(summary = "List own battery data products", description = "Passports, SoH streams and material declarations of this participant")
    public List<Map<String, Object>> list(@PathVariable Long participantId, @RequestParam(required = false) String kind) {
        var parsedKind = kind == null || kind.isBlank() ? null : ProductKind.valueOf(kind.trim().toUpperCase());
        return productService.list(participantId, parsedKind).stream().map(productService::summary).toList();
    }

    @GetMapping("products/{productId}")
    @Operation(summary = "Get one own product with its published content and latest readings")
    public Map<String, Object> get(@PathVariable Long participantId, @PathVariable Long productId,
                                   @RequestParam(defaultValue = "200") int readings) {
        return productService.detail(productService.productOf(participantId, productId), Math.min(Math.max(readings, 0), 2000));
    }

    @PostMapping(value = "declarations", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Publish a material declaration (supplier)")
    public ResponseEntity<Map<String, Object>> createDeclaration(@PathVariable Long participantId, @RequestBody CreateDeclarationRequest request) {
        var product = productService.createDeclaration(participantId, request.dataspaceId(), safe(request.spec()), request.inputs());
        return ResponseEntity.status(HttpStatus.CREATED).body(productService.summary(product));
    }

    @PostMapping(value = "passports", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Create and publish a battery passport (economic operator)")
    public ResponseEntity<Map<String, Object>> createPassport(@PathVariable Long participantId, @RequestBody CreatePassportRequest request) {
        var product = productService.createPassport(participantId, request.dataspaceId(), safe(request.spec()),
                BatteryProductService.STATUS_ORIGINAL, request.inputs(), !Boolean.FALSE.equals(request.withSohStream()));
        return ResponseEntity.status(HttpStatus.CREATED).body(productService.summary(product));
    }

    @PutMapping(value = "products/{productId}/spec", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Change own data of a product and republish it", description = "Downstream products pick up the change on their next sync")
    public Map<String, Object> updateSpec(@PathVariable Long participantId, @PathVariable Long productId, @RequestBody Map<String, Object> changes) {
        productService.productOf(participantId, productId);
        return productService.summary(productService.updateSpec(productId, safe(changes)));
    }

    @PostMapping(value = "products/{productId}/inputs", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Add a supplier declaration as input of a product")
    public Map<String, Object> addInput(@PathVariable Long participantId, @PathVariable Long productId,
                                        @RequestBody BatteryProductService.InputSpec input) {
        productService.productOf(participantId, productId);
        productService.addInput(productId, input);
        return syncNowResult(participantId, productId);
    }

    @PostMapping("products/{productId}/sync")
    @Operation(summary = "Fetch all supplier declarations now and republish if anything changed")
    public Map<String, Object> sync(@PathVariable Long participantId, @PathVariable Long productId) {
        productService.productOf(participantId, productId);
        return syncNowResult(participantId, productId);
    }

    private Map<String, Object> syncNowResult(Long participantId, Long productId) {
        var result = syncService.sync(productId);
        var view = new HashMap<String, Object>(productService.summary(productService.productOf(participantId, productId)));
        view.put("sync", result);
        return view;
    }

    // ---------------------------------------------------------------- partners' products

    @GetMapping("discover")
    @Operation(summary = "Battery data products partners offer to this participant")
    public List<Map<String, Object>> discover(@PathVariable Long participantId, @RequestParam(required = false) String kind) {
        return discoveryService.discover(participantId, kind);
    }

    @GetMapping("partners")
    @Operation(summary = "Partners in a dataspace", description = "Candidates for restricting a data product to selected partners")
    public List<BatteryDiscoveryService.Partner> partners(@PathVariable Long participantId, @RequestParam(required = false) Long dataspaceId) {
        return discoveryService.partners(participantId, dataspaceId);
    }

    public record AccessRequest(String providerDid, String assetId) {
    }

    @PostMapping(value = "access-requests", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Request access to a partner's data product",
            description = "Starts a contract negotiation with the partner's offer, like the Explore page; the partner's policy decides")
    public ResponseEntity<Map<String, Object>> requestAccess(@PathVariable Long participantId, @RequestBody AccessRequest request) {
        var negotiationId = acquisitionService.requestAccess(participantId, request.providerDid(), request.assetId());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("negotiationId", negotiationId, "state", "REQUESTED"));
    }

    @GetMapping("access-requests/{negotiationId}")
    @Operation(summary = "State of an access request (EDC negotiation state)")
    public Map<String, Object> accessRequestState(@PathVariable Long participantId, @PathVariable String negotiationId) {
        return Map.of("negotiationId", negotiationId, "state", acquisitionService.requestState(participantId, negotiationId));
    }

    @GetMapping("remote/{assetId}")
    @Operation(summary = "Fetch a partner's data product over the dataspace",
            description = "Uses the contract agreement obtained on the Explore page, starts a transfer when needed, then reads the provider's data API with the Siglet token")
    public Map<String, Object> remote(@PathVariable Long participantId, @PathVariable String assetId,
                                      @RequestParam String providerDid,
                                      @RequestParam(required = false) Long since,
                                      @RequestParam(required = false) Integer limit) {
        var query = new HashMap<String, String>();
        if (since != null) {
            query.put("since", String.valueOf(since));
        }
        if (limit != null) {
            query.put("limit", String.valueOf(limit));
        }
        return acquisitionService.fetch(participantId, providerDid, assetId, query).body();
    }

    @PostMapping(value = "repurpose", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Create a repurposed battery from used batteries (Art. 77(7))",
            description = "Set dryRun to only fetch and check the source batteries")
    public RepurposeService.Result repurpose(@PathVariable Long participantId, @RequestBody RepurposeService.Request request) {
        return repurposeService.repurpose(participantId, request);
    }

    // ---------------------------------------------------------------- errors

    @ExceptionHandler(NoAccessException.class)
    public ResponseEntity<Map<String, Object>> noAccess(NoAccessException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "NO_ACCESS", "message", e.getMessage()));
    }

    @ExceptionHandler(AcquisitionException.class)
    public ResponseEntity<Map<String, Object>> acquisitionFailed(AcquisitionException e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", "DATASPACE_ACCESS_FAILED", "message", e.getMessage()));
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, Object>> badRequest(RuntimeException e) {
        return ResponseEntity.badRequest().body(Map.of("error", "INVALID_REQUEST", "message", String.valueOf(e.getMessage())));
    }

    private static Map<String, Object> safe(Map<String, Object> map) {
        return map == null ? Map.of() : map;
    }
}
