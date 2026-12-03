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

package org.eclipse.edc.virtualized.dataplane.battery.store;

import org.eclipse.edc.virtualized.dataplane.battery.model.DataResource;
import org.eclipse.edc.virtualized.dataplane.battery.model.ResourceKind;
import org.eclipse.edc.virtualized.dataplane.battery.model.SohReading;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * Persistence for battery data products and state-of-health readings.
 */
public interface BatteryDataStore {

    /**
     * Creates the resource or replaces its content. The version is only incremented when the content actually changed,
     * so repeated writes of the same content are idempotent.
     *
     * @return the stored resource
     * @throws IllegalStateException if the resource exists and belongs to another owner, or has another kind
     */
    DataResource upsert(String id, String owner, ResourceKind kind, Map<String, Object> content);

    @Nullable
    DataResource find(String id);

    List<DataResource> list(@Nullable String owner, @Nullable ResourceKind kind);

    boolean delete(String id);

    void appendReading(SohReading reading);

    /**
     * Readings newer than {@code sinceMillis}, oldest first, at most {@code limit} entries (the most recent ones).
     */
    List<SohReading> readings(String resourceId, long sinceMillis, int limit);

    @Nullable
    SohReading latestReading(String resourceId);
}
