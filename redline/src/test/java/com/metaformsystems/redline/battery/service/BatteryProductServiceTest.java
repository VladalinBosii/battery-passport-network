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

import com.metaformsystems.redline.battery.client.BatteryDataPlaneClient;
import com.metaformsystems.redline.battery.config.BatteryProperties;
import com.metaformsystems.redline.battery.domain.BatteryDataProduct;
import com.metaformsystems.redline.battery.domain.BatteryDataProductRepository;
import com.metaformsystems.redline.battery.domain.ProductKind;
import com.metaformsystems.redline.domain.entity.Participant;
import com.metaformsystems.redline.domain.entity.Tenant;
import com.metaformsystems.redline.domain.repository.ParticipantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BatteryProductServiceTest {

    private static final String DID = "did:web:identityhub.edc-v.svc.cluster.local%3A7083:cellara-energy";

    private final BatteryDataProductRepository products = mock();
    private final ParticipantRepository participants = mock();
    private final BatteryDataPlaneClient dataPlane = mock();
    private final AssetPublicationService assets = mock();
    private final AtomicLong versions = new AtomicLong();
    private BatteryProductService service;

    @BeforeEach
    void setUp() {
        var tenant = new Tenant();
        tenant.setName("Cellara Energy");
        var participant = new Participant();
        participant.setId(3L);
        participant.setIdentifier(DID);
        participant.setParticipantContextId("cellara-ctx");
        participant.setTenant(tenant);
        when(participants.findById(3L)).thenReturn(Optional.of(participant));
        when(products.save(any())).thenAnswer(i -> i.getArgument(0));
        when(dataPlane.upsert(anyString(), anyString(), anyString(), any()))
                .thenAnswer(i -> Map.of("version", versions.incrementAndGet(), "contentHash", "h" + versions.get()));
        service = new BatteryProductService(products, participants, dataPlane, assets,
                new BatteryProperties(null, null, "http://dp:8188/api/battery/data", null, false, null, null, null, null));
    }

    @Test
    void declarationIsPublishedForMembers() {
        var product = service.createDeclaration(3L, 2L, Map.of("component", "Steel rack", "ownProcessKgCo2ePerUnit", 40.0), List.of());

        assertThat(product.getResourceId()).startsWith("decl-cellara-energy-");
        assertThat(product.getKind()).isEqualTo(ProductKind.MATERIAL_DECLARATION);
        assertThat(product.isAssetRegistered()).isTrue();
        assertThat(product.getSpec()).containsEntry("supplier", Map.of("name", "Cellara Energy", "did", DID));
        verify(assets).publish(eq("cellara-ctx"), eq(2L), eq(product.getResourceId()),
                eq("http://dp:8188/api/battery/data/" + product.getResourceId()), any(), eq(false), eq(List.of()));
    }

    @Test
    void restrictedPassportPassesItsAudienceToTheStreamAndPolicies() {
        var partner = "did:web:identityhub.edc-v.svc.cluster.local%3A7083:buildwell";
        var passport = service.createPassport(3L, 2L, Map.of("batteryId", "CEL-ESS-0002", "audience", List.of(partner)),
                null, List.of(), true);

        verify(assets).publish(anyString(), eq(2L), eq(passport.getSohStreamResourceId()), anyString(), any(), eq(true), eq(List.of(partner)));
        verify(assets).publish(anyString(), eq(2L), eq(passport.getResourceId()), anyString(), any(), eq(true), eq(List.of(partner)));
        assertThat(service.summary(passport)).containsEntry("audience", List.of(partner));
    }

    @Test
    void passportComesWithRestrictedSohStream() {
        var passport = service.createPassport(3L, 2L, Map.of("batteryId", "CEL-ESS-0001", "chemistry", "LFP", "ratedCapacityAh", 280.0),
                null, List.of(), true);

        assertThat(passport.getStatus()).isEqualTo("ORIGINAL");
        assertThat(passport.getSohStreamResourceId()).startsWith("soh-cellara-energy-");
        var kinds = ArgumentCaptor.forClass(String.class);
        verify(dataPlane, times(2)).upsert(anyString(), eq("cellara-ctx"), kinds.capture(), any());
        assertThat(kinds.getAllValues()).containsExactly("SOH_STREAM", "PASSPORT");
        verify(assets, times(2)).publish(anyString(), eq(2L), anyString(), anyString(), any(), eq(true), any());
    }

    @Test
    void republishingDoesNotRegisterTheAssetAgain() {
        var product = service.createDeclaration(3L, 2L, Map.of("component", "Steel rack"), List.of());
        when(products.findById(10L)).thenReturn(Optional.of(product));

        var updated = service.updateSpec(10L, Map.of("ownProcessKgCo2ePerUnit", 35.0, "supplier", "ignored"));

        assertThat(updated.getPublishedVersion()).isEqualTo(2);
        assertThat(updated.getSpec()).containsEntry("ownProcessKgCo2ePerUnit", 35.0);
        assertThat(updated.getSpec().get("supplier")).isInstanceOf(Map.class);
        verify(assets, times(1)).publish(anyString(), any(), anyString(), anyString(), any(), anyBoolean(), any());
    }

    @Test
    void rejectsInvalidInputs() {
        assertThatThrownBy(() -> service.createDeclaration(3L, 2L, Map.of("component", "Rack"),
                List.of(new BatteryProductService.InputSpec("Coil", "did:web:helix", "decl-1", 0))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.createDeclaration(3L, 2L, Map.of(), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        verify(dataPlane, never()).upsert(anyString(), anyString(), anyString(), any());
    }

    @Test
    void catalogPropertiesExposeNoRestrictedData() {
        var product = new BatteryDataProduct("passport-x-1", 3L, 2L, ProductKind.PASSPORT, "CEL-1", "ORIGINAL",
                Map.of("batteryId", "CEL-1", "category", "INDUSTRIAL", "dismantling", Map.of("x", 1)));

        var props = BatteryProductService.catalogProperties(product);

        assertThat(props).containsEntry("batteryDataKind", "PASSPORT").containsEntry("batteryId", "CEL-1")
                .doesNotContainKey("dismantling");
    }
}
