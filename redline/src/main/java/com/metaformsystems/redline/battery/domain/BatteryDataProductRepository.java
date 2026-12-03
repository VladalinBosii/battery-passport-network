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

package com.metaformsystems.redline.battery.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BatteryDataProductRepository extends JpaRepository<BatteryDataProduct, Long> {

    Optional<BatteryDataProduct> findByResourceId(String resourceId);

    List<BatteryDataProduct> findByParticipantIdOrderByIdDesc(Long participantId);

    List<BatteryDataProduct> findByParticipantIdAndKindOrderByIdDesc(Long participantId, ProductKind kind);

    /**
     * Ids of all products that consume at least one supplier declaration, for the background sync.
     */
    @Query("SELECT DISTINCT p.id FROM BatteryDataProduct p JOIN p.inputs i")
    List<Long> findIdsWithInputs();
}
