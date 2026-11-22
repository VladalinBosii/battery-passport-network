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

import java.util.List;

import static jakarta.ws.rs.core.Response.Status.FORBIDDEN;
import static jakarta.ws.rs.core.Response.Status.UNAUTHORIZED;
import static org.eclipse.edc.api.authentication.filter.Constants.REQUEST_PROPERTY_CLAIMS;

/**
 * Checks that the Siglet token presented by the consumer was issued for exactly the requested data product.
 * The token is validated (signature, issuer, expiry) by the JwtValidatorFilter before this runs; this class adds the
 * authorization part: a token for asset A must not open asset B.
 */
public class DatasetClaimVerifier {

    private final List<String> datasetClaimNames;

    /**
     * @param datasetClaimNames claim names that may carry the dataset (asset) id, checked in order
     */
    public DatasetClaimVerifier(List<String> datasetClaimNames) {
        if (datasetClaimNames == null || datasetClaimNames.isEmpty()) {
            throw new IllegalArgumentException("At least one dataset claim name is required");
        }
        this.datasetClaimNames = List.copyOf(datasetClaimNames);
    }

    /**
     * @return the validated claim token
     * @throws WebApplicationException 401 if no validated token is present, 403 if it was issued for another dataset
     */
    public ClaimToken verify(ContainerRequestContext requestContext, String requestedResourceId) {
        if (requestContext == null) {
            throw new WebApplicationException(UNAUTHORIZED);
        }
        var claims = requestContext.getProperty(REQUEST_PROPERTY_CLAIMS);
        if (!(claims instanceof ClaimToken claimToken)) {
            throw new WebApplicationException(UNAUTHORIZED);
        }
        var tokenDataset = datasetOf(claimToken);
        if (tokenDataset == null || !tokenDataset.equals(requestedResourceId)) {
            throw new WebApplicationException(FORBIDDEN);
        }
        return claimToken;
    }

    String datasetOf(ClaimToken token) {
        for (var name : datasetClaimNames) {
            var value = token.getClaim(name);
            if (value instanceof String s && !s.isBlank()) {
                return s;
            }
        }
        return null;
    }
}
