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

package com.metaformsystems.redline.battery.client;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Client for the data plane's internal battery API: this is where an economic operator publishes the content behind
 * its EDC assets.
 */
@Component
public class BatteryDataPlaneClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST = new ParameterizedTypeReference<>() {
    };
    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final WebClient webClient;

    public BatteryDataPlaneClient(@Qualifier("batteryDataPlaneWebClient") WebClient webClient) {
        this.webClient = webClient;
    }

    /**
     * Creates or replaces the content of a resource.
     *
     * @return resource metadata, including the version and content hash after the write
     */
    public Map<String, Object> upsert(String resourceId, String ownerContextId, String kind, Map<String, Object> content) {
        return webClient.put()
                .uri("/resources/{id}", resourceId)
                .bodyValue(Map.of("owner", ownerContextId, "kind", kind, "content", content))
                .retrieve()
                .bodyToMono(MAP)
                .block(TIMEOUT);
    }

    /**
     * @return the resource including its content, or null if it does not exist
     */
    public Map<String, Object> get(String resourceId) {
        try {
            return webClient.get()
                    .uri("/resources/{id}", resourceId)
                    .retrieve()
                    .bodyToMono(MAP)
                    .block(TIMEOUT);
        } catch (WebClientResponseException.NotFound e) {
            return null;
        }
    }

    public List<Map<String, Object>> readings(String resourceId, long since, int limit) {
        return webClient.get()
                .uri(uri -> uri.path("/resources/{id}/readings").queryParam("since", since).queryParam("limit", limit).build(resourceId))
                .retrieve()
                .bodyToMono(LIST)
                .block(TIMEOUT);
    }
}
