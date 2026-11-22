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

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(BatteryProperties.class)
public class BatteryConfig {

    /**
     * Client for the data plane's internal battery API. The API key is sent on every call when configured.
     */
    @Bean
    public WebClient batteryDataPlaneWebClient(WebClient.Builder builder, BatteryProperties properties) {
        var client = builder.clone().baseUrl(properties.dataplaneInternalUrl());
        if (properties.dataplaneApiKey() != null && !properties.dataplaneApiKey().isBlank()) {
            client.defaultHeader("X-Api-Key", properties.dataplaneApiKey());
        }
        return client.build();
    }

    /**
     * Plain client for calling providers' data APIs with a Siglet token.
     */
    @Bean
    public WebClient batteryConsumerWebClient(WebClient.Builder builder) {
        return builder.clone().build();
    }
}
