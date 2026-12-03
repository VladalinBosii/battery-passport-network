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

import com.metaformsystems.redline.battery.config.BatteryProperties;
import com.metaformsystems.redline.battery.domain.BatteryDataProductRepository;
import com.metaformsystems.redline.battery.edc.EdcDataAcquisitionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Keeps products in step with their suppliers (UC2). For every input the supplier's current declaration is fetched
 * over the dataspace; when any of them changed, the product is recalculated and republished. Because a published
 * declaration can itself be the input of the next tier, a change at the steel mill reaches the battery passport within
 * a few sync rounds without anyone exchanging files.
 */
@Service
public class SupplyChainSyncService {

    private static final Logger log = LoggerFactory.getLogger(SupplyChainSyncService.class);

    private final BatteryDataProductRepository productRepository;
    private final BatteryProductService productService;
    private final EdcDataAcquisitionService acquisitionService;
    private final BatteryProperties properties;

    public SupplyChainSyncService(BatteryDataProductRepository productRepository,
                                  BatteryProductService productService,
                                  EdcDataAcquisitionService acquisitionService,
                                  BatteryProperties properties) {
        this.productRepository = productRepository;
        this.productService = productService;
        this.acquisitionService = acquisitionService;
        this.properties = properties;
    }

    /**
     * @param productId      the synced product
     * @param changedInputs  inputs whose declaration changed since the last sync
     * @param errors         inputs that could not be fetched, with the reason
     * @param republished    whether a new product version was published
     * @param productVersion published version after the sync
     */
    public record SyncResult(Long productId, List<String> changedInputs, List<String> errors, boolean republished, long productVersion) {
    }

    public SyncResult sync(Long productId) {
        var product = productService.product(productId);
        var changed = new ArrayList<String>();
        var errors = new ArrayList<String>();
        var now = Instant.now();

        for (var input : product.getInputs()) {
            try {
                var data = acquisitionService.fetch(product.getParticipantId(), input.getProviderDid(), input.getAssetId(), Map.of());
                var hash = data.contentHash() != null ? data.contentHash() : Integer.toHexString(data.content().hashCode());
                if (input.recordFetch(hash, data.version(), data.content(), now)) {
                    changed.add(input.getComponent());
                }
            } catch (RuntimeException e) {
                log.warn("Could not sync input {} of {}: {}", input.getAssetId(), product.getResourceId(), e.getMessage());
                input.recordError(e.getMessage(), now);
                errors.add(input.getComponent() + ": " + e.getMessage());
            }
        }

        var previousVersion = product.getPublishedVersion();
        var saved = productRepository.save(product);
        if (!changed.isEmpty() || previousVersion == 0) {
            saved = productService.recalculateAndPublish(saved);
        }
        return new SyncResult(productId, changed, errors, saved.getPublishedVersion() != previousVersion, saved.getPublishedVersion());
    }

    /**
     * Background sync of every product that has inputs. Failures of one product never stop the others.
     */
    @Scheduled(initialDelayString = "${battery.sync-initial-delay-ms:30000}", fixedDelayString = "${battery.sync-interval-ms:60000}")
    public void syncAll() {
        if (!Boolean.TRUE.equals(properties.syncEnabled())) {
            return;
        }
        for (var productId : productRepository.findIdsWithInputs()) {
            try {
                var result = sync(productId);
                if (result.republished()) {
                    log.info("Supply chain sync: product {} republished as version {} (changed: {})",
                            productId, result.productVersion(), result.changedInputs());
                }
            } catch (ObjectOptimisticLockingFailureException e) {
                log.info("Product {} was changed concurrently, it will be synced in the next round", productId);
            } catch (RuntimeException e) {
                log.warn("Supply chain sync of product {} failed: {}", productId, e.getMessage());
            }
        }
    }
}
