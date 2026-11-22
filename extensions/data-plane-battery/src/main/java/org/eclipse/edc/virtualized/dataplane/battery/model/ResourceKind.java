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

/**
 * The kinds of battery data products served by the data plane.
 */
public enum ResourceKind {
    /**
     * A battery passport (Annex XIII). Holds a {@code public} section and a {@code legitimateInterest} section.
     */
    PASSPORT,
    /**
     * A live state-of-health series of one battery, fed by the BMS ingestion endpoint.
     */
    SOH_STREAM,
    /**
     * A supplier's material declaration: mass, carbon footprint, recycled content, substances.
     */
    MATERIAL_DECLARATION
}
