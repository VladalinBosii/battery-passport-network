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

import com.metaformsystems.redline.battery.calc.DeclarationDocumentBuilder;
import com.metaformsystems.redline.battery.calc.PassportDocumentBuilder;
import com.metaformsystems.redline.battery.calc.SupplyChainCalculator;
import com.metaformsystems.redline.battery.client.BatteryDataPlaneClient;
import com.metaformsystems.redline.battery.config.BatteryProperties;
import com.metaformsystems.redline.battery.domain.BatteryDataProduct;
import com.metaformsystems.redline.battery.domain.BatteryDataProductRepository;
import com.metaformsystems.redline.battery.domain.ProductKind;
import com.metaformsystems.redline.battery.domain.SupplyInput;
import com.metaformsystems.redline.domain.entity.Participant;
import com.metaformsystems.redline.domain.exception.ObjectNotFoundException;
import com.metaformsystems.redline.domain.repository.ParticipantRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import com.metaformsystems.redline.battery.calc.JsonMaps;
import static com.metaformsystems.redline.battery.calc.JsonMaps.map;
import static com.metaformsystems.redline.battery.calc.JsonMaps.number;
import static com.metaformsystems.redline.battery.calc.JsonMaps.string;

/**
 * Creates and maintains a participant's battery data products and publishes them: content to the data plane, offer to
 * the EDC catalog. Publishing is idempotent: the data plane only creates a new version when the content changed.
 */
@Service
public class BatteryProductService {

    public static final String STATUS_ORIGINAL = "ORIGINAL";
    public static final String STATUS_REPURPOSED = "REPURPOSED";
    public static final String STATUS_ACTIVE = "ACTIVE";
    private static final Logger log = LoggerFactory.getLogger(BatteryProductService.class);

    private final BatteryDataProductRepository productRepository;
    private final ParticipantRepository participantRepository;
    private final BatteryDataPlaneClient dataPlaneClient;
    private final AssetPublicationService assetPublicationService;
    private final BatteryProperties properties;

    public BatteryProductService(BatteryDataProductRepository productRepository,
                                 ParticipantRepository participantRepository,
                                 BatteryDataPlaneClient dataPlaneClient,
                                 AssetPublicationService assetPublicationService,
                                 BatteryProperties properties) {
        this.productRepository = productRepository;
        this.participantRepository = participantRepository;
        this.dataPlaneClient = dataPlaneClient;
        this.assetPublicationService = assetPublicationService;
        this.properties = properties;
    }

    /**
     * An input to add to a product.
     */
    public record InputSpec(String component, String providerDid, String assetId, double quantity) {
    }

    // ---------------------------------------------------------------- creation

    public BatteryDataProduct createDeclaration(Long participantId, Long dataspaceId, Map<String, Object> spec, List<InputSpec> inputs) {
        var participant = participant(participantId);
        var component = string(spec, "component");
        if (!StringUtils.hasText(component)) {
            throw new IllegalArgumentException("component is required");
        }
        var withSupplier = new HashMap<>(spec);
        withSupplier.put("supplier", Map.of("name", participant.getTenant().getName(), "did", didOf(participant)));
        var product = new BatteryDataProduct(newResourceId("decl", participant), participantId, dataspaceId,
                ProductKind.MATERIAL_DECLARATION, component, STATUS_ACTIVE, withSupplier);
        addInputs(product, inputs);
        return recalculateAndPublish(productRepository.save(product));
    }

    /**
     * Creates a passport, and with {@code withSohStream} also the battery's live state-of-health stream.
     */
    public BatteryDataProduct createPassport(Long participantId, Long dataspaceId, Map<String, Object> spec, String status,
                                             List<InputSpec> inputs, boolean withSohStream) {
        var participant = participant(participantId);
        var batteryId = string(spec, "batteryId");
        if (!StringUtils.hasText(batteryId)) {
            throw new IllegalArgumentException("batteryId is required");
        }
        var fullSpec = new HashMap<>(spec);
        fullSpec.putIfAbsent("manufacturer", Map.of("name", participant.getTenant().getName(), "did", didOf(participant)));
        fullSpec.putIfAbsent("manufacturingDate", LocalDate.now().toString());

        var product = new BatteryDataProduct(newResourceId("passport", participant), participantId, dataspaceId,
                ProductKind.PASSPORT, batteryId, status == null ? STATUS_ORIGINAL : status, fullSpec);
        addInputs(product, inputs);

        if (withSohStream) {
            var stream = createSohStream(participant, dataspaceId, product.getResourceId(), fullSpec);
            product.setSohStreamResourceId(stream.getResourceId());
        }
        return recalculateAndPublish(productRepository.save(product));
    }

    private BatteryDataProduct createSohStream(Participant participant, Long dataspaceId, String passportResourceId, Map<String, Object> passportSpec) {
        var spec = new LinkedHashMap<String, Object>();
        spec.put("batteryId", string(passportSpec, "batteryId"));
        spec.put("passportId", passportResourceId);
        spec.put("chemistry", string(passportSpec, "chemistry"));
        spec.put("ratedCapacityAh", number(passportSpec, "ratedCapacityAh", 0));
        spec.put("initialStateOfHealth", number(passportSpec, "initialStateOfHealth", 100));
        spec.put("initialCycleCount", number(passportSpec, "initialCycleCount", 0));
        spec.put("category", string(passportSpec, "category"));
        spec.put("usage", "INDUSTRIAL".equalsIgnoreCase(string(passportSpec, "category")) ? "stationary" : "ev");
        spec.put("operator", Map.of("name", participant.getTenant().getName(), "did", didOf(participant)));
        spec.put("measurement", "Capacity-based state of health computed by the BMS, reported by the operator's telematics gateway");
        spec.put(AUDIENCE, audienceOf(passportSpec));
        var stream = new BatteryDataProduct(newResourceId("soh", participant), participant.getId(), dataspaceId,
                ProductKind.SOH_STREAM, "SoH " + string(passportSpec, "batteryId"), STATUS_ACTIVE, spec);
        return publish(productRepository.save(stream), participant);
    }

    // ---------------------------------------------------------------- changes

    public BatteryDataProduct updateSpec(Long productId, Map<String, Object> changes) {
        var product = product(productId);
        if (product.getKind() == ProductKind.SOH_STREAM) {
            throw new IllegalArgumentException("A state-of-health stream is fed by the BMS, not edited");
        }
        var spec = new HashMap<>(product.getSpec());
        changes.forEach((key, value) -> {
            // identity fields are fixed once published
            if (!"batteryId".equals(key) && !"supplier".equals(key) && !"linkedPassports".equals(key) && !AUDIENCE.equals(key)) {
                spec.put(key, value);
            }
        });
        product.setSpec(spec);
        return recalculateAndPublish(productRepository.save(product));
    }

    public BatteryDataProduct addInput(Long productId, InputSpec input) {
        var product = product(productId);
        addInputs(product, List.of(input));
        return recalculateAndPublish(productRepository.save(product));
    }

    // ---------------------------------------------------------------- publication

    /**
     * Recomputes the product from its own data and the last fetched supplier declarations, then publishes it.
     */
    public BatteryDataProduct recalculateAndPublish(BatteryDataProduct product) {
        if (product.getKind() != ProductKind.SOH_STREAM) {
            var inputs = product.getInputs().stream()
                    .map(i -> new SupplyChainCalculator.Input(i.getComponent(), i.getProviderDid(), i.getAssetId(),
                            i.getQuantity(), i.getSnapshot(), i.getLastVersion()))
                    .toList();
            product.setComputed(SupplyChainCalculator.rollUp(product.getSpec(), inputs));
        }
        return publish(product, participant(product.getParticipantId()));
    }

    private BatteryDataProduct publish(BatteryDataProduct product, Participant participant) {
        var contextId = participant.getParticipantContextId();
        if (contextId == null) {
            throw new IllegalStateException("Participant " + participant.getIdentifier() + " is not fully onboarded yet");
        }
        var content = document(product, participant);
        var result = dataPlaneClient.upsert(product.getResourceId(), contextId, product.getKind().name(), content);
        var version = result != null && result.get("version") instanceof Number n ? n.longValue() : 0L;
        var hash = result != null ? string(result, "contentHash") : null;
        var changed = hash == null || !hash.equals(product.getPublishedHash());
        product.recordPublication(version, hash, Instant.now());

        if (!product.isAssetRegistered()) {
            assetPublicationService.publish(contextId, product.getDataspaceId(), product.getResourceId(),
                    properties.dataplaneDataUrl() + "/" + product.getResourceId(),
                    catalogProperties(product), product.getKind() != ProductKind.MATERIAL_DECLARATION, audienceOf(product.getSpec()));
            product.setAssetRegistered(true);
        }
        if (changed) {
            log.info("Published {} {} version {}", product.getKind(), product.getResourceId(), version);
        }
        return productRepository.save(product);
    }

    Map<String, Object> document(BatteryDataProduct product, Participant participant) {
        return switch (product.getKind()) {
            case MATERIAL_DECLARATION -> DeclarationDocumentBuilder.build(product.getResourceId(), product.getSpec(), product.getComputed());
            case SOH_STREAM -> {
                var stream = new LinkedHashMap<>(product.getSpec());
                stream.remove(AUDIENCE); // who may see it is policy, not content
                yield stream;
            }
            case PASSPORT -> {
                var soh = new LinkedHashMap<String, Object>();
                if (product.getSohStreamResourceId() != null) {
                    soh.put("assetId", product.getSohStreamResourceId());
                    soh.put("providerDid", didOf(participant));
                    soh.put("access", "EDC contract, legitimate-interest credential required");
                }
                yield PassportDocumentBuilder.build(new PassportDocumentBuilder.Input(product.getResourceId(), product.getStatus(),
                        product.getSpec(), product.getComputed(), JsonMaps.list(product.getSpec(), "linkedPassports"), soh));
            }
        };
    }

    /**
     * Catalog properties: enough for a partner to decide whether to request the data, nothing restricted.
     */
    static Map<String, Object> catalogProperties(BatteryDataProduct product) {
        var props = new LinkedHashMap<String, Object>();
        props.put("batteryDataKind", product.getKind().name());
        props.put("name", product.getTitle());
        props.put("description", switch (product.getKind()) {
            case PASSPORT -> "Battery passport " + product.getTitle() + " (" + product.getStatus() + ")";
            case SOH_STREAM -> "Live state of health of battery " + string(product.getSpec(), "batteryId");
            case MATERIAL_DECLARATION -> "Material declaration: " + product.getTitle();
        });
        var batteryId = string(product.getSpec(), "batteryId");
        if (batteryId != null) {
            props.put("batteryId", batteryId);
        }
        var category = string(product.getSpec(), "category");
        if (category != null) {
            props.put("batteryCategory", category);
        }
        var chemistry = string(product.getSpec(), "chemistry");
        if (chemistry != null) {
            props.put("chemistry", chemistry);
        }
        if (product.getSohStreamResourceId() != null) {
            props.put("sohAssetId", product.getSohStreamResourceId());
        }
        if (product.getKind() == ProductKind.PASSPORT) {
            props.put("status", product.getStatus());
        }
        return props;
    }

    // ---------------------------------------------------------------- queries

    public List<BatteryDataProduct> list(Long participantId, ProductKind kind) {
        return kind == null
                ? productRepository.findByParticipantIdOrderByIdDesc(participantId)
                : productRepository.findByParticipantIdAndKindOrderByIdDesc(participantId, kind);
    }

    public BatteryDataProduct product(Long productId) {
        return productRepository.findById(productId)
                .orElseThrow(() -> new ObjectNotFoundException("Battery data product not found with id: " + productId));
    }

    public BatteryDataProduct productOf(Long participantId, Long productId) {
        var product = product(productId);
        if (!product.getParticipantId().equals(participantId)) {
            throw new ObjectNotFoundException("Battery data product not found with id: " + productId);
        }
        return product;
    }

    /**
     * Product with its published content and, for passports and streams, the latest SoH readings.
     */
    public Map<String, Object> detail(BatteryDataProduct product, int readings) {
        var view = summary(product);
        var published = dataPlaneClient.get(product.getResourceId());
        view.put("content", published == null ? Map.of() : map(published, "content"));
        view.put("spec", product.getSpec());
        view.put("computed", product.getComputed());
        var streamId = product.getKind() == ProductKind.SOH_STREAM ? product.getResourceId() : product.getSohStreamResourceId();
        if (streamId != null && readings > 0) {
            view.put("readings", dataPlaneClient.readings(streamId, 0, readings));
        }
        if (product.getKind() == ProductKind.PASSPORT) {
            view.put("publicPassportUrl", properties.publicPassportUrl() + "/" + product.getResourceId() + "/public");
        }
        return view;
    }

    public Map<String, Object> summary(BatteryDataProduct product) {
        var view = new LinkedHashMap<String, Object>();
        view.put("id", product.getId());
        view.put("resourceId", product.getResourceId());
        view.put("kind", product.getKind().name());
        view.put("title", product.getTitle());
        view.put("status", product.getStatus());
        view.put("dataspaceId", product.getDataspaceId());
        view.put("publishedVersion", product.getPublishedVersion());
        view.put("lastPublishedAt", product.getLastPublishedAt() == null ? null : product.getLastPublishedAt().toString());
        view.put("sohStreamResourceId", product.getSohStreamResourceId());
        view.put("batteryId", string(product.getSpec(), "batteryId"));
        view.put("audience", audienceOf(product.getSpec()));
        var carbon = map(product.getComputed(), "carbonFootprint");
        if (!carbon.isEmpty()) {
            view.put("totalKgCo2ePerUnit", carbon.get("totalKgCo2ePerUnit"));
        }
        view.put("inputsComplete", product.getComputed().getOrDefault("inputsComplete", true));
        var inputs = new ArrayList<Map<String, Object>>();
        for (var input : product.getInputs()) {
            var line = new LinkedHashMap<String, Object>();
            line.put("component", input.getComponent());
            line.put("providerDid", input.getProviderDid());
            line.put("assetId", input.getAssetId());
            line.put("quantity", input.getQuantity());
            line.put("lastVersion", input.getLastVersion());
            line.put("lastSyncedAt", input.getLastSyncedAt() == null ? null : input.getLastSyncedAt().toString());
            line.put("lastError", input.getLastError());
            inputs.add(line);
        }
        view.put("inputs", inputs);
        return view;
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Spec key holding the DIDs of the partners a product is restricted to. Absent or empty: everyone in the dataspace
     * with the required credentials.
     */
    public static final String AUDIENCE = "audience";

    static List<String> audienceOf(Map<String, Object> spec) {
        return spec != null && spec.get(AUDIENCE) instanceof List<?> list
                ? list.stream().filter(String.class::isInstance).map(String.class::cast).filter(StringUtils::hasText).distinct().toList()
                : List.of();
    }

    public String didOf(Participant participant) {
        return properties.didOf(participant.getIdentifier());
    }

    public Participant participant(Long participantId) {
        return participantRepository.findById(participantId)
                .orElseThrow(() -> new ObjectNotFoundException("Participant not found with id: " + participantId));
    }

    private static void addInputs(BatteryDataProduct product, List<InputSpec> inputs) {
        if (inputs == null) {
            return;
        }
        for (var input : inputs) {
            if (!StringUtils.hasText(input.providerDid()) || !StringUtils.hasText(input.assetId())) {
                throw new IllegalArgumentException("providerDid and assetId are required for every input");
            }
            if (input.quantity() <= 0) {
                throw new IllegalArgumentException("quantity must be positive for input " + input.assetId());
            }
            var duplicate = product.getInputs().stream().anyMatch(i -> i.getAssetId().equals(input.assetId()));
            if (duplicate) {
                throw new IllegalArgumentException("Input " + input.assetId() + " is already part of this product");
            }
            var component = StringUtils.hasText(input.component()) ? input.component() : input.assetId();
            product.getInputs().add(new SupplyInput(component, input.providerDid(), input.assetId(), input.quantity()));
        }
    }

    static String newResourceId(String prefix, Participant participant) {
        var identifier = participant.getIdentifier() == null ? "participant" : participant.getIdentifier();
        // DIDs: use the last segment (the participant name), not the host part
        var name = identifier.substring(identifier.lastIndexOf(':') + 1);
        var slug = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (slug.isEmpty()) {
            slug = "participant";
        }
        if (slug.length() > 40) {
            slug = slug.substring(0, 40);
        }
        return "%s-%s-%s".formatted(prefix, slug, UUID.randomUUID().toString().substring(0, 8));
    }
}
