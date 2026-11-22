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

import java.util.ArrayList;
import java.util.List;

/**
 * One reading sent by a battery management system (or its telematics gateway).
 *
 * @param resourceId    the SOH_STREAM resource the reading belongs to
 * @param timestamp     measurement time, epoch millis
 * @param stateOfHealth capacity-based state of health in percent (0-100)
 * @param capacityAh    remaining capacity in Ah
 * @param cycleCount    full equivalent cycles so far
 * @param temperatureC  pack temperature in degrees Celsius
 * @param event         optional notable event (for example DEEP_DISCHARGE, OVER_TEMPERATURE), null if none
 */
public record SohReading(
        String resourceId,
        long timestamp,
        double stateOfHealth,
        double capacityAh,
        long cycleCount,
        double temperatureC,
        String event
) {

    /**
     * Validates a reading coming in through the ingestion API.
     *
     * @return a list of problems, empty if the reading is valid
     */
    public List<String> validate() {
        var problems = new ArrayList<String>();
        if (timestamp <= 0) {
            problems.add("timestamp must be a positive epoch-millis value");
        }
        if (Double.isNaN(stateOfHealth) || stateOfHealth < 0 || stateOfHealth > 100) {
            problems.add("stateOfHealth must be between 0 and 100");
        }
        if (Double.isNaN(capacityAh) || capacityAh < 0) {
            problems.add("capacityAh must not be negative");
        }
        if (cycleCount < 0) {
            problems.add("cycleCount must not be negative");
        }
        if (Double.isNaN(temperatureC) || temperatureC < -60 || temperatureC > 150) {
            problems.add("temperatureC must be between -60 and 150");
        }
        return problems;
    }

    public SohReading withResourceId(String id) {
        return new SohReading(id, timestamp, stateOfHealth, capacityAh, cycleCount, temperatureC, event);
    }
}
