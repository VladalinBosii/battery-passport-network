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

import com.metaformsystems.redline.domain.exception.ObjectNotFoundException;
import com.metaformsystems.redline.domain.repository.DataspaceRepository;
import com.metaformsystems.redline.domain.service.CredentialScopeResolver;
import com.metaformsystems.redline.infrastructure.client.management.ManagementApiClient;
import com.metaformsystems.redline.infrastructure.client.management.dto.Asset;
import com.metaformsystems.redline.infrastructure.client.management.dto.CelExpression;
import com.metaformsystems.redline.infrastructure.client.management.dto.Criterion;
import com.metaformsystems.redline.infrastructure.client.management.dto.NewContractDefinition;
import com.metaformsystems.redline.infrastructure.client.management.dto.NewPolicyDefinition;
import com.metaformsystems.redline.infrastructure.client.management.dto.PolicySet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.metaformsystems.redline.domain.service.Constants.ASSET_PERMISSION;
import static com.metaformsystems.redline.domain.service.Constants.MEMBERSHIP_CONSTRAINT_OPERATOR;
import static com.metaformsystems.redline.domain.service.Constants.MEMBERSHIP_CONSTRAINT_RIGHT_OPERAND;
import static com.metaformsystems.redline.domain.service.Constants.MEMBERSHIP_EXPRESSION_ID_TEMPLATE;
import static com.metaformsystems.redline.domain.service.Constants.MEMBERSHIP_EXPRESSION_TEMPLATE;

/**
 * Registers a battery data product as an EDC asset of the owning participant: CEL expressions, asset with an
 * {@code HttpData} address pointing at the data plane, access/contract policy and contract definition.
 * <p>
 * The policy always requires the dataspace's membership credential. Restricted products (passports and SoH streams)
 * additionally require the dataspace's legitimate-interest credential, which is how Annex XIII points 2 and 4 are
 * enforced: participants without it do not even see the offer in the catalog.
 */
@Service
public class AssetPublicationService {

    private static final Logger log = LoggerFactory.getLogger(AssetPublicationService.class);

    private final ManagementApiClient managementApiClient;
    private final DataspaceRepository dataspaceRepository;

    public AssetPublicationService(ManagementApiClient managementApiClient, DataspaceRepository dataspaceRepository) {
        this.managementApiClient = managementApiClient;
        this.dataspaceRepository = dataspaceRepository;
    }

    /**
     * @param participantContextId      owner of the asset
     * @param dataspaceId               Redline id of the dataspace whose credentials gate the asset
     * @param assetId                   asset id (= data plane resource id)
     * @param endpointUrl               data API URL of this asset
     * @param publicProperties          catalog properties visible to everyone who can see the offer
     * @param requireLegitimateInterest whether the legitimate-interest credential is required as well
     */
    public void publish(String participantContextId, Long dataspaceId, String assetId, String endpointUrl,
                        Map<String, Object> publicProperties, boolean requireLegitimateInterest) {
        var dataspace = dataspaceRepository.findById(dataspaceId)
                .orElseThrow(() -> new ObjectNotFoundException("Dataspace not found with id: " + dataspaceId));
        var props = dataspace.getProperties() == null ? Map.<String, Object>of() : dataspace.getProperties();

        var credentialTypes = new ArrayList<String>();
        credentialTypes.add(requiredString(props, CredentialScopeResolver.CREDENTIAL_TYPE_PROPERTY, dataspace.getName()));
        if (requireLegitimateInterest) {
            credentialTypes.add(requiredString(props, CredentialScopeResolver.LEGITIMATE_INTEREST_PROPERTY, dataspace.getName()));
        }

        // 1. CEL expressions (shared, idempotent)
        credentialTypes.forEach(this::ensureCelExpression);

        // 2. asset
        var properties = new HashMap<String, Object>(publicProperties);
        properties.put("assetId", assetId);
        properties.put("endpointUrl", endpointUrl);
        properties.put("accessLevel", requireLegitimateInterest ? "LEGITIMATE_INTEREST" : "MEMBERS");
        var privateProperties = new HashMap<String, Object>();
        privateProperties.put("permission", ASSET_PERMISSION);
        var asset = Asset.Builder.aNewAsset()
                .id(assetId)
                .dataAddress(Map.of(
                        "type", "HttpData",
                        "@type", "DataAddress",
                        "baseUrl", endpointUrl))
                .privateProperties(privateProperties)
                .properties(Map.of("properties", properties))
                .build();
        try {
            managementApiClient.createAsset(participantContextId, asset);
        } catch (WebClientResponseException.Conflict e) {
            log.info("Asset {} already exists for {}, keeping it", assetId, participantContextId);
            return; // policy and contract definition were created together with the asset
        }

        // 3. policy: every credential is a constraint of the same permission (logical AND)
        var constraints = new ArrayList<PolicySet.Constraint>();
        credentialTypes.forEach(type -> constraints.add(new PolicySet.Constraint(type, MEMBERSHIP_CONSTRAINT_OPERATOR, MEMBERSHIP_CONSTRAINT_RIGHT_OPERAND)));
        var policy = NewPolicyDefinition.Builder.aNewPolicyDefinition()
                .id("policy-" + assetId)
                .policy(new PolicySet(List.of(new PolicySet.Permission("use", constraints))))
                .build();
        managementApiClient.createPolicy(participantContextId, policy);

        // 4. contract definition for exactly this asset
        var contractDefinition = NewContractDefinition.Builder.aNewContractDefinition()
                .id("contractdef-" + assetId)
                .accessPolicyId(policy.getId())
                .contractPolicyId(policy.getId())
                .assetsSelector(Set.of(new Criterion("id", "=", assetId)))
                .build();
        managementApiClient.createContractDefinition(participantContextId, contractDefinition);
        log.info("Published asset {} for {} requiring {}", assetId, participantContextId, credentialTypes);
    }

    private void ensureCelExpression(String credentialType) {
        try {
            managementApiClient.createCelExpression(CelExpression.Builder.aNewCelExpression()
                    .id(MEMBERSHIP_EXPRESSION_ID_TEMPLATE.formatted(credentialType.toLowerCase()))
                    .leftOperand(credentialType)
                    .description("Requires an active " + credentialType)
                    .scopes(Set.of("catalog", "contract.negotiation", "transfer.process"))
                    .expression(MEMBERSHIP_EXPRESSION_TEMPLATE.formatted(credentialType))
                    .build());
        } catch (WebClientResponseException.Conflict e) {
            // already exists
        }
    }

    private static String requiredString(Map<String, Object> props, String key, String dataspaceName) {
        var value = props.get(key);
        if (value instanceof String s && StringUtils.hasText(s)) {
            return s;
        }
        throw new IllegalStateException("Dataspace %s has no property %s".formatted(dataspaceName, key));
    }
}
