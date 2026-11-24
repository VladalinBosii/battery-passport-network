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

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.edc.transaction.spi.TransactionContext;
import org.eclipse.edc.virtualized.dataplane.battery.model.ResourceKind;
import org.eclipse.edc.virtualized.dataplane.battery.store.BatteryDataStore;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static jakarta.ws.rs.core.Response.Status.NOT_FOUND;

/**
 * Unauthenticated endpoint behind the QR code. Returns only the public section of a passport (Annex XIII point 1);
 * restricted data is only available through an EDC contract on the battery data API.
 */
@Path("passports")
@Produces(MediaType.APPLICATION_JSON)
public class PassportPublicController {

    private final BatteryDataStore store;
    private final TransactionContext transactionContext;

    public PassportPublicController(BatteryDataStore store, TransactionContext transactionContext) {
        this.store = store;
        this.transactionContext = transactionContext;
    }

    /**
     * Public register of all battery passports on this data plane: the identifying part of Annex XIII point 1 that is
     * printed on the battery anyway (QR code). Restricted parts are never included.
     */
    @GET
    public List<Map<String, Object>> publicRegister() {
        return transactionContext.execute(() -> store.list(null, ResourceKind.PASSPORT).stream()
                .map(ResourceViews::publicSummary)
                .sorted(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.getOrDefault("batteryId", ""))))
                .toList());
    }

    @GET
    @Path("{id}/public")
    public Map<String, Object> publicPassport(@PathParam("id") String id) {
        return transactionContext.execute(() -> {
            var resource = store.find(id);
            if (resource == null || resource.kind() != ResourceKind.PASSPORT) {
                throw new WebApplicationException(NOT_FOUND);
            }
            return ResourceViews.publicPassportView(resource);
        });
    }
}
