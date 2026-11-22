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

package org.eclipse.edc.virtualized.dataplane.battery.store.sql;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.edc.spi.EdcException;
import org.eclipse.edc.sql.QueryExecutor;
import org.eclipse.edc.sql.store.AbstractSqlStore;
import org.eclipse.edc.transaction.datasource.spi.DataSourceRegistry;
import org.eclipse.edc.transaction.spi.TransactionContext;
import org.eclipse.edc.virtualized.dataplane.battery.model.DataResource;
import org.eclipse.edc.virtualized.dataplane.battery.model.ResourceKind;
import org.eclipse.edc.virtualized.dataplane.battery.model.SohReading;
import org.eclipse.edc.virtualized.dataplane.battery.store.BatteryDataStore;
import org.eclipse.edc.virtualized.dataplane.battery.store.ContentHasher;
import org.jetbrains.annotations.Nullable;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * PostgreSQL implementation of {@link BatteryDataStore}. Schema: {@code battery-schema.sql}.
 */
public class SqlBatteryDataStore extends AbstractSqlStore implements BatteryDataStore {

    private static final String RESOURCE_TABLE = "battery_resource";
    private static final String READING_TABLE = "battery_soh_reading";
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;
    private final ContentHasher hasher;
    private final Clock clock;

    public SqlBatteryDataStore(DataSourceRegistry dataSourceRegistry, String dataSourceName,
                               TransactionContext transactionContext, ObjectMapper objectMapper,
                               QueryExecutor queryExecutor, Clock clock) {
        super(dataSourceRegistry, dataSourceName, transactionContext, objectMapper, queryExecutor);
        this.objectMapper = objectMapper;
        this.hasher = new ContentHasher(objectMapper);
        this.clock = clock;
    }

    @Override
    public DataResource upsert(String id, String owner, ResourceKind kind, Map<String, Object> content) {
        return transactionContext.execute(() -> {
            try (var connection = getConnection()) {
                var now = clock.millis();
                var hash = hasher.hash(content);
                var json = toJson(content);
                var existing = queryExecutor.query(connection, false, this::mapResource,
                        "SELECT * FROM %s WHERE id = ? FOR UPDATE".formatted(RESOURCE_TABLE), id).findFirst().orElse(null);

                if (existing == null) {
                    queryExecutor.execute(connection, """
                                    INSERT INTO %s (id, owner, kind, version, content_hash, content, created_at, updated_at)
                                    VALUES (?, ?, ?, 1, ?, ?::jsonb, ?, ?)
                                    """.formatted(RESOURCE_TABLE),
                            id, owner, kind.name(), hash, json, now, now);
                    return new DataResource(id, owner, kind, 1, hash, content, now, now);
                }

                if (!existing.owner().equals(owner)) {
                    throw new IllegalStateException("Resource %s belongs to another participant".formatted(id));
                }
                if (existing.kind() != kind) {
                    throw new IllegalStateException("Resource %s is a %s, not a %s".formatted(id, existing.kind(), kind));
                }
                if (existing.contentHash().equals(hash)) {
                    return existing; // unchanged: keep version, nothing to write
                }

                var nextVersion = existing.version() + 1;
                queryExecutor.execute(connection, """
                                UPDATE %s SET version = ?, content_hash = ?, content = ?::jsonb, updated_at = ?
                                WHERE id = ?
                                """.formatted(RESOURCE_TABLE),
                        nextVersion, hash, json, now, id);
                return new DataResource(id, owner, kind, nextVersion, hash, content, existing.createdAt(), now);
            } catch (SQLException e) {
                throw new EdcException(e);
            }
        });
    }

    @Override
    public @Nullable DataResource find(String id) {
        return transactionContext.execute(() -> {
            try (var connection = getConnection()) {
                return queryExecutor.query(connection, false, this::mapResource,
                        "SELECT * FROM %s WHERE id = ?".formatted(RESOURCE_TABLE), id).findFirst().orElse(null);
            } catch (SQLException e) {
                throw new EdcException(e);
            }
        });
    }

    @Override
    public List<DataResource> list(@Nullable String owner, @Nullable ResourceKind kind) {
        return transactionContext.execute(() -> {
            try (var connection = getConnection()) {
                var sql = new StringBuilder("SELECT * FROM %s WHERE 1 = 1".formatted(RESOURCE_TABLE));
                var params = new ArrayList<Object>();
                if (owner != null) {
                    sql.append(" AND owner = ?");
                    params.add(owner);
                }
                if (kind != null) {
                    sql.append(" AND kind = ?");
                    params.add(kind.name());
                }
                sql.append(" ORDER BY updated_at DESC");
                return queryExecutor.query(connection, false, this::mapResource, sql.toString(), params.toArray()).toList();
            } catch (SQLException e) {
                throw new EdcException(e);
            }
        });
    }

    @Override
    public boolean delete(String id) {
        return transactionContext.execute(() -> {
            try (var connection = getConnection()) {
                queryExecutor.execute(connection, "DELETE FROM %s WHERE resource_id = ?".formatted(READING_TABLE), id);
                return queryExecutor.execute(connection, "DELETE FROM %s WHERE id = ?".formatted(RESOURCE_TABLE), id) > 0;
            } catch (SQLException e) {
                throw new EdcException(e);
            }
        });
    }

    @Override
    public void appendReading(SohReading reading) {
        transactionContext.execute(() -> {
            try (var connection = getConnection()) {
                queryExecutor.execute(connection, """
                                INSERT INTO %s (resource_id, ts, state_of_health, capacity_ah, cycle_count, temperature_c, event)
                                VALUES (?, ?, ?, ?, ?, ?, ?)
                                ON CONFLICT (resource_id, ts) DO NOTHING
                                """.formatted(READING_TABLE),
                        reading.resourceId(), reading.timestamp(), reading.stateOfHealth(), reading.capacityAh(),
                        reading.cycleCount(), reading.temperatureC(), reading.event());
            } catch (SQLException e) {
                throw new EdcException(e);
            }
        });
    }

    @Override
    public List<SohReading> readings(String resourceId, long sinceMillis, int limit) {
        return transactionContext.execute(() -> {
            try (var connection = getConnection()) {
                // newest first with a limit, then reversed so callers get chronological order
                var newestFirst = queryExecutor.query(connection, false, this::mapReading, """
                                SELECT * FROM %s WHERE resource_id = ? AND ts > ? ORDER BY ts DESC LIMIT ?
                                """.formatted(READING_TABLE),
                        resourceId, sinceMillis, limit).toList();
                var result = new ArrayList<>(newestFirst);
                Collections.reverse(result);
                return result;
            } catch (SQLException e) {
                throw new EdcException(e);
            }
        });
    }

    @Override
    public @Nullable SohReading latestReading(String resourceId) {
        return transactionContext.execute(() -> {
            try (var connection = getConnection()) {
                return queryExecutor.query(connection, false, this::mapReading,
                        "SELECT * FROM %s WHERE resource_id = ? ORDER BY ts DESC LIMIT 1".formatted(READING_TABLE),
                        resourceId).findFirst().orElse(null);
            } catch (SQLException e) {
                throw new EdcException(e);
            }
        });
    }

    private DataResource mapResource(ResultSet rs) throws SQLException {
        return new DataResource(
                rs.getString("id"),
                rs.getString("owner"),
                ResourceKind.valueOf(rs.getString("kind")),
                rs.getLong("version"),
                rs.getString("content_hash"),
                fromJson(rs.getString("content")),
                rs.getLong("created_at"),
                rs.getLong("updated_at"));
    }

    private SohReading mapReading(ResultSet rs) throws SQLException {
        return new SohReading(
                rs.getString("resource_id"),
                rs.getLong("ts"),
                rs.getDouble("state_of_health"),
                rs.getDouble("capacity_ah"),
                rs.getLong("cycle_count"),
                rs.getDouble("temperature_c"),
                rs.getString("event"));
    }

    private String toJson(Map<String, Object> content) {
        try {
            return objectMapper.writeValueAsString(content == null ? Map.of() : content);
        } catch (JsonProcessingException e) {
            throw new EdcException(e);
        }
    }

    private Map<String, Object> fromJson(String json) {
        try {
            return json == null ? Map.of() : objectMapper.readValue(json, MAP_TYPE);
        } catch (JsonProcessingException e) {
            throw new EdcException(e);
        }
    }
}
