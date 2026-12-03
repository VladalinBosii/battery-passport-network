/*
 *  Copyright (c) 2026 Metaform Systems, Inc.
 *
 *  This program and the accompanying materials are made available under the
 *  terms of the Apache License, Version 2.0 which is available at
 *  https://www.apache.org/licenses/LICENSE-2.0
 *
 *  SPDX-License-Identifier: Apache-2.0
 */

package org.eclipse.edc.virtualized.dataplane.battery.api;

import org.eclipse.edc.transaction.spi.NoopTransactionContext;
import org.eclipse.edc.virtualized.dataplane.battery.model.DataResource;
import org.eclipse.edc.virtualized.dataplane.battery.model.ResourceKind;
import org.eclipse.edc.virtualized.dataplane.battery.store.BatteryDataStore;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PassportPublicControllerTest {

    private final BatteryDataStore store = mock();
    private final PassportPublicController controller = new PassportPublicController(store, new NoopTransactionContext());

    private static DataResource passport(String id, String batteryId) {
        var content = Map.<String, Object>of(
                "public", Map.of("batteryId", batteryId, "batteryModel", "GridStack", "category", "INDUSTRIAL", "status", "ORIGINAL",
                        "identification", Map.of("manufacturer", Map.of("name", "Cellara Energy"), "manufacturingPlace", "Antwerp, BE"),
                        "technical", Map.of("chemistry", "LFP")),
                "detailedComposition", List.of(Map.of("material", "lithium")));
        return new DataResource(id, "cellara", ResourceKind.PASSPORT, 1, "h", content, 1L, 2L);
    }

    @Test
    void registerListsOnlyThePublicIdentificationSortedByBatteryId() {
        when(store.list(null, ResourceKind.PASSPORT)).thenReturn(List.of(passport("p-2", "Z-2"), passport("p-1", "A-1")));

        var register = controller.publicRegister();

        assertThat(register).extracting(m -> m.get("id")).containsExactly("p-1", "p-2");
        assertThat(register.get(0))
                .containsEntry("batteryId", "A-1")
                .containsEntry("chemistry", "LFP")
                .containsEntry("manufacturingPlace", "Antwerp, BE")
                .doesNotContainKey("detailedComposition");
    }
}
