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

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.transaction.spi.TransactionContext;
import org.eclipse.edc.virtualized.dataplane.battery.model.ResourceKind;
import org.eclipse.edc.virtualized.dataplane.battery.model.SohReading;
import org.eclipse.edc.virtualized.dataplane.battery.store.BatteryDataStore;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static jakarta.ws.rs.core.Response.Status.BAD_REQUEST;
import static jakarta.ws.rs.core.Response.Status.CONFLICT;
import static jakarta.ws.rs.core.Response.Status.NOT_FOUND;
import static jakarta.ws.rs.core.Response.Status.UNAUTHORIZED;

/**
 * Internal API on the data plane's control context (cluster-internal only, never routed through the gateway).
 * Used by the economic operator's backend (Redline) to publish data products and by BMS gateways to ingest readings.
 * When an API key is configured, every call must send it in the {@code X-Api-Key} header.
 */
@Path("battery")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class BatteryInternalController {

    static final String API_KEY_HEADER = "X-Api-Key";
    static final int MAX_BATCH = 500;
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    private final BatteryDataStore store;
    private final TransactionContext transactionContext;
    private final String apiKey;
    private final Monitor monitor;

    /**
     * @param apiKey expected API key, or null/blank to disable the check (local development only)
     */
    public BatteryInternalController(BatteryDataStore store, TransactionContext transactionContext, String apiKey, Monitor monitor) {
        this.store = store;
        this.transactionContext = transactionContext;
        this.apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey;
        this.monitor = monitor;
    }

    @PUT
    @Path("resources/{id}")
    public Map<String, Object> upsert(@HeaderParam(API_KEY_HEADER) String key, @PathParam("id") String id, UpsertRequest request) {
        authorize(key);
        validateId(id);
        if (request == null || isBlank(request.owner()) || request.kind() == null || request.content() == null) {
            throw badRequest("owner, kind and content are required");
        }
        return transactionContext.execute(() -> {
            try {
                var stored = store.upsert(id, request.owner(), request.kind(), request.content());
                return ResourceViews.metadata(stored);
            } catch (IllegalStateException e) {
                throw new WebApplicationException(e.getMessage(), CONFLICT);
            }
        });
    }

    @GET
    @Path("resources/{id}")
    public Map<String, Object> get(@HeaderParam(API_KEY_HEADER) String key, @PathParam("id") String id) {
        authorize(key);
        return transactionContext.execute(() -> {
            var resource = store.find(id);
            if (resource == null) {
                throw new WebApplicationException(NOT_FOUND);
            }
            return ResourceViews.fullView(resource);
        });
    }

    @GET
    @Path("resources")
    public List<Map<String, Object>> list(@HeaderParam(API_KEY_HEADER) String key,
                                          @QueryParam("owner") String owner,
                                          @QueryParam("kind") String kind) {
        authorize(key);
        var parsedKind = parseKind(kind);
        return transactionContext.execute(() -> store.list(blankToNull(owner), parsedKind).stream()
                .map(ResourceViews::fullView)
                .toList());
    }

    @DELETE
    @Path("resources/{id}")
    public Response delete(@HeaderParam(API_KEY_HEADER) String key, @PathParam("id") String id) {
        authorize(key);
        var deleted = transactionContext.execute(() -> store.delete(id));
        return deleted ? Response.noContent().build() : Response.status(NOT_FOUND).build();
    }

    /**
     * Ingestion endpoint for BMS gateways. Accepts one batch of readings; invalid readings reject the whole batch so
     * the sender can fix and retry it. Readings with a timestamp that already exists are ignored (idempotent retries).
     */
    @POST
    @Path("resources/{id}/readings")
    public Response ingest(@HeaderParam(API_KEY_HEADER) String key, @PathParam("id") String id, List<SohReading> readings) {
        authorize(key);
        if (readings == null || readings.isEmpty()) {
            throw badRequest("at least one reading is required");
        }
        if (readings.size() > MAX_BATCH) {
            throw badRequest("at most %d readings per batch".formatted(MAX_BATCH));
        }
        var problems = new ArrayList<String>();
        for (int i = 0; i < readings.size(); i++) {
            for (var problem : readings.get(i).validate()) {
                problems.add("reading[%d]: %s".formatted(i, problem));
            }
        }
        if (!problems.isEmpty()) {
            throw badRequest(String.join("; ", problems));
        }
        transactionContext.execute(() -> {
            var resource = store.find(id);
            if (resource == null) {
                throw new WebApplicationException(NOT_FOUND);
            }
            if (resource.kind() != ResourceKind.SOH_STREAM) {
                throw new WebApplicationException("resource %s is not a SOH_STREAM".formatted(id), CONFLICT);
            }
            readings.forEach(r -> store.appendReading(r.withResourceId(id)));
        });
        return Response.accepted(Map.of("accepted", readings.size())).build();
    }

    @GET
    @Path("resources/{id}/readings")
    public List<Map<String, Object>> readings(@HeaderParam(API_KEY_HEADER) String key,
                                              @PathParam("id") String id,
                                              @QueryParam("since") @DefaultValue("0") long since,
                                              @QueryParam("limit") @DefaultValue("500") int limit) {
        authorize(key);
        return transactionContext.execute(() -> ResourceViews.toMaps(store.readings(id, since, BatteryPublicDataController.clamp(limit))));
    }

    void authorize(String presentedKey) {
        if (apiKey == null) {
            return;
        }
        if (presentedKey == null || !MessageDigest.isEqual(apiKey.getBytes(StandardCharsets.UTF_8), presentedKey.getBytes(StandardCharsets.UTF_8))) {
            monitor.warning("Rejected battery internal API call with missing or wrong API key");
            throw new WebApplicationException(UNAUTHORIZED);
        }
    }

    static void validateId(String id) {
        if (id == null || !ID_PATTERN.matcher(id).matches()) {
            throw badRequest("id must match " + ID_PATTERN.pattern());
        }
    }

    private static ResourceKind parseKind(String kind) {
        if (isBlank(kind)) {
            return null;
        }
        try {
            return ResourceKind.valueOf(kind.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw badRequest("unknown kind " + kind);
        }
    }

    private static WebApplicationException badRequest(String message) {
        return new WebApplicationException(Response.status(BAD_REQUEST)
                .type(MediaType.APPLICATION_JSON)
                .entity(Map.of("error", message))
                .build());
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

    /**
     * Body of a PUT request.
     */
    public record UpsertRequest(String owner, ResourceKind kind, Map<String, Object> content) {
    }
}
