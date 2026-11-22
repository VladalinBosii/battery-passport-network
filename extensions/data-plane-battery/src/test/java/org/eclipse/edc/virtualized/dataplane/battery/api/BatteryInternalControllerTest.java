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
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.transaction.spi.NoopTransactionContext;
import org.eclipse.edc.virtualized.dataplane.battery.model.DataResource;
import org.eclipse.edc.virtualized.dataplane.battery.model.ResourceKind;
import org.eclipse.edc.virtualized.dataplane.battery.model.SohReading;
import org.eclipse.edc.virtualized.dataplane.battery.store.BatteryDataStore;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BatteryInternalControllerTest {

    private final BatteryDataStore store = mock();
    private final BatteryInternalController controller =
            new BatteryInternalController(store, new NoopTransactionContext(), "secret", mock(Monitor.class));

    private static int statusOf(Throwable t) {
        return ((WebApplicationException) t).getResponse().getStatus();
    }

    private static SohReading reading(long ts, double soh) {
        return new SohReading(null, ts, soh, 200, 10, 25, null);
    }

    @Test
    void rejectsMissingOrWrongApiKey() {
        assertThatThrownBy(() -> controller.authorize(null)).satisfies(t -> assertThat(statusOf(t)).isEqualTo(401));
        assertThatThrownBy(() -> controller.authorize("wrong")).satisfies(t -> assertThat(statusOf(t)).isEqualTo(401));
        assertThatCode(() -> controller.authorize("secret")).doesNotThrowAnyException();
    }

    @Test
    void apiKeyCheckIsDisabledWhenNotConfigured() {
        var open = new BatteryInternalController(store, new NoopTransactionContext(), " ", mock(Monitor.class));

        assertThatCode(() -> open.authorize(null)).doesNotThrowAnyException();
    }

    @Test
    void rejectsUnsafeIds() {
        assertThatThrownBy(() -> BatteryInternalController.validateId("../etc")).isInstanceOf(WebApplicationException.class);
        assertThatCode(() -> BatteryInternalController.validateId("passport-voltamotors-BAT-001")).doesNotThrowAnyException();
    }

    @Test
    void upsertMapsOwnerConflictTo409() {
        when(store.upsert(any(), any(), any(), any())).thenThrow(new IllegalStateException("belongs to another participant"));
        var request = new BatteryInternalController.UpsertRequest("other", ResourceKind.PASSPORT, Map.of());

        assertThatThrownBy(() -> controller.upsert("secret", "p1", request)).satisfies(t -> assertThat(statusOf(t)).isEqualTo(409));
    }

    @Test
    void ingestStoresValidBatch() {
        when(store.find("soh-1")).thenReturn(new DataResource("soh-1", "o", ResourceKind.SOH_STREAM, 1, "h", Map.of(), 0, 0));

        var response = controller.ingest("secret", "soh-1", List.of(reading(1L, 99), reading(2L, 98.9)));

        assertThat(response.getStatus()).isEqualTo(202);
        verify(store, times(2)).appendReading(any());
    }

    @Test
    void ingestRejectsWholeBatchWhenOneReadingIsInvalid() {
        assertThatThrownBy(() -> controller.ingest("secret", "soh-1", List.of(reading(1L, 99), reading(2L, 140))))
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(400));
        verify(store, never()).appendReading(any());
    }

    @Test
    void ingestRejectsNonStreamResources() {
        when(store.find("p1")).thenReturn(new DataResource("p1", "o", ResourceKind.PASSPORT, 1, "h", Map.of(), 0, 0));

        assertThatThrownBy(() -> controller.ingest("secret", "p1", List.of(reading(1L, 99))))
                .satisfies(t -> assertThat(statusOf(t)).isEqualTo(409));
    }

    @Test
    void corsOnlyAllowsConfiguredOrigins() {
        var filter = new CorsFilter(Set.of("http://ui.localhost"));

        assertThat(filter.isAllowed("http://ui.localhost")).isTrue();
        assertThat(filter.isAllowed("http://evil.example")).isFalse();
        assertThat(filter.isAllowed(null)).isFalse();
        assertThat(new CorsFilter(Set.of("*")).isAllowed("http://any")).isTrue();
    }

    @Test
    void readingLimitIsClamped() {
        assertThat(BatteryPublicDataController.clamp(0)).isEqualTo(1);
        assertThat(BatteryPublicDataController.clamp(10_000)).isEqualTo(BatteryPublicDataController.MAX_READINGS);
        assertThat(BatteryPublicDataController.clamp(50)).isEqualTo(50);
    }
}
