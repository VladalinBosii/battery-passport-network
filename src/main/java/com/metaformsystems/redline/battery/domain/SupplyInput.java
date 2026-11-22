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

package com.metaformsystems.redline.battery.domain;

import com.metaformsystems.redline.domain.entity.HashMapConverter;
import com.metaformsystems.redline.domain.entity.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Map;

/**
 * A supplier declaration that a product consumes (UC2). The last fetched content is kept as a snapshot so the product
 * can be recalculated without refetching, and so a change can be detected by its hash.
 */
@Entity
@Table(name = "battery_supply_inputs")
public class SupplyInput extends VersionedEntity {

    private String component;
    private String providerDid;
    private String assetId;
    private double quantity;
    private String lastHash;
    private long lastVersion;
    private Instant lastSyncedAt;

    @Column(name = "last_error", length = 2000)
    private String lastError;

    @Column(name = "snapshot", columnDefinition = "TEXT")
    @Convert(converter = HashMapConverter.class)
    private Map<String, Object> snapshot;

    public SupplyInput() {
    }

    public SupplyInput(String component, String providerDid, String assetId, double quantity) {
        this.component = component;
        this.providerDid = providerDid;
        this.assetId = assetId;
        this.quantity = quantity;
    }

    public String getComponent() {
        return component;
    }

    public String getProviderDid() {
        return providerDid;
    }

    public String getAssetId() {
        return assetId;
    }

    public double getQuantity() {
        return quantity;
    }

    public void setQuantity(double quantity) {
        this.quantity = quantity;
    }

    public String getLastHash() {
        return lastHash;
    }

    public long getLastVersion() {
        return lastVersion;
    }

    public Instant getLastSyncedAt() {
        return lastSyncedAt;
    }

    public String getLastError() {
        return lastError;
    }

    public Map<String, Object> getSnapshot() {
        return snapshot;
    }

    /**
     * Records a successful fetch.
     *
     * @return true if the declaration changed since the last fetch
     */
    public boolean recordFetch(String hash, long version, Map<String, Object> content, Instant at) {
        var changed = lastHash == null || !lastHash.equals(hash);
        this.lastHash = hash;
        this.lastVersion = version;
        this.snapshot = content;
        this.lastSyncedAt = at;
        this.lastError = null;
        return changed;
    }

    public void recordError(String error, Instant at) {
        this.lastError = error == null ? "unknown error" : error.length() > 1900 ? error.substring(0, 1900) : error;
        this.lastSyncedAt = at;
    }
}
