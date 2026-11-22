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
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A battery data product owned by one participant: a passport, a state-of-health stream or a material declaration.
 * The content itself is published to the data plane; this entity holds the operator's own input data ({@code spec}),
 * the last calculated figures ({@code computed}) and the supply chain inputs.
 */
@Entity
@Table(name = "battery_data_products")
public class BatteryDataProduct extends VersionedEntity {

    @Column(nullable = false, unique = true)
    private String resourceId;

    @Column(nullable = false)
    private Long participantId;

    @Column(nullable = false)
    private Long dataspaceId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ProductKind kind;

    private String title;
    private String status;

    @Column(name = "spec", columnDefinition = "TEXT")
    @Convert(converter = HashMapConverter.class)
    private Map<String, Object> spec = new HashMap<>();

    @Column(name = "computed", columnDefinition = "TEXT")
    @Convert(converter = HashMapConverter.class)
    private Map<String, Object> computed = new HashMap<>();

    private long publishedVersion;
    private String publishedHash;
    private Instant lastPublishedAt;
    private boolean assetRegistered;
    private String sohStreamResourceId;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "product_id")
    private List<SupplyInput> inputs = new ArrayList<>();

    public BatteryDataProduct() {
    }

    public BatteryDataProduct(String resourceId, Long participantId, Long dataspaceId, ProductKind kind, String title,
                              String status, Map<String, Object> spec) {
        this.resourceId = resourceId;
        this.participantId = participantId;
        this.dataspaceId = dataspaceId;
        this.kind = kind;
        this.title = title;
        this.status = status;
        this.spec = spec == null ? new HashMap<>() : new HashMap<>(spec);
    }

    public String getResourceId() {
        return resourceId;
    }

    public Long getParticipantId() {
        return participantId;
    }

    public Long getDataspaceId() {
        return dataspaceId;
    }

    public ProductKind getKind() {
        return kind;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Map<String, Object> getSpec() {
        return spec == null ? Map.of() : spec;
    }

    public void setSpec(Map<String, Object> spec) {
        this.spec = spec == null ? new HashMap<>() : new HashMap<>(spec);
    }

    public Map<String, Object> getComputed() {
        return computed == null ? Map.of() : computed;
    }

    public void setComputed(Map<String, Object> computed) {
        this.computed = computed == null ? new HashMap<>() : new HashMap<>(computed);
    }

    public long getPublishedVersion() {
        return publishedVersion;
    }

    public String getPublishedHash() {
        return publishedHash;
    }

    public Instant getLastPublishedAt() {
        return lastPublishedAt;
    }

    public void recordPublication(long version, String hash, Instant at) {
        this.publishedVersion = version;
        this.publishedHash = hash;
        this.lastPublishedAt = at;
    }

    public boolean isAssetRegistered() {
        return assetRegistered;
    }

    public void setAssetRegistered(boolean assetRegistered) {
        this.assetRegistered = assetRegistered;
    }

    public String getSohStreamResourceId() {
        return sohStreamResourceId;
    }

    public void setSohStreamResourceId(String sohStreamResourceId) {
        this.sohStreamResourceId = sohStreamResourceId;
    }

    public List<SupplyInput> getInputs() {
        return inputs;
    }
}
