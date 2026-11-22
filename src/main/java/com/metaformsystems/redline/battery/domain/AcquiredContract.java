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

import com.metaformsystems.redline.domain.entity.VersionedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * A contract a participant holds for another participant's data product, together with the transfer process whose
 * Siglet token is used to call the provider's data API. Reused until the provider rejects it, so repeated reads do not
 * negotiate again. The token itself is never stored; it is fetched from Siglet and cached in memory.
 */
@Entity
@Table(name = "battery_acquired_contracts",
        uniqueConstraints = @UniqueConstraint(columnNames = {"participant_id", "asset_id"}))
public class AcquiredContract extends VersionedEntity {

    @Column(name = "participant_id", nullable = false)
    private Long participantId;

    @Column(name = "asset_id", nullable = false)
    private String assetId;

    private String providerDid;
    private String agreementId;
    private String transferProcessId;

    @Column(length = 1000)
    private String endpointUrl;

    public AcquiredContract() {
    }

    public AcquiredContract(Long participantId, String assetId, String providerDid) {
        this.participantId = participantId;
        this.assetId = assetId;
        this.providerDid = providerDid;
    }

    public Long getParticipantId() {
        return participantId;
    }

    public String getAssetId() {
        return assetId;
    }

    public String getProviderDid() {
        return providerDid;
    }

    public String getAgreementId() {
        return agreementId;
    }

    public void setAgreementId(String agreementId) {
        this.agreementId = agreementId;
    }

    public String getTransferProcessId() {
        return transferProcessId;
    }

    public void setTransferProcessId(String transferProcessId) {
        this.transferProcessId = transferProcessId;
    }

    public String getEndpointUrl() {
        return endpointUrl;
    }

    public void setEndpointUrl(String endpointUrl) {
        this.endpointUrl = endpointUrl;
    }
}
