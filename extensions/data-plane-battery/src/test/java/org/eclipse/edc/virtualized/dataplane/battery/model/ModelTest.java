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

package org.eclipse.edc.virtualized.dataplane.battery.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.edc.virtualized.dataplane.battery.store.ContentHasher;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ModelTest {

    @Test
    void publicViewOnlyExposesPublicSectionOfPassports() {
        var content = Map.<String, Object>of(
                "public", Map.of("batteryId", "BAT-1", "chemistry", "NMC811"),
                "legitimateInterest", Map.of("dismantling", "secret"));
        var passport = new DataResource("p1", "owner", ResourceKind.PASSPORT, 1, "h", content, 0, 0);
        var declaration = new DataResource("d1", "owner", ResourceKind.MATERIAL_DECLARATION, 1, "h", content, 0, 0);

        assertThat(passport.publicView()).containsOnlyKeys("batteryId", "chemistry");
        assertThat(declaration.publicView()).isEmpty();
    }

    @Test
    void publicViewIsEmptyWithoutPublicSection() {
        var passport = new DataResource("p1", "owner", ResourceKind.PASSPORT, 1, "h", Map.of("x", 1), 0, 0);

        assertThat(passport.publicView()).isEmpty();
    }

    @Test
    void validReadingHasNoProblems() {
        var reading = new SohReading(null, 1_700_000_000_000L, 91.5, 210.0, 420, 28.0, null);

        assertThat(reading.validate()).isEmpty();
        assertThat(reading.withResourceId("s1").resourceId()).isEqualTo("s1");
    }

    @Test
    void invalidReadingReportsEveryProblem() {
        var reading = new SohReading(null, 0, 120, -1, -5, 400, null);

        assertThat(reading.validate()).hasSize(5);
    }

    @Test
    void contentHashIgnoresKeyOrder() {
        var hasher = new ContentHasher(new ObjectMapper());
        var a = new LinkedHashMap<String, Object>();
        a.put("x", 1);
        a.put("y", Map.of("b", 2, "a", 1));
        var b = new LinkedHashMap<String, Object>();
        b.put("y", Map.of("a", 1, "b", 2));
        b.put("x", 1);

        assertThat(hasher.hash(a)).isEqualTo(hasher.hash(b)).hasSize(64);
        assertThat(hasher.hash(Map.of("x", 2))).isNotEqualTo(hasher.hash(a));
    }
}
