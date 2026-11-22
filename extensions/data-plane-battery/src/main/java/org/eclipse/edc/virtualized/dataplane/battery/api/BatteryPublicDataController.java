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

import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.edc.transaction.spi.TransactionContext;
import org.eclipse.edc.virtualized.dataplane.battery.store.BatteryDataStore;

import java.util.Map;

import static jakarta.ws.rs.core.Response.Status.NOT_FOUND;

/**
 * The consumer-facing data API. Requests must carry a Siglet token (validated by the JwtValidatorFilter registered on
 * the same context) that was issued for the requested data product.
 */
@Path("data")
@Produces(MediaType.APPLICATION_JSON)
public class BatteryPublicDataController {

    static final int MAX_READINGS = 2000;

    private final BatteryDataStore store;
    private final TransactionContext transactionContext;
    private final DatasetClaimVerifier verifier;

    public BatteryPublicDataController(BatteryDataStore store, TransactionContext transactionContext, DatasetClaimVerifier verifier) {
        this.store = store;
        this.transactionContext = transactionContext;
        this.verifier = verifier;
    }

    /**
     * Returns the data product. For a state-of-health stream, the latest reading and the readings newer than
     * {@code since} (epoch millis) are included.
     */
    @GET
    @Path("{id}")
    public Map<String, Object> get(@Context ContainerRequestContext requestContext,
                                   @PathParam("id") String id,
                                   @QueryParam("since") @DefaultValue("0") long since,
                                   @QueryParam("limit") @DefaultValue("500") int limit) {
        verifier.verify(requestContext, id);
        return transactionContext.execute(() -> {
            var resource = store.find(id);
            if (resource == null) {
                throw new WebApplicationException(NOT_FOUND);
            }
            return ResourceViews.consumerView(resource, store, since, clamp(limit));
        });
    }

    static int clamp(int limit) {
        if (limit <= 0) {
            return 1;
        }
        return Math.min(limit, MAX_READINGS);
    }
}
