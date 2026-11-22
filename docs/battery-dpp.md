# Battery Passport Network (demo/battery-dpp)

A dataspace demo for the EU battery passport (Regulation (EU) 2023/1542, Art. 77 and Annex XIII),
aimed at iron and steel companies that supply the battery value chain.
It is built on the existing JAD stack: Airbus multi-dataspace join plus the UCB live-data pattern.

All company names in this demo are fictional.

## The three use cases

| # | Use case | What happens | Built on |
|---|---|---|---|
| UC1 | Repurposing | RenewCell joins the automotive dataspace with a *legitimate interest* credential, pulls EV battery passports and live state of health, and creates a new industrial battery passport linked to the originals (Art. 77(7)). | Airbus multi-dataspace join |
| UC2 | Supply chain roll-up | HelixSteel (steel mill) → FrameForge (housing/rack) → Cellara Energy (battery maker). Each tier publishes a material declaration. Downstream passports pull, recompute carbon footprint, recycled content and substances automatically when a supplier changes its data. | Aero-X tier cascade + live endpoints |
| UC3 | Live state of health | A BMS simulator posts readings to the operator's ingestion API. Parties with a legitimate interest pull the live series through an EDC contract and a Siglet token. | UCB live data |

## Dataspaces and credentials

| Dataspace | Membership credential | Role credential |
|---|---|---|
| `Battery-Auto` (EV and mobility batteries) | `AutoBatteryMembershipCredential` | `BatteryLegitimateInterestCredential` for role `legitimate-interest` |
| `Battery-Industrial` (industrial batteries and materials) | `IndustrialBatteryMembershipCredential` | `BatteryLegitimateInterestCredential` for role `legitimate-interest` |

The role credential is only issued by CFM to participants that were onboarded (or joined) with the
`legitimate-interest` role in that dataspace. This stands in for the verification step of the
Art. 77(9) implementing act, which has not been adopted yet. Swap the role check for a real
verification process once the act defines who qualifies.

## Participants

| Company | Role in the story | Dataspaces (role) |
|---|---|---|
| VoltaMotors | EV maker, economic operator of EV batteries | Battery-Auto (manufacturer) |
| HelixSteel | Steel mill | Battery-Industrial (supplier) |
| FrameForge | Battery housing and rack maker | Battery-Industrial (supplier) |
| Cellara Energy | Industrial battery maker | Battery-Industrial (manufacturer) |
| RenewCell | Repurposer | Battery-Industrial (manufacturer) + joins Battery-Auto (legitimate-interest) |
| BuildWell Construction | Operator of a stationary battery on site | Battery-Industrial (legitimate-interest) |

## Data products (EDC assets)

| Kind | Content | Access policy |
|---|---|---|
| `PASSPORT` | Full battery passport (Annex XIII points 1, 2 and 4) | membership **and** legitimate interest |
| `SOH_STREAM` | Live state of health series for one battery | membership **and** legitimate interest |
| `MATERIAL_DECLARATION` | Supplier declaration: mass, carbon footprint, recycled content, substances | membership |

The public part of a passport (Annex XIII point 1) is not an EDC asset. It is served without
authentication on `http://dp.localhost/passport/api/passports/{id}/public`, which is what the QR code
points to.

## Architecture

```mermaid
flowchart LR
  subgraph Shared connector runtime (edc-v namespace)
    CP[EDC-V control plane]
    DP[Data plane + battery extension]
    SIG[Siglet STS]
    IH[IdentityHub]
    IS[IssuerService]
  end
  UI[Battery Passport portal] --> RL[Redline backend]
  RL -->|management API| CP
  RL -->|internal API: write passports, declarations| DP
  RL -->|CFM: onboard, join with roles| TM[Tenant manager]
  TM --> IS
  BMS[BMS simulator] -->|POST readings| DP
  CP -->|DSP + DCP| CP
  DP -->|validates Siglet JWT, datasetId must match| SIG
  QR[QR scan] -->|public part only| DP
```

## Automation

| Step | How it runs |
|---|---|
| Onboarding 6 companies | `battery-demo-seed` job calls Redline: register, deploy, wait for credentials, register data plane, join second dataspace with roles |
| Demo data | Same job creates declarations, EV passports, SoH streams and the industrial battery passport |
| SoH updates | `bms-simulator` deployment posts readings every 15 s through the ingestion API |
| Supply chain roll-up (UC2) | Redline `SupplyChainSyncJob` runs every 60 s: pulls each input declaration over EDC (catalog → contract → transfer → token → GET), recomputes only if the content hash changed, writes a new passport version |
| Repurposing (UC1) | One API call / UI action: pulls each source passport and latest SoH over EDC, validates them, builds and publishes the linked passport |
| Contracts and tokens | Redline reuses agreements per (participant, asset) and refreshes Siglet tokens when they expire |

The only manual steps are decisions: which batteries to repurpose, and when a supplier publishes
a new declaration version.

## Data model

Passport content follows the DIN DKE SPEC 99100 categories (identification, general information,
carbon footprint, supply chain due diligence, materials and composition, circularity, performance
and durability). For production, map it 1:1 onto the Catena-X / IDTA battery passport aspect models
(CX-0160) instead of the simplified JSON used here.

## What is simulated

- The companies and their numbers
- The BMS (a script producing realistic capacity fade, not a real battery)
- The legitimate-interest check (a CFM role, see above)

## Known limits

- The repurposer cannot change the status of the original passports; that stays with the original
  economic operator.
- Redline UI endpoints are not authenticated (unchanged from the base demos).

## Build and run (local KinD)

The four repositories must sit next to each other, each on branch `demo/battery-dpp`:
`jad-mod`, `redline-mod`, `edc-public-participant-portal-mod`, `cfm`.

```shell
# 1. build and test everything, build the 4 images and load them into the edcv KinD cluster
./scripts/build-battery-images.sh            # add --skip-tests to skip Gradle/Go tests

# 2. deploy (fresh cluster or namespace); takes 10-15 minutes, mostly the demo onboarding
./scripts/deploy.sh

# 3. follow the demo onboarding
kubectl -n edc-v logs -f job/battery-demo-seed
```

Before running anywhere but locally, replace the API key in `k8s/apps/battery-secrets.yaml` (the file shows a
one-line command for it).

| What | URL |
|---|---|
| Portal | http://ui.localhost (log in as one of the six companies) |
| Public passport (QR target) | http://ui.localhost/customers/p/{passportId} |
| Public passport API | http://dp.localhost/passport/api/passport/passports/{passportId}/public |
| Redline API docs | http://redline.localhost/swagger-ui.html |

## Demo script (about 10 minutes)

1. **Public passport.** As Cellara Energy open *My battery data* → `CEL-GS280-2026-0001`. Show the live SoH
   chart and scan the QR code: the public page shows only Annex XIII point 1 data, without a login.
2. **UC2, supply chain roll-up.** In the same passport, *Supply chain contributions* shows FrameForge's enclosure
   (which itself contains HelixSteel coil). Switch to HelixSteel → *My battery data* → steel coil → change
   *Own process kg CO₂e* from 0.68 to 0.45 ("we switched to green electricity") → *Publish new version*.
   The change travels one tier per sync round: within about a minute FrameForge's enclosure gets a new version,
   then press *Sync suppliers now* on Cellara's passport (or wait for the next background round).
   The passport's carbon footprint and version change. Nobody exchanged a file.
3. **Access levels.** As FrameForge open *Network*: no EV passports are listed, because FrameForge does not hold
   the legitimate-interest credential of the automotive dataspace.
4. **UC1, repurposing.** As RenewCell open *Network*: the VoltaMotors EV passports and SoH streams are listed
   (RenewCell joined Battery-Auto with the legitimate-interest role). Open *Repurpose*, select
   `VM-EV-2022-0733` together with another pack and press *Check suitability*: rejected, below 70 % SoH.
   Deselect it, select the other two, add FrameForge's rack as new component, *Create repurposed battery*.
   The new passport shows the linked original passports, and the rack's steel footprint is rolled in.
5. **UC3, live state of health.** As BuildWell Construction open *Network* → Cellara's SoH stream → *Live view*.
   New readings arrive every 15 s from the BMS simulator, read through an EDC contract and a Siglet token
   that only opens this one asset.

## Tests

| Component | Command | Covers |
|---|---|---|
| Data plane extension | `./gradlew :extensions:data-plane-battery:test` | token-to-asset binding, API key, ingestion validation, CORS, public view, content hashing |
| Redline | `./gradlew test --tests 'com.metaformsystems.redline.battery.*'` | roll-up, passport document, repurpose planning, EDC acquisition flow (negotiate, transfer, token refresh, timeouts), scopes |
| CFM | `go test ./tmanager/...` | join with roles, role-bound credential issuance |
| Portal | `npm run build` | production build |
