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

package com.metaformsystems.redline.battery.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings of the battery passport module. All can be set through environment variables, for example
 * {@code BATTERY_DATAPLANE_INTERNALURL} or {@code BATTERY_SYNC_INTERVAL}.
 *
 * @param dataplaneInternalUrl   base URL of the data plane's internal battery API (cluster internal)
 * @param dataplaneApiKey        API key for the internal battery API
 * @param dataplaneDataUrl       base URL of the consumer data API, used as the asset's data address; consumers call
 *                               {@code {dataplaneDataUrl}/{assetId}} with their Siglet token
 * @param publicPassportUrl      base URL of the public passport API (QR code target)
 * @param syncEnabled            whether the background supply chain sync runs (interval: battery.sync-interval-ms)
 * @param didTemplate            how a participant's DID is formed: {identifier} is replaced by the participant identifier
 * @param minStateOfHealth       minimum state of health (percent) for a battery to be repurposed
 * @param negotiationTimeout     maximum time to wait for a contract negotiation or transfer to complete
 * @param pollInterval           how often negotiation and transfer state is polled
 */
@ConfigurationProperties(prefix = "battery")
public record BatteryProperties(
        String dataplaneInternalUrl,
        String dataplaneApiKey,
        String dataplaneDataUrl,
        String publicPassportUrl,
        Boolean syncEnabled,
        Double minStateOfHealth,
        Duration negotiationTimeout,
        Duration pollInterval,
        String didTemplate
) {
    public BatteryProperties {
        if (dataplaneInternalUrl == null) {
            dataplaneInternalUrl = "http://dataplane.edc-v.svc.cluster.local:8083/api/control/battery";
        }
        if (dataplaneDataUrl == null) {
            dataplaneDataUrl = "http://dataplane.edc-v.svc.cluster.local:8188/api/battery/data";
        }
        if (publicPassportUrl == null) {
            publicPassportUrl = "http://dp.localhost/passport/api/passport/passports";
        }
        if (syncEnabled == null) {
            syncEnabled = Boolean.TRUE;
        }
        if (minStateOfHealth == null) {
            minStateOfHealth = 70.0;
        }
        if (negotiationTimeout == null) {
            negotiationTimeout = Duration.ofSeconds(60);
        }
        if (pollInterval == null) {
            pollInterval = Duration.ofMillis(750);
        }
        if (didTemplate == null) {
            didTemplate = "did:web:identityhub.edc-v.svc.cluster.local%3A7083:{identifier}";
        }
    }

    /**
     * @return the DID of a participant: participants registered through the portal already use their DID as identifier,
     * otherwise the template is applied
     */
    public String didOf(String identifier) {
        if (identifier != null && identifier.startsWith("did:")) {
            return identifier;
        }
        return didTemplate.replace("{identifier}", String.valueOf(identifier));
    }
}
