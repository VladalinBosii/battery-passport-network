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

package org.eclipse.edc.virtualized.dataplane.battery;

import org.eclipse.edc.api.authentication.filter.JwtValidatorFilter;
import org.eclipse.edc.keys.resolver.JwksPublicKeyResolver;
import org.eclipse.edc.keys.spi.KeyParserRegistry;
import org.eclipse.edc.runtime.metamodel.annotation.Configuration;
import org.eclipse.edc.runtime.metamodel.annotation.Extension;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.runtime.metamodel.annotation.Settings;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.token.rules.ExpirationIssuedAtValidationRule;
import org.eclipse.edc.token.rules.IssuerEqualsValidationRule;
import org.eclipse.edc.token.rules.NotBeforeValidationRule;
import org.eclipse.edc.token.spi.TokenValidationRule;
import org.eclipse.edc.token.spi.TokenValidationService;
import org.eclipse.edc.transaction.spi.TransactionContext;
import org.eclipse.edc.virtualized.dataplane.battery.api.BatteryInternalController;
import org.eclipse.edc.virtualized.dataplane.battery.api.BatteryPublicDataController;
import org.eclipse.edc.virtualized.dataplane.battery.api.CorsFilter;
import org.eclipse.edc.virtualized.dataplane.battery.api.DatasetClaimVerifier;
import org.eclipse.edc.virtualized.dataplane.battery.api.PassportPublicController;
import org.eclipse.edc.virtualized.dataplane.battery.store.BatteryDataStore;
import org.eclipse.edc.web.spi.WebService;
import org.eclipse.edc.web.spi.configuration.PortMapping;
import org.eclipse.edc.web.spi.configuration.PortMappingRegistry;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.eclipse.edc.virtualized.dataplane.battery.BatteryDataExtension.NAME;

/**
 * Serves battery passports, material declarations and live state-of-health data through the shared data plane.
 * <ul>
 *     <li>{@code battery} context: consumer data API, Siglet token required and bound to the requested asset</li>
 *     <li>{@code passport} context: unauthenticated public passport part behind the QR code</li>
 *     <li>{@code control} context: internal API for the operator backend and BMS ingestion</li>
 * </ul>
 */
@Extension(NAME)
public class BatteryDataExtension implements ServiceExtension {
    public static final String NAME = "Battery Passport Data Extension";
    public static final String DATA_CONTEXT = "battery";
    public static final String PASSPORT_CONTEXT = "passport";
    private static final String CONTROL_CONTEXT = "control";
    private static final int DEFAULT_DATA_PORT = 8188;
    private static final String DEFAULT_DATA_PATH = "/api/battery";
    private static final int DEFAULT_PASSPORT_PORT = 8189;
    private static final String DEFAULT_PASSPORT_PATH = "/api/passport";
    private static final long FIVE_MINUTES = 1000 * 60 * 5;

    @Configuration
    private DataApiConfiguration dataApiConfiguration;

    @Configuration
    private PassportApiConfiguration passportApiConfiguration;

    @Configuration
    private BatteryConfiguration batteryConfiguration;

    @Configuration
    private SigletConfig sigletConfig;

    @Inject
    private PortMappingRegistry portMappingRegistry;

    @Inject
    private WebService webService;

    @Inject
    private BatteryDataStore store;

    @Inject
    private TransactionContext transactionContext;

    @Inject
    private TokenValidationService tokenValidationService;

    @Inject
    private KeyParserRegistry keyParserRegistry;

    @Inject
    private Clock clock;

    @Override
    public void initialize(ServiceExtensionContext context) {
        var monitor = context.getMonitor().withPrefix("BatteryData");

        portMappingRegistry.register(new PortMapping(DATA_CONTEXT, dataApiConfiguration.port(), dataApiConfiguration.path()));
        portMappingRegistry.register(new PortMapping(PASSPORT_CONTEXT, passportApiConfiguration.port(), passportApiConfiguration.path()));

        // consumer data API: token validation + per-asset authorization
        var verifier = new DatasetClaimVerifier(splitToList(batteryConfiguration.datasetClaims()));
        webService.registerResource(DATA_CONTEXT, new BatteryPublicDataController(store, transactionContext, verifier));
        var resolver = JwksPublicKeyResolver.create(keyParserRegistry, sigletConfig.jwksUrl(), monitor, sigletConfig.cacheValidityInMillis());
        webService.registerResource(DATA_CONTEXT, new JwtValidatorFilter(tokenValidationService, resolver, tokenRules()));

        // public passport part (QR code)
        webService.registerResource(PASSPORT_CONTEXT, new PassportPublicController(store, transactionContext));
        webService.registerResource(PASSPORT_CONTEXT, new CorsFilter(splitToSet(batteryConfiguration.corsOrigins())));

        // internal API
        var apiKey = batteryConfiguration.internalApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            monitor.warning("edc.battery.internal.apikey is not set: the internal battery API accepts unauthenticated calls. Only acceptable for local development.");
        }
        webService.registerResource(CONTROL_CONTEXT, new BatteryInternalController(store, transactionContext, apiKey, monitor));
    }

    private List<TokenValidationRule> tokenRules() {
        return List.of(
                new IssuerEqualsValidationRule(sigletConfig.expectedIssuer()),
                new NotBeforeValidationRule(clock, 0, true),
                new ExpirationIssuedAtValidationRule(clock, 0, false)
        );
    }

    private static List<String> splitToList(String value) {
        return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static Set<String> splitToSet(String value) {
        return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }

    @Settings
    record DataApiConfiguration(
            @Setting(key = "web.http." + DATA_CONTEXT + ".port", description = "Port of the battery data API", defaultValue = DEFAULT_DATA_PORT + "")
            int port,
            @Setting(key = "web.http." + DATA_CONTEXT + ".path", description = "Path of the battery data API", defaultValue = DEFAULT_DATA_PATH)
            String path
    ) {
    }

    @Settings
    record PassportApiConfiguration(
            @Setting(key = "web.http." + PASSPORT_CONTEXT + ".port", description = "Port of the public passport API", defaultValue = DEFAULT_PASSPORT_PORT + "")
            int port,
            @Setting(key = "web.http." + PASSPORT_CONTEXT + ".path", description = "Path of the public passport API", defaultValue = DEFAULT_PASSPORT_PATH)
            String path
    ) {
    }

    @Settings
    record BatteryConfiguration(
            @Setting(key = "edc.battery.internal.apikey", description = "API key required on the internal battery API (X-Api-Key header)", required = false)
            String internalApiKey,
            @Setting(key = "edc.battery.cors.origins", description = "Comma-separated origins allowed to read the public passport API", defaultValue = "http://ui.localhost")
            String corsOrigins,
            @Setting(key = "edc.battery.dataset.claims", description = "Comma-separated token claim names that carry the asset id", defaultValue = "datasetId,dataset_id")
            String datasetClaims
    ) {
    }

    @Settings
    record SigletConfig(
            @Setting(key = "edc.iam.siglet.issuer", description = "Issuer of the Siglet server", required = false)
            String expectedIssuer,
            @Setting(key = "edc.iam.siglet.jwks.url", description = "Absolute URL where the JWKS of the Siglet server is hosted")
            String jwksUrl,
            @Setting(key = "edc.iam.siglet.jwks.cache.validity", description = "Time (in ms) that cached JWKS are cached", defaultValue = "" + FIVE_MINUTES)
            long cacheValidityInMillis
    ) {
    }
}
