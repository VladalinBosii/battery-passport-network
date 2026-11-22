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

package com.metaformsystems.redline.domain.service;

import com.metaformsystems.redline.domain.entity.Dataspace;
import com.metaformsystems.redline.domain.entity.DataspaceInfo;
import com.metaformsystems.redline.domain.exception.ObjectNotFoundException;
import com.metaformsystems.redline.domain.repository.DataspaceRepository;
import com.metaformsystems.redline.domain.repository.ParticipantRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.metaformsystems.redline.domain.service.Constants.DCP_SCOPE_TEMPLATE;

/**
 * Works out which credentials a participant presents when it talks to another connector (catalog, negotiation).
 * <p>
 * Every dataspace contributes its membership credential. A dataspace that defines a
 * {@code legitimateInterestCredentialType} also contributes that credential, but only for participants that were
 * onboarded with the {@value #LEGITIMATE_INTEREST_ROLE} role there; requesting a credential the participant does not
 * hold would make the presentation fail.
 */
@Component
public class CredentialScopeResolver {

    public static final String LEGITIMATE_INTEREST_ROLE = "legitimate-interest";
    public static final String CREDENTIAL_TYPE_PROPERTY = "credentialType";
    public static final String LEGITIMATE_INTEREST_PROPERTY = "legitimateInterestCredentialType";

    private final DataspaceRepository dataspaceRepository;
    private final ParticipantRepository participantRepository;

    public CredentialScopeResolver(DataspaceRepository dataspaceRepository, ParticipantRepository participantRepository) {
        this.dataspaceRepository = dataspaceRepository;
        this.participantRepository = participantRepository;
    }

    /**
     * @return the DCP scopes, sorted and without duplicates
     */
    @Transactional(readOnly = true)
    public List<String> scopesFor(Long participantId) {
        var participant = participantRepository.findById(participantId)
                .orElseThrow(() -> new ObjectNotFoundException("Participant not found with id: " + participantId));
        var dataspaces = dataspaceRepository.findDataspacesByParticipantId(participantId).stream()
                .collect(Collectors.toMap(Dataspace::getId, Function.identity(), (a, b) -> a));
        return scopesFor(participant.getDataspaceInfos().stream().toList(), dataspaces);
    }

    static List<String> scopesFor(List<DataspaceInfo> infos, Map<Long, Dataspace> dataspaces) {
        var credentialTypes = new TreeSet<String>();
        for (var info : infos) {
            var dataspace = dataspaces.get(info.getDataspaceId());
            if (dataspace == null || dataspace.getProperties() == null) {
                continue;
            }
            var membership = dataspace.getProperties().get(CREDENTIAL_TYPE_PROPERTY);
            if (membership instanceof String s && StringUtils.hasText(s)) {
                credentialTypes.add(s);
            }
            var legitimateInterest = dataspace.getProperties().get(LEGITIMATE_INTEREST_PROPERTY);
            var roles = info.getRoles() == null ? List.<String>of() : info.getRoles();
            if (legitimateInterest instanceof String s && StringUtils.hasText(s) && roles.contains(LEGITIMATE_INTEREST_ROLE)) {
                credentialTypes.add(s);
            }
        }
        return credentialTypes.stream().filter(Objects::nonNull).map(DCP_SCOPE_TEMPLATE::formatted).toList();
    }
}
