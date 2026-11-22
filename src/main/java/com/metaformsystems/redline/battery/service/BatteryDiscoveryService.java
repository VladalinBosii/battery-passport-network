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

import com.metaformsystems.redline.battery.edc.DatasetProperties;
import com.metaformsystems.redline.domain.exception.ObjectNotFoundException;
import com.metaformsystems.redline.domain.repository.DataspaceRepository;
import com.metaformsystems.redline.domain.repository.ParticipantRepository;
import com.metaformsystems.redline.domain.service.DataAccessService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lists the battery data products the participant's partners offer to it, across all dataspaces it belongs to.
 * Restricted offers only appear when the participant holds the legitimate-interest credential of that dataspace,
 * because the provider's access policy filters the catalog.
 */
@Service
public class BatteryDiscoveryService {

    private static final Logger log = LoggerFactory.getLogger(BatteryDiscoveryService.class);
    private static final String[] PROPERTIES = {"name", "description", "batteryId", "batteryCategory", "chemistry", "status", "sohAssetId", "accessLevel"};

    private final ParticipantRepository participantRepository;
    private final DataspaceRepository dataspaceRepository;
    private final DataAccessService dataAccessService;
    private final TransactionTemplate transactionTemplate;

    public BatteryDiscoveryService(ParticipantRepository participantRepository, DataspaceRepository dataspaceRepository,
                                   DataAccessService dataAccessService, TransactionTemplate transactionTemplate) {
        this.participantRepository = participantRepository;
        this.dataspaceRepository = dataspaceRepository;
        this.dataAccessService = dataAccessService;
        this.transactionTemplate = transactionTemplate;
    }

    private record PartnerInDataspace(String did, String nickname, String dataspace) {
    }

    /**
     * @param kind optional filter: PASSPORT, SOH_STREAM or MATERIAL_DECLARATION
     */
    public List<Map<String, Object>> discover(Long participantId, String kind) {
        var result = new ArrayList<Map<String, Object>>();
        for (var partner : partnersOf(participantId)) {
            try {
                var catalog = dataAccessService.requestCatalog(participantId, partner.did(), "no-cache");
                if (catalog == null || catalog.getDataset() == null) {
                    continue;
                }
                for (var dataset : catalog.getDataset()) {
                    var props = dataset.getProperties();
                    var dataKind = DatasetProperties.get(props, "batteryDataKind");
                    if (dataKind == null || (kind != null && !kind.equalsIgnoreCase(dataKind))) {
                        continue;
                    }
                    var entry = new LinkedHashMap<String, Object>();
                    entry.put("assetId", dataset.getId());
                    entry.put("kind", dataKind);
                    for (var key : PROPERTIES) {
                        entry.put(key, DatasetProperties.get(props, key));
                    }
                    entry.put("providerDid", partner.did());
                    entry.put("providerName", partner.nickname());
                    entry.put("dataspace", partner.dataspace());
                    result.add(entry);
                }
            } catch (RuntimeException e) {
                log.warn("Catalog of partner {} could not be read: {}", partner.did(), e.getMessage());
            }
        }
        return result;
    }

    /**
     * Reads the partner list in a short read-only transaction, so no database connection is held while catalogs are
     * requested over the network.
     */
    private List<PartnerInDataspace> partnersOf(Long participantId) {
        return transactionTemplate.execute(status -> {
            var participant = participantRepository.findById(participantId)
                    .orElseThrow(() -> new ObjectNotFoundException("Participant not found with id: " + participantId));
            var partners = new ArrayList<PartnerInDataspace>();
            var seen = new HashSet<String>();
            for (var info : participant.getDataspaceInfos()) {
                var dataspaceName = dataspaceRepository.findById(info.getDataspaceId()).map(d -> d.getName()).orElse("unknown");
                for (var partner : info.getPartners()) {
                    if (seen.add(partner.identifier())) {
                        partners.add(new PartnerInDataspace(partner.identifier(), partner.nickname(), dataspaceName));
                    }
                }
            }
            return partners;
        });
    }
}
