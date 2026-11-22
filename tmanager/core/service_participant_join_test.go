//  Copyright (c) 2026 Metaform Systems, Inc
//
//  This program and the accompanying materials are made available under the
//  terms of the Apache License, Version 2.0 which is available at
//  https://www.apache.org/licenses/LICENSE-2.0
//
//  SPDX-License-Identifier: Apache-2.0
//
//  Contributors:
//       Metaform Systems, Inc. - initial API and implementation
//

package core

import (
	"context"
	"testing"

	"github.com/eclipse-cfm/cfm/common/model"
	"github.com/eclipse-cfm/cfm/tmanager/api"
	"github.com/stretchr/testify/assert"
	"github.com/stretchr/testify/mock"
	"github.com/stretchr/testify/require"
)

const (
	joinTestTenant      = "tenant-1"
	joinTestProfileID   = "participant-1"
	joinTestDataspaceID = "battery-auto"
)

var (
	membershipSpec = model.CredentialSpec{
		Id:     "auto-battery-membership-credential-def",
		Type:   "AutoBatteryMembershipCredential",
		Issuer: "did:web:issuer",
		Format: "VC2_0_JOSE",
	}
	legitimateInterestSpec = model.CredentialSpec{
		Id:              "battery-legitimate-interest-credential-def",
		Type:            "BatteryLegitimateInterestCredential",
		Issuer:          "did:web:issuer",
		Format:          "VC2_0_JOSE",
		ParticipantRole: "legitimate-interest",
	}
)

func setupJoinTest(t *testing.T) (*participantService, *mockProvisionClient) {
	t.Helper()
	ctx := context.Background()
	service := newTestParticipantService()
	client := new(mockProvisionClient)
	service.provisionClient = client

	dataspace := newTestDataspaceProfile(joinTestDataspaceID)
	dataspace.DataspaceSpec = api.DataspaceSpec{
		CredentialSpecs: []model.CredentialSpec{membershipSpec, legitimateInterestSpec},
	}
	_, err := service.dataspaceStore.Create(ctx, dataspace)
	require.NoError(t, err)

	profile := &api.ParticipantProfile{
		Entity:              api.Entity{ID: joinTestProfileID, Version: 1},
		Identifier:          "renewcell",
		TenantID:            joinTestTenant,
		DataspaceProfileIDs: []string{"battery-industrial"},
		ParticipantRoles:    map[string][]string{"battery-industrial": {"manufacturer"}},
		Properties: map[string]any{
			model.VPAStateData: map[string]any{"participantContextId": "renewcell-ctx"},
		},
	}
	_, err = service.participantStore.Create(ctx, profile)
	require.NoError(t, err)
	return service, client
}

func credentialsOf(manifest model.OrchestrationManifest) []model.CredentialSpec {
	return manifest.Payload[model.CredentialData].([]model.CredentialSpec)
}

func TestJoinDataspace_WithRoleIssuesRoleCredential(t *testing.T) {
	ctx := context.Background()
	service, client := setupJoinTest(t)

	client.On("Send", ctx, mock.MatchedBy(func(m model.OrchestrationManifest) bool {
		return m.OrchestrationType == model.VPAJoinDataspaceType &&
			assert.ElementsMatch(t, []model.CredentialSpec{membershipSpec, legitimateInterestSpec}, credentialsOf(m)) &&
			m.Payload["clientID.apiAccess"] == "renewcell-ctx"
	})).Return(nil)

	result, err := service.JoinDataspace(ctx, joinTestTenant, joinTestProfileID, joinTestDataspaceID,
		[]string{" legitimate-interest ", "legitimate-interest", ""})

	require.NoError(t, err)
	assert.Contains(t, result.DataspaceProfileIDs, joinTestDataspaceID)
	assert.Equal(t, []string{"legitimate-interest"}, result.ParticipantRoles[joinTestDataspaceID])
	assert.Equal(t, []string{"manufacturer"}, result.ParticipantRoles["battery-industrial"], "existing roles stay untouched")

	stored, err := service.participantStore.FindByID(ctx, joinTestProfileID)
	require.NoError(t, err)
	assert.Equal(t, []string{"legitimate-interest"}, stored.ParticipantRoles[joinTestDataspaceID])
	client.AssertExpectations(t)
}

func TestJoinDataspace_WithoutRoleOnlyIssuesMembership(t *testing.T) {
	ctx := context.Background()
	service, client := setupJoinTest(t)

	client.On("Send", ctx, mock.MatchedBy(func(m model.OrchestrationManifest) bool {
		return assert.Equal(t, []model.CredentialSpec{membershipSpec}, credentialsOf(m))
	})).Return(nil)

	result, err := service.JoinDataspace(ctx, joinTestTenant, joinTestProfileID, joinTestDataspaceID, nil)

	require.NoError(t, err)
	_, hasRoles := result.ParticipantRoles[joinTestDataspaceID]
	assert.False(t, hasRoles)
	client.AssertExpectations(t)
}

func TestJoinDataspace_RejectsDoubleJoin(t *testing.T) {
	ctx := context.Background()
	service, client := setupJoinTest(t)
	client.On("Send", ctx, mock.Anything).Return(nil).Once()

	_, err := service.JoinDataspace(ctx, joinTestTenant, joinTestProfileID, joinTestDataspaceID, nil)
	require.NoError(t, err)

	_, err = service.JoinDataspace(ctx, joinTestTenant, joinTestProfileID, joinTestDataspaceID, []string{"legitimate-interest"})
	require.Error(t, err)
	client.AssertNumberOfCalls(t, "Send", 1)
}

func TestJoinDataspace_WrongTenantIsNotFound(t *testing.T) {
	ctx := context.Background()
	service, _ := setupJoinTest(t)

	_, err := service.JoinDataspace(ctx, "other-tenant", joinTestProfileID, joinTestDataspaceID, nil)
	require.Error(t, err)
}

func TestNormalizeRoles(t *testing.T) {
	assert.Equal(t, []string{"a", "b"}, normalizeRoles([]string{" a", "b", "a ", "", "  "}))
	assert.Empty(t, normalizeRoles(nil))
}
