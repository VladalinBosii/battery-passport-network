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

package com.metaformsystems.redline.battery.edc;

import com.metaformsystems.redline.battery.config.BatteryProperties;
import com.metaformsystems.redline.domain.entity.Dataspace;
import com.metaformsystems.redline.domain.entity.DataspaceInfo;
import com.metaformsystems.redline.domain.repository.DataspaceRepository;
import com.metaformsystems.redline.domain.repository.ParticipantRepository;
import com.metaformsystems.redline.domain.entity.Participant;
import com.metaformsystems.redline.domain.service.CredentialScopeResolver;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ScopesAndPropertiesTest {

    private static Dataspace dataspace(long id, String membership) {
        var ds = new Dataspace();
        ds.setId(id);
        ds.setName("ds-" + id);
        ds.setProperties(Map.of("credentialType", membership, "legitimateInterestCredentialType", "BatteryLegitimateInterestCredential"));
        return ds;
    }

    private static DataspaceInfo info(long dataspaceId, String... roles) {
        var info = new DataspaceInfo();
        info.setDataspaceId(dataspaceId);
        info.setRoles(List.of(roles));
        return info;
    }

    @Test
    void legitimateInterestScopeOnlyWithTheRole() {
        var dataspaceRepository = mock(DataspaceRepository.class);
        var participantRepository = mock(ParticipantRepository.class);
        var participant = new Participant();
        participant.setId(1L);
        participant.setDataspaceInfos(Set.of(info(1, "manufacturer"), info(2, "legitimate-interest")));
        when(participantRepository.findById(1L)).thenReturn(Optional.of(participant));
        when(dataspaceRepository.findDataspacesByParticipantId(1L)).thenReturn(List.of(
                dataspace(1, "IndustrialBatteryMembershipCredential"), dataspace(2, "AutoBatteryMembershipCredential")));

        var scopes = new CredentialScopeResolver(dataspaceRepository, participantRepository).scopesFor(1L);

        assertThat(scopes).containsExactly(
                "org.eclipse.dspace.dcp.vc.type:AutoBatteryMembershipCredential:read",
                "org.eclipse.dspace.dcp.vc.type:BatteryLegitimateInterestCredential:read",
                "org.eclipse.dspace.dcp.vc.type:IndustrialBatteryMembershipCredential:read");
    }

    @Test
    void noLegitimateInterestScopeWithoutTheRole() {
        var dataspaceRepository = mock(DataspaceRepository.class);
        var participantRepository = mock(ParticipantRepository.class);
        var participant = new Participant();
        participant.setId(1L);
        participant.setDataspaceInfos(Set.of(info(1, "supplier")));
        when(participantRepository.findById(1L)).thenReturn(Optional.of(participant));
        when(dataspaceRepository.findDataspacesByParticipantId(1L)).thenReturn(List.of(dataspace(1, "IndustrialBatteryMembershipCredential")));

        assertThat(new CredentialScopeResolver(dataspaceRepository, participantRepository).scopesFor(1L))
                .containsExactly("org.eclipse.dspace.dcp.vc.type:IndustrialBatteryMembershipCredential:read");
    }

    @Test
    void datasetPropertiesHandleJsonLdVariants() {
        assertThat(DatasetProperties.get(Map.of("edc:endpointUrl", "a"), "endpointUrl")).isEqualTo("a");
        assertThat(DatasetProperties.get(Map.of("endpointUrl", "b"), "endpointUrl")).isEqualTo("b");
        assertThat(DatasetProperties.get(Map.of(DatasetProperties.EDC_NAMESPACE + "endpointUrl", "c"), "endpointUrl")).isEqualTo("c");
        assertThat(DatasetProperties.get(Map.of("properties", Map.of("edc:batteryId", "d")), "batteryId")).isEqualTo("d");
        assertThat(DatasetProperties.get(Map.of("edc:x", Map.of("@value", "e")), "x")).isEqualTo("e");
        assertThat(DatasetProperties.get(null, "x")).isNull();
        assertThat(DatasetProperties.get(Map.of(), "x")).isNull();
    }

    @Test
    void didTemplateKeepsPercentEncoding() {
        var properties = new BatteryProperties(null, null, null, null, null, null, null, null, null);

        assertThat(properties.didOf("renewcell")).isEqualTo("did:web:identityhub.edc-v.svc.cluster.local%3A7083:renewcell");
        assertThat(properties.didOf("did:web:other%3A1:x")).isEqualTo("did:web:other%3A1:x");
        assertThat(properties.minStateOfHealth()).isEqualTo(70.0);
        assertThat(properties.syncEnabled()).isTrue();
    }
}
