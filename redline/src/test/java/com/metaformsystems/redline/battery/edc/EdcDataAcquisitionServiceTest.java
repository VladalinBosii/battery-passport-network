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

package com.metaformsystems.redline.battery.edc;

import com.metaformsystems.redline.battery.config.BatteryProperties;
import com.metaformsystems.redline.battery.domain.AcquiredContract;
import com.metaformsystems.redline.battery.domain.AcquiredContractRepository;
import com.metaformsystems.redline.domain.entity.Participant;
import com.metaformsystems.redline.domain.repository.ParticipantRepository;
import com.metaformsystems.redline.domain.service.CredentialScopeResolver;
import com.metaformsystems.redline.domain.service.WebDidResolver;
import com.metaformsystems.redline.infrastructure.client.management.ManagementApiClient;
import com.metaformsystems.redline.infrastructure.client.management.dto.Catalog;
import com.metaformsystems.redline.infrastructure.client.management.dto.ContractAgreement;
import com.metaformsystems.redline.infrastructure.client.management.dto.ContractNegotiation;
import com.metaformsystems.redline.infrastructure.client.management.dto.Dataset;
import com.metaformsystems.redline.infrastructure.client.management.dto.Offer;
import com.metaformsystems.redline.infrastructure.client.management.dto.TransferProcess;
import com.metaformsystems.redline.infrastructure.client.siglet.SigletApiClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EdcDataAcquisitionServiceTest {

    private static final String PROVIDER = "did:web:identityhub%3A7083:voltamotors";
    private static final String ASSET = "passport-voltamotors-1234";

    private final ManagementApiClient management = mock();
    private final SigletApiClient siglet = mock();
    private final WebDidResolver didResolver = mock();
    private final ParticipantRepository participants = mock();
    private final AcquiredContractRepository contracts = mock();
    private final CredentialScopeResolver scopes = mock();
    private final AtomicReference<AcquiredContract> stored = new AtomicReference<>();
    private MockWebServer provider;
    private EdcDataAcquisitionService service;

    @BeforeEach
    void setUp() throws IOException {
        provider = new MockWebServer();
        provider.start();

        var participant = new Participant();
        participant.setId(7L);
        participant.setIdentifier("renewcell");
        participant.setParticipantContextId("renewcell-ctx");
        when(participants.findById(7L)).thenReturn(Optional.of(participant));
        when(scopes.scopesFor(7L)).thenReturn(List.of("org.eclipse.dspace.dcp.vc.type:BatteryLegitimateInterestCredential:read"));
        when(didResolver.resolveProtocolEndpoints(PROVIDER)).thenReturn("http://controlplane/api/dsp");

        // the repository keeps one contract in memory
        when(contracts.findByParticipantIdAndAssetId(anyLong(), anyString())).thenAnswer(i -> Optional.ofNullable(stored.get()));
        when(contracts.save(any())).thenAnswer(i -> {
            stored.set(i.getArgument(0));
            return i.getArgument(0);
        });

        var dataset = new Dataset();
        dataset.setId(ASSET);
        var offer = Offer.Builder.anOffer().id("offer-1").build();
        dataset.setHasPolicy(List.of(offer));
        dataset.setProperties(Map.of("edc:endpointUrl", provider.url("/api/battery/data/" + ASSET).toString()));
        var catalog = new Catalog();
        catalog.setDataset(List.of(dataset));
        when(management.getCatalog(eq("renewcell-ctx"), any())).thenReturn(catalog);

        // access was requested on the Explore page and granted
        when(management.listContracts("renewcell-ctx")).thenReturn(List.of(negotiation("FINALIZED", "CONSUMER", ASSET)));

        when(management.initiateTransferProcess(eq("renewcell-ctx"), any())).thenReturn("tp-1", "tp-2");
        var started = new TransferProcess();
        started.setState("STARTED");
        when(management.getTransferProcess(eq("renewcell-ctx"), anyString())).thenReturn(started);
        when(siglet.getDataAddress("renewcell-ctx", "tp-1")).thenReturn(Map.of("token", "token-1"));
        when(siglet.getDataAddress("renewcell-ctx", "tp-2")).thenReturn(Map.of("token", "token-2"));

        var properties = new BatteryProperties(null, null, null, null, true, 70.0, Duration.ofSeconds(2), Duration.ofMillis(10), null);
        service = new EdcDataAcquisitionService(management, siglet, didResolver, participants, contracts, scopes,
                WebClient.builder().build(), properties);
    }

    @AfterEach
    void tearDown() throws IOException {
        provider.shutdown();
    }

    private static ContractNegotiation negotiation(String state, String type, String assetId) {
        var agreement = new ContractAgreement();
        agreement.setId("agreement-1");
        agreement.setAssetId(assetId);
        var negotiation = new ContractNegotiation();
        negotiation.setId("neg-" + assetId);
        negotiation.setState(state);
        negotiation.setType(type);
        negotiation.setContractAgreementId("agreement-1");
        negotiation.setContractAgreement(agreement);
        return negotiation;
    }

    private static MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }

    @Test
    void usesGrantedAgreementTransfersAndReads() throws InterruptedException {
        provider.enqueue(json("{\"id\":\"" + ASSET + "\",\"version\":3,\"contentHash\":\"abc\",\"content\":{\"public\":{\"batteryId\":\"VM-1\"}}}"));

        var data = service.fetch(7L, PROVIDER, ASSET, Map.of());

        assertThat(data.version()).isEqualTo(3);
        assertThat(data.contentHash()).isEqualTo("abc");
        assertThat(data.content()).containsKey("public");
        var request = provider.takeRequest();
        assertThat(request.getHeader("Authorization")).isEqualTo("Bearer token-1");
        assertThat(stored.get().getAgreementId()).isEqualTo("agreement-1");
        assertThat(stored.get().getTransferProcessId()).isEqualTo("tp-1");
        verify(management, never()).initiateContractNegotiation(any(), any());
    }

    @Test
    void reusesAgreementAndTokenOnLaterReads() throws InterruptedException {
        provider.enqueue(json("{\"version\":1,\"content\":{}}"));
        provider.enqueue(json("{\"version\":1,\"content\":{}}"));

        service.fetch(7L, PROVIDER, ASSET, Map.of());
        service.fetch(7L, PROVIDER, ASSET, Map.of("since", "100"));

        verify(management, times(1)).listContracts(any());
        verify(management, times(1)).initiateTransferProcess(any(), any());
        provider.takeRequest();
        assertThat(provider.takeRequest().getPath()).endsWith("?since=100");
    }

    @Test
    void startsNewTransferWhenTokenIsRejected() throws InterruptedException {
        provider.enqueue(new MockResponse().setResponseCode(401));
        provider.enqueue(json("{\"version\":2,\"content\":{}}"));

        var data = service.fetch(7L, PROVIDER, ASSET, Map.of());

        assertThat(data.version()).isEqualTo(2);
        provider.takeRequest();
        assertThat(provider.takeRequest().getHeader("Authorization")).isEqualTo("Bearer token-2");
        verify(management, never()).initiateContractNegotiation(any(), any());
        verify(management, times(2)).initiateTransferProcess(any(), any());
    }

    @Test
    void explainsWhenTheAssetIsNotOffered() {
        var empty = new Catalog();
        empty.setDataset(List.of());
        when(management.getCatalog(eq("renewcell-ctx"), any())).thenReturn(empty);

        assertThatThrownBy(() -> service.fetch(7L, PROVIDER, ASSET, Map.of()))
                .isInstanceOf(AcquisitionException.class)
                .hasMessageContaining("legitimate interest");
        verify(management, never()).initiateContractNegotiation(any(), any());
    }

    @Test
    void asksToRequestAccessWhenThereIsNoAgreement() {
        when(management.listContracts("renewcell-ctx")).thenReturn(List.of());

        assertThatThrownBy(() -> service.fetch(7L, PROVIDER, ASSET, Map.of()))
                .isInstanceOf(NoAccessException.class)
                .hasMessageContaining("Explore");
        verify(management, never()).initiateContractNegotiation(any(), any());
        verify(management, never()).initiateTransferProcess(any(), any());
    }

    @Test
    void ignoresPendingNegotiationsAndProviderSideAgreements() {
        when(management.listContracts("renewcell-ctx")).thenReturn(List.of(
                negotiation("REQUESTED", "CONSUMER", ASSET), negotiation("FINALIZED", "PROVIDER", ASSET)));

        assertThatThrownBy(() -> service.fetch(7L, PROVIDER, ASSET, Map.of()))
                .isInstanceOf(NoAccessException.class);
    }

    @Test
    void listsGrantedAssets() {
        assertThat(service.grantedAgreements(7L)).containsEntry(ASSET, "agreement-1");
    }

    @Test
    void requestsAccessWithTheCatalogOfferAndTracksIt() {
        when(management.initiateContractNegotiation(eq("renewcell-ctx"), any())).thenReturn("neg-9");
        var requested = new ContractNegotiation();
        requested.setState("REQUESTED");
        when(management.getContractNegotiation("renewcell-ctx", "neg-9")).thenReturn(requested);

        assertThat(service.requestAccess(7L, PROVIDER, ASSET)).isEqualTo("neg-9");
        assertThat(service.openRequests(7L)).containsEntry(ASSET, "REQUESTED");

        requested.setState("FINALIZED");
        assertThat(service.openRequests(7L)).containsEntry(ASSET, "FINALIZED");
        assertThat(service.openRequests(7L)).isEmpty();
    }
}
