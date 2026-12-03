package com.metaformsystems.redline.domain.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CredentialRolesTest {

    @Test
    void manufacturerAlsoGetsLegitimateInterest() {
        assertThat(TenantService.credentialRoles(List.of("manufacturer"))).containsExactly("manufacturer", "legitimate-interest");
    }

    @Test
    void otherRolesStayAsTheyAre() {
        assertThat(TenantService.credentialRoles(List.of("supplier"))).containsExactly("supplier");
    }
}
