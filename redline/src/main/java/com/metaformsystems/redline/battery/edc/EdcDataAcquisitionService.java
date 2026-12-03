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
import com.metaformsystems.redline.domain.exception.ObjectNotFoundException;
import com.metaformsystems.redline.domain.repository.ParticipantRepository;
import com.metaformsystems.redline.domain.service.CredentialScopeResolver;
import com.metaformsystems.redline.domain.service.WebDidResolver;
import com.metaformsystems.redline.infrastructure.client.management.ManagementApiClient;
import com.metaformsystems.redline.infrastructure.client.management.dto.CatalogRequest;
import com.metaformsystems.redline.infrastructure.client.management.dto.ContractNegotiation;
import com.metaformsystems.redline.infrastructure.client.management.dto.ContractRequest;
import com.metaformsystems.redline.infrastructure.client.management.dto.Offer;
import com.metaformsystems.redline.infrastructure.client.management.dto.Dataset;
import com.metaformsystems.redline.infrastructure.client.management.dto.TransferRequest;
import com.metaformsystems.redline.infrastructure.client.siglet.SigletApiClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Gets another participant's data product over the dataspace, end to end and without user interaction:
 * <ol>
 *     <li>request the provider's catalog, presenting this participant's credentials</li>
 *     <li>negotiate a contract for the offer of the requested asset</li>
 *     <li>start an {@code HttpData-PULL} transfer and wait until it is STARTED</li>
 *     <li>get the Siglet token for the transfer</li>
 *     <li>call the provider's data API with the token</li>
 * </ol>
 * Agreements and transfers are kept and reused; only when the provider rejects the token is a new transfer started,
 * and only when that fails too is the contract negotiated again. This keeps repeated reads (live data, background
 * sync) cheap.
 */
@Service
public class EdcDataAcquisitionService {

    public static final String TRANSFER_TYPE = "HttpData-PULL";
    static final Set<String> TRANSFER_FAILED = Set.of("TERMINATED", "TERMINATING", "SUSPENDED", "COMPLETED");
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };
    private static final Logger log = LoggerFactory.getLogger(EdcDataAcquisitionService.class);

    private final ManagementApiClient managementApiClient;
    private final SigletApiClient sigletApiClient;
    private final WebDidResolver webDidResolver;
    private final ParticipantRepository participantRepository;
    private final AcquiredContractRepository contractRepository;
    private final CredentialScopeResolver scopeResolver;
    private final WebClient consumerWebClient;
    private final BatteryProperties properties;
    private final Map<String, String> tokenCache = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();
    /** Access requests started from the battery views: participantId|assetId -> negotiation id. */
    private final Map<String, String> requests = new ConcurrentHashMap<>();

    public EdcDataAcquisitionService(ManagementApiClient managementApiClient,
                                     SigletApiClient sigletApiClient,
                                     WebDidResolver webDidResolver,
                                     ParticipantRepository participantRepository,
                                     AcquiredContractRepository contractRepository,
                                     CredentialScopeResolver scopeResolver,
                                     @Qualifier("batteryConsumerWebClient") WebClient consumerWebClient,
                                     BatteryProperties properties) {
        this.managementApiClient = managementApiClient;
        this.sigletApiClient = sigletApiClient;
        this.webDidResolver = webDidResolver;
        this.participantRepository = participantRepository;
        this.contractRepository = contractRepository;
        this.scopeResolver = scopeResolver;
        this.consumerWebClient = consumerWebClient;
        this.properties = properties;
    }

    /**
     * The fetched data product.
     *
     * @param assetId     the provider's asset id
     * @param providerDid the provider
     * @param body        the response of the provider's data API ({@code content}, {@code version}, ...)
     * @param version     the content version reported by the provider
     * @param contentHash the content hash reported by the provider
     */
    public record AcquiredData(String assetId, String providerDid, Map<String, Object> body, long version, String contentHash) {

        @SuppressWarnings("unchecked")
        public Map<String, Object> content() {
            return body.get("content") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        }
    }

    /**
     * @param participantId the consuming participant (Redline database id)
     * @param providerDid   DID of the provider
     * @param assetId       the provider's asset id
     * @param query         optional query parameters for the data API (for example {@code since} for SoH streams)
     */
    public AcquiredData fetch(Long participantId, String providerDid, String assetId, Map<String, String> query) {
        var participant = participantRepository.findById(participantId)
                .orElseThrow(() -> new ObjectNotFoundException("Participant not found with id: " + participantId));
        if (participant.getParticipantContextId() == null) {
            throw new AcquisitionException("Participant " + participant.getIdentifier() + " is not fully onboarded yet");
        }

        var lock = locks.computeIfAbsent(participantId + "|" + assetId, k -> new Object());
        synchronized (lock) {
            var contract = contractRepository.findByParticipantIdAndAssetId(participantId, assetId)
                    .orElseGet(() -> new AcquiredContract(participantId, assetId, providerDid));

            for (int attempt = 0; attempt < 3; attempt++) {
                ensureAgreement(participant, providerDid, contract);
                var token = ensureToken(participant, providerDid, contract);
                try {
                    var body = callDataApi(contract.getEndpointUrl(), token, query);
                    var version = body.get("version") instanceof Number n ? n.longValue() : 0L;
                    var hash = body.get("contentHash") instanceof String s ? s : null;
                    return new AcquiredData(assetId, providerDid, body, version, hash);
                } catch (WebClientResponseException.Unauthorized | WebClientResponseException.Forbidden e) {
                    // token expired or revoked: drop the transfer first, then the agreement on the next failure
                    log.info("Provider {} rejected token for asset {} (attempt {}): {}", providerDid, assetId, attempt + 1, e.getStatusCode());
                    tokenCache.remove(String.valueOf(contract.getTransferProcessId()));
                    contract.setTransferProcessId(null);
                    if (attempt == 1) {
                        contract.setAgreementId(null);
                    }
                    contractRepository.save(contract);
                } catch (WebClientResponseException.NotFound e) {
                    throw new AcquisitionException("The provider no longer serves " + assetId, e);
                }
            }
            throw new AcquisitionException("The provider keeps rejecting access to " + assetId + "; check that you still hold the required credentials");
        }
    }

    private void ensureAgreement(Participant participant, String providerDid, AcquiredContract contract) {
        if (contract.getAgreementId() != null && contract.getEndpointUrl() != null) {
            return;
        }
        var contextId = participant.getParticipantContextId();
        var address = resolveAddress(providerDid);
        var catalog = managementApiClient.getCatalog(contextId, CatalogRequest.Builder.newInstance()
                .counterPartyId(providerDid)
                .counterPartyAddress(address)
                .additionalScopes(scopeResolver.scopesFor(participant.getId()))
                .build());

        var datasets = catalog == null || catalog.getDataset() == null ? List.<Dataset>of() : catalog.getDataset();
        var dataset = datasets.stream()
                .filter(d -> contract.getAssetId().equals(d.getId()))
                .findFirst()
                .orElseThrow(() -> new AcquisitionException(
                        "Asset %s is not offered to you by %s. Its policy may require a credential you do not hold (for example legitimate interest)."
                                .formatted(contract.getAssetId(), providerDid)));
        if (dataset.getHasPolicy() == null || dataset.getHasPolicy().isEmpty()) {
            throw new AcquisitionException("Asset " + contract.getAssetId() + " has no contract offer");
        }
        var endpointUrl = DatasetProperties.get(dataset.getProperties(), "endpointUrl");
        if (endpointUrl == null) {
            throw new AcquisitionException("Asset " + contract.getAssetId() + " does not publish an endpointUrl");
        }

        // Access is requested by the user on the Explore page (contract negotiation); the provider's policy decides
        // whether it is granted. Here we only use agreements that already exist.
        var agreementId = grantedAgreements(participant).get(contract.getAssetId());
        if (agreementId == null) {
            var name = DatasetProperties.get(dataset.getProperties(), "name");
            throw new NoAccessException(
                    "No access yet to %s. Request access on the Explore page; it is used automatically once the provider grants it."
                            .formatted(name == null ? contract.getAssetId() : "'" + name + "'"));
        }

        contract.setAgreementId(agreementId);
        contract.setEndpointUrl(endpointUrl);
        contract.setTransferProcessId(null);
        contractRepository.save(contract);
        log.info("Using agreement {} with {} for asset {}", agreementId, providerDid, contract.getAssetId());
    }

    /**
     * Requests access to a partner's data product: reads the partner's catalog and starts a contract negotiation with
     * the offer, exactly like the Explore page. Returns immediately; the provider's policy decides, see
     * {@link #requestState}.
     *
     * @return the negotiation id
     */
    public String requestAccess(Long participantId, String providerDid, String assetId) {
        var participant = participantRepository.findById(participantId)
                .orElseThrow(() -> new ObjectNotFoundException("Participant not found with id: " + participantId));
        var contextId = participant.getParticipantContextId();
        if (contextId == null) {
            throw new AcquisitionException("Participant " + participant.getIdentifier() + " is not fully onboarded yet");
        }
        var address = resolveAddress(providerDid);
        var catalog = managementApiClient.getCatalog(contextId, CatalogRequest.Builder.newInstance()
                .counterPartyId(providerDid)
                .counterPartyAddress(address)
                .additionalScopes(scopeResolver.scopesFor(participantId))
                .build());
        var datasets = catalog == null || catalog.getDataset() == null ? List.<Dataset>of() : catalog.getDataset();
        var dataset = datasets.stream().filter(d -> assetId.equals(d.getId())).findFirst()
                .orElseThrow(() -> new AcquisitionException("Asset %s is not offered to you by %s".formatted(assetId, providerDid)));
        if (dataset.getHasPolicy() == null || dataset.getHasPolicy().isEmpty()) {
            throw new AcquisitionException("Asset " + assetId + " has no contract offer");
        }
        var catalogOffer = dataset.getHasPolicy().get(0);
        var offer = Offer.Builder.anOffer()
                .id(catalogOffer.getId())
                .target(assetId)
                .assigner(providerDid)
                .permission(catalogOffer.getPermission())
                .prohibition(catalogOffer.getProhibition())
                .obligation(catalogOffer.getObligation())
                .build();
        var negotiationId = managementApiClient.initiateContractNegotiation(contextId, ContractRequest.Builder.aContractRequest()
                .providerId(providerDid)
                .counterPartyAddress(address)
                .policy(offer)
                .build());
        requests.put(participantId + "|" + assetId, negotiationId);
        log.info("{} requested access to {} of {} (negotiation {})", participant.getIdentifier(), assetId, providerDid, negotiationId);
        return negotiationId;
    }

    /**
     * State of an access request: the EDC negotiation state (REQUESTED, AGREED, VERIFIED, FINALIZED, TERMINATED...).
     */
    public String requestState(Long participantId, String negotiationId) {
        var participant = participantRepository.findById(participantId)
                .orElseThrow(() -> new ObjectNotFoundException("Participant not found with id: " + participantId));
        var negotiation = managementApiClient.getContractNegotiation(participant.getParticipantContextId(), negotiationId);
        return negotiation == null ? "UNKNOWN" : negotiation.getState();
    }

    /**
     * Access requests of this participant that are still running: asset id -> negotiation state. Finished ones
     * (finalized or terminated) are reported once and then forgotten.
     */
    public Map<String, String> openRequests(Long participantId) {
        var result = new HashMap<String, String>();
        var prefix = participantId + "|";
        requests.forEach((key, negotiationId) -> {
            if (!key.startsWith(prefix)) {
                return;
            }
            String state;
            try {
                state = requestState(participantId, negotiationId);
            } catch (RuntimeException e) {
                state = "UNKNOWN";
            }
            result.put(key.substring(prefix.length()), state);
            if ("FINALIZED".equals(state) || "TERMINATED".equals(state)) {
                requests.remove(key);
            }
        });
        return result;
    }

    /**
     * Assets this participant has been granted access to: asset id -> contract agreement id. Only finalized
     * negotiations in which the participant is the consumer count.
     */
    public Map<String, String> grantedAgreements(Long participantId) {
        var participant = participantRepository.findById(participantId)
                .orElseThrow(() -> new ObjectNotFoundException("Participant not found with id: " + participantId));
        return participant.getParticipantContextId() == null ? Map.of() : grantedAgreements(participant);
    }

    private Map<String, String> grantedAgreements(Participant participant) {
        var contextId = participant.getParticipantContextId();
        var result = new HashMap<String, String>();
        List<ContractNegotiation> negotiations;
        try {
            negotiations = managementApiClient.listContracts(contextId);
        } catch (RuntimeException e) {
            log.warn("Could not list contract negotiations of {}: {}", contextId, e.getMessage());
            return result;
        }
        for (var negotiation : negotiations == null ? List.<ContractNegotiation>of() : negotiations) {
            if (!"FINALIZED".equals(negotiation.getState()) || "PROVIDER".equalsIgnoreCase(negotiation.getType())) {
                continue;
            }
            var agreement = negotiation.getContractAgreement();
            if (agreement == null) {
                try {
                    agreement = managementApiClient.getAgreement(contextId, negotiation.getId());
                } catch (RuntimeException e) {
                    log.debug("No agreement for negotiation {}: {}", negotiation.getId(), e.getMessage());
                    continue;
                }
            }
            if (agreement == null || agreement.getAssetId() == null) {
                continue;
            }
            var agreementId = negotiation.getContractAgreementId() != null ? negotiation.getContractAgreementId() : agreement.getId();
            if (agreementId != null) {
                result.putIfAbsent(agreement.getAssetId(), agreementId);
            }
        }
        return result;
    }

    private String ensureToken(Participant participant, String providerDid, AcquiredContract contract) {
        var contextId = participant.getParticipantContextId();
        if (contract.getTransferProcessId() != null) {
            var cached = tokenCache.get(contract.getTransferProcessId());
            if (cached != null) {
                return cached;
            }
            var token = tokenFromSiglet(contextId, contract.getTransferProcessId());
            if (token != null) {
                tokenCache.put(contract.getTransferProcessId(), token);
                return token;
            }
        }

        var transferId = managementApiClient.initiateTransferProcess(contextId, TransferRequest.Builder.aTransferRequest()
                .counterPartyAddress(resolveAddress(providerDid))
                .contractId(contract.getAgreementId())
                .transferType(TRANSFER_TYPE)
                .build());
        await("data transfer for " + contract.getAssetId(), () -> {
            var process = managementApiClient.getTransferProcess(contextId, transferId);
            if (process == null) {
                return null;
            }
            if (TRANSFER_FAILED.contains(process.getState())) {
                throw new AcquisitionException("The transfer for " + contract.getAssetId() + " ended in state " + process.getState());
            }
            return "STARTED".equals(process.getState()) ? process.getState() : null;
        });
        var token = tokenFromSiglet(contextId, transferId);
        if (token == null) {
            throw new AcquisitionException("No access token was issued for " + contract.getAssetId());
        }
        contract.setTransferProcessId(transferId);
        contractRepository.save(contract);
        tokenCache.put(transferId, token);
        return token;
    }

    private String tokenFromSiglet(String contextId, String transferId) {
        try {
            var address = sigletApiClient.getDataAddress(contextId, transferId);
            return address != null && address.get("token") instanceof String s && !s.isBlank() ? s : null;
        } catch (RuntimeException e) {
            log.debug("No Siglet token for transfer {}: {}", transferId, e.getMessage());
            return null;
        }
    }

    private Map<String, Object> callDataApi(String endpointUrl, String token, Map<String, String> query) {
        var uri = UriComponentsBuilder.fromUriString(endpointUrl);
        if (query != null) {
            query.forEach(uri::queryParam);
        }
        var body = consumerWebClient.get()
                .uri(uri.build().toUri())
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .retrieve()
                .bodyToMono(MAP)
                .block(Duration.ofSeconds(20));
        if (body == null) {
            throw new AcquisitionException("Empty response from " + endpointUrl);
        }
        return body;
    }

    private String resolveAddress(String providerDid) {
        var address = webDidResolver.resolveProtocolEndpoints(providerDid);
        if (address == null) {
            throw new AcquisitionException("Could not resolve the connector address of " + providerDid);
        }
        return address;
    }

    /**
     * Polls until the supplier returns a non-null value or the configured timeout passes.
     */
    <T> T await(String what, Supplier<T> check) {
        var deadline = Instant.now().plus(properties.negotiationTimeout());
        while (Instant.now().isBefore(deadline)) {
            var value = check.get();
            if (value != null) {
                return value;
            }
            try {
                Thread.sleep(properties.pollInterval().toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AcquisitionException("Interrupted while waiting for " + what, e);
            }
        }
        throw new AcquisitionException("Timed out waiting for " + what);
    }
}
