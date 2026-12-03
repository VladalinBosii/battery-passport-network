/*
 *  Copyright (c) 2026 Metaform Systems, Inc.
 *
 *  This program and the accompanying materials are made available under the
 *  terms of the Apache License, Version 2.0 which is available at
 *  https://www.apache.org/licenses/LICENSE-2.0
 *
 *  SPDX-License-Identifier: Apache-2.0
 */

package com.metaformsystems.redline.battery.edc;

/**
 * The participant has not been granted access to a partner's data product yet (no finalized contract agreement).
 */
public class NoAccessException extends AcquisitionException {

    public NoAccessException(String message) {
        super(message);
    }
}
