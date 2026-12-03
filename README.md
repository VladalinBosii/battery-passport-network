# Battery Passport Network

A working demo of the EU battery passport (Regulation (EU) 2023/1542) on Eclipse dataspace technology (EDC).
Steel mills, component makers, battery manufacturers, repurposers and operators each keep their own data and
share exactly what the passport needs, under contracts their own policies decide.

## Use cases
- **Supply chain roll-up**: material declarations from steel and component suppliers roll up into the battery
  passport (carbon footprint, recycled content, substances) and update when a supplier changes a number.
- **Repurposing**: a repurposer reads used EV batteries' passports and live state of health from the EV dataspace
  and publishes a second-life passport linked to the originals (Art. 77(7)).
- **Live state of health**: battery systems stream state of health; parties with a legitimate interest watch it live.
- **Public passport**: a QR code per battery opens the public data (Annex XIII point 1) without login.

## Repository layout
| Folder | What it is |
| --- | --- |
| `jad-mod/` | EDC deployment (KinD), data plane extension `data-plane-battery`, BMS simulator, seed jobs, scripts |
| `redline/` | Spring Boot back end: battery API, policies, supply-chain sync, access requests, repurposing |
| `portal/` | Angular participant portal with the battery pages and the public passport register |
| `cfm/` | Tenant manager with role-bound credentials |

Design, runbook and demo script: [`jad-mod/docs/battery-dpp.md`](jad-mod/docs/battery-dpp.md).

## Run it locally
Requirements: Docker, KinD cluster `edcv`, kubectl, Java 21, Node 20+, Go 1.25.

The build scripts expect the four projects side by side in one workspace folder (`jad-mod`, `redline-mod`,
`edc-public-participant-portal-mod`, `cfm`); adjust `WORKSPACE` in `jad-mod/scripts/build-battery-images.sh`
for this layout.

```shell
cd jad-mod
./scripts/build-battery-images.sh --skip-tests      # build and load the images into KinD
BATTERY_DEMO_SEED=0 ./scripts/deploy.sh             # deploy without demo companies (omit the variable to seed them)
sudo kubectl -n traefik port-forward svc/traefik 80 # then open http://ui.localhost
```

Data is held in memory-backed services: restarting the cluster wipes it.

## Credits and license
Built on Eclipse EDC and the Metaform JAD, Redline, CFM and participant portal projects (Apache-2.0).
Their license and notice files are kept in each folder.
