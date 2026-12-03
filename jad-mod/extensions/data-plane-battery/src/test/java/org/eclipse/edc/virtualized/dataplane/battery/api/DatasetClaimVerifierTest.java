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

package org.eclipse.edc.virtualized.dataplane.battery.api;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import org.eclipse.edc.spi.iam.ClaimToken;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.edc.api.authentication.filter.Constants.REQUEST_PROPERTY_CLAIMS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DatasetClaimVerifierTest {

    private final DatasetClaimVerifier verifier = new DatasetClaimVerifier(List.of("datasetId", "dataset_id"));

    private static ContainerRequestContext requestWith(Object claims) {
        var ctx = mock(ContainerRequestContext.class);
        when(ctx.getProperty(REQUEST_PROPERTY_CLAIMS)).thenReturn(claims);
        return ctx;
    }

    private static int statusOf(Throwable t) {
        return ((WebApplicationException) t).getResponse().getStatus();
    }

    @Test
    void acceptsTokenIssuedForTheRequestedAsset() {
        var token = ClaimToken.Builder.newInstance().claim("datasetId", "passport-1").build();

        assertThat(verifier.verify(requestWith(token), "passport-1")).isSameAs(token);
    }

    @Test
    void acceptsFallbackClaimName() {
        var token = ClaimToken.Builder.newInstance().claim("dataset_id", "passport-1").build();

        assertThat(verifier.verify(requestWith(token), "passport-1")).isSameAs(token);
    }

    @Test
    void rejectsTokenForAnotherAsset() {
        var token = ClaimToken.Builder.newInstance().claim("datasetId", "passport-2").build();

        assertThatThrownBy(() -> verifier.verify(requestWith(token), "passport-1"))
                .isInstanceOf(WebApplicationException.class)
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(403));
    }

    @Test
    void rejectsTokenWithoutDatasetClaim() {
        var token = ClaimToken.Builder.newInstance().claim("sub", "consumer").build();

        assertThatThrownBy(() -> verifier.verify(requestWith(token), "passport-1"))
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(403));
    }

    @Test
    void rejectsRequestWithoutValidatedToken() {
        assertThatThrownBy(() -> verifier.verify(requestWith(null), "passport-1"))
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(401));
        assertThatThrownBy(() -> verifier.verify(null, "passport-1"))
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(401));
    }

    @Test
    void requiresAtLeastOneClaimName() {
        assertThatThrownBy(() -> new DatasetClaimVerifier(List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
