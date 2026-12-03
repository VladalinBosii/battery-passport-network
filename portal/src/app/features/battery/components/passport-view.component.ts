import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { CommonModule, DecimalPipe, PercentPipe } from '@angular/common';

/**
 * Renders a battery passport document. The {@code public} section is what anyone sees after scanning the QR code
 * (Annex XIII point 1); the {@code legitimateInterest} section is only present when it was fetched with the
 * legitimate-interest credential or belongs to the participant itself.
 */
@Component({
    selector: 'app-passport-view',
    standalone: true,
    imports: [CommonModule, DecimalPipe, PercentPipe],
    changeDetection: ChangeDetectionStrategy.OnPush,
    template: `
    @if (pub(); as p) {
      <!-- identity -->
      <section class="card">
        <div class="flex flex-wrap items-start justify-between gap-4">
          <div>
            <p class="eyebrow">{{ p['category'] || 'Battery' }} battery passport</p>
            <h2 class="text-2xl font-bold text-gray-900 dark:text-white">{{ p['batteryId'] }}</h2>
            <p class="text-sm text-gray-600 dark:text-gray-300">{{ p['batteryModel'] }}</p>
          </div>
          <div class="flex flex-wrap gap-2">
            <span class="badge" [class.badge-repurposed]="p['status'] === 'REPURPOSED'">{{ statusLabel(p['status']) }}</span>
            <span class="badge badge-neutral">Public · Annex XIII point 1</span>
          </div>
        </div>
        <dl class="grid grid-cols-2 md:grid-cols-4 gap-4 mt-5 text-sm">
          <div><dt class="label">Manufacturer</dt><dd class="value">{{ p['identification']?.['manufacturer']?.['name'] || '-' }}</dd></div>
          <div><dt class="label">Manufactured</dt><dd class="value">{{ p['identification']?.['manufacturingDate'] || '-' }}</dd></div>
          <div><dt class="label">Place</dt><dd class="value">{{ p['identification']?.['manufacturingPlace'] || '-' }}</dd></div>
          <div><dt class="label">Weight</dt><dd class="value">{{ p['identification']?.['weightKg'] | number:'1.0-1' }} kg</dd></div>
        </dl>
      </section>

      <!-- key figures -->
      <section class="grid grid-cols-2 lg:grid-cols-4 gap-4">
        <div class="tile"><p class="label">Chemistry</p><p class="tile-value">{{ p['technical']?.['chemistry'] || '-' }}</p></div>
        <div class="tile"><p class="label">Rated energy</p><p class="tile-value">{{ p['technical']?.['ratedEnergyKWh'] | number:'1.0-1' }} <span class="unit">kWh</span></p>
          <p class="hint">{{ p['technical']?.['ratedCapacityAh'] | number:'1.0-1' }} Ah · {{ p['technical']?.['nominalVoltageV'] | number:'1.0-0' }} V</p></div>
        <div class="tile"><p class="label">Carbon footprint</p><p class="tile-value">{{ p['carbonFootprint']?.['kgCo2ePerKWh'] | number:'1.0-1' }} <span class="unit">kg CO₂e/kWh</span></p>
          <p class="hint">{{ p['carbonFootprint']?.['totalKgCo2e'] | number:'1.0-0' }} kg CO₂e in total</p></div>
        <div class="tile"><p class="label">From the supply chain</p>
          <p class="tile-value">{{ p['carbonFootprint']?.['supplyChainShare'] | percent:'1.0-1' }}</p>
          <p class="hint">of the footprint comes from supplier declarations</p></div>
      </section>

      <section class="grid md:grid-cols-2 gap-4">
        <div class="card">
          <h3 class="section-title">Recycled content</h3>
          @if (recycled().length) {
            <ul class="space-y-3 mt-3">
              @for (r of recycled(); track r.name) {
                <li>
                  <div class="flex justify-between text-sm"><span class="capitalize text-gray-700 dark:text-gray-200">{{ r.name }}</span>
                    <span class="tabular-nums text-gray-900 dark:text-white font-medium">{{ r.share | percent:'1.0-1' }}</span></div>
                  <div class="bar-track"><div class="bar" [style.width.%]="r.share * 100"></div></div>
                </li>
              }
            </ul>
          } @else { <p class="empty">No recycled content declared.</p> }
        </div>
        <div class="card">
          <h3 class="section-title">Hazardous substances</h3>
          @if (p['hazardousSubstances']?.length) {
            <ul class="mt-3 divide-y divide-gray-100 dark:divide-gray-700 text-sm">
              @for (s of p['hazardousSubstances']; track s['name']) {
                <li class="py-2 flex justify-between"><span class="text-gray-800 dark:text-gray-100">{{ s['name'] }}</span>
                  <span class="text-gray-500 dark:text-gray-400 tabular-nums">{{ s['casNumber'] || '' }}</span></li>
              }
            </ul>
          } @else { <p class="empty">None declared.</p> }
          @if (p['criticalRawMaterials']?.length) {
            <p class="label mt-4">Critical raw materials</p>
            <div class="flex flex-wrap gap-2 mt-1">
              @for (m of p['criticalRawMaterials']; track m) { <span class="chip capitalize">{{ m }}</span> }
            </div>
          }
        </div>
      </section>

      @if (!restricted()) {
        <section class="card border-dashed">
          <p class="text-sm text-gray-600 dark:text-gray-300 flex items-start gap-2">
            <svg class="w-5 h-5 flex-shrink-0 text-gray-400" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 15v2m-6 4h12a2 2 0 002-2v-6a2 2 0 00-2-2H6a2 2 0 00-2 2v6a2 2 0 002 2zm10-10V7a4 4 0 00-8 0v4h8z"/></svg>
            {{ p['restrictedDataNotice'] }}
          </p>
        </section>
      }
    }

    @if (restricted(); as r) {
      <div class="flex items-center gap-2 pt-2">
        <span class="badge badge-restricted">Legitimate interest · Annex XIII points 2 and 4</span>
      </div>

      @if (r['linkedPassports']?.length) {
        <section class="card">
          <h3 class="section-title">Original batteries (Art. 77(7))</h3>
          <p class="hint mb-3">This battery was built from used batteries. Their passports stay with the original economic operator.</p>
          <div class="overflow-x-auto">
            <table class="data-table">
              <thead><tr><th>Battery</th><th>Manufacturer</th><th class="num">SoH at repurposing</th><th class="num">Cycles</th><th class="num">Rated kWh</th><th>Passport</th></tr></thead>
              <tbody>
                @for (l of r['linkedPassports']; track l['passportAssetId']) {
                  <tr><td class="font-medium">{{ l['batteryId'] }}</td><td>{{ l['manufacturer'] }}</td>
                    <td class="num">{{ l['stateOfHealthAtRepurposing'] | number:'1.1-1' }} %</td><td class="num">{{ l['cycleCountAtRepurposing'] }}</td>
                    <td class="num">{{ l['ratedEnergyKWh'] | number:'1.0-1' }}</td>
                    <td class="mono">{{ l['passportAssetId'] }} · v{{ l['passportVersion'] }}</td></tr>
                }
              </tbody>
            </table>
          </div>
          @if (r['embodiedCarbonOfOriginalsKgCo2e']) {
            <p class="hint mt-3">Embodied carbon of the originals (for information, not counted again): {{ r['embodiedCarbonOfOriginalsKgCo2e'] | number:'1.0-0' }} kg CO₂e</p>
          }
        </section>
      }

      <section class="card">
        <div class="flex items-center justify-between">
          <h3 class="section-title">Supply chain contributions</h3>
          @if (r['supplyChain']?.['inputsComplete'] === false) {
            <span class="badge badge-warning">Missing: {{ r['supplyChain']?.['missingInputs']?.join(', ') }}</span>
          }
        </div>
        <p class="hint mb-3">Own process: {{ r['supplyChain']?.['ownProcessKgCo2e'] | number:'1.0-1' }} kg CO₂e · suppliers: {{ r['supplyChain']?.['inputsKgCo2e'] | number:'1.0-1' }} kg CO₂e</p>
        @if (contributions().length) {
          <div class="overflow-x-auto">
            <table class="data-table">
              <thead><tr><th>Component</th><th>Supplier</th><th class="num">Quantity</th><th class="num">kg CO₂e</th><th class="w-1/4"></th><th>Declaration</th></tr></thead>
              <tbody>
                @for (c of contributions(); track c['declarationAssetId']) {
                  <tr><td class="font-medium">{{ c['component'] }}</td><td>{{ c['supplierName'] || c['supplierDid'] }}</td>
                    <td class="num">{{ c['quantity'] | number:'1.0-2' }}</td><td class="num">{{ c['kgCo2e'] | number:'1.0-1' }}</td>
                    <td><div class="bar-track"><div class="bar" [style.width.%]="share(c['kgCo2e'])"></div></div></td>
                    <td class="mono">v{{ c['declarationVersion'] }}</td></tr>
                }
              </tbody>
            </table>
          </div>
        } @else { <p class="empty">No supplier declarations linked.</p> }
      </section>

      <section class="grid md:grid-cols-2 gap-4">
        <div class="card">
          <h3 class="section-title">Detailed composition</h3>
          @if (r['detailedComposition']?.length) {
            <table class="data-table mt-2">
              <thead><tr><th>Material</th><th class="num">Mass kg</th><th class="num">Recycled</th></tr></thead>
              <tbody>
                @for (m of r['detailedComposition']; track m['material']) {
                  <tr><td class="capitalize">{{ m['material'] }}</td><td class="num">{{ m['massKg'] | number:'1.0-2' }}</td><td class="num">{{ m['recycledShare'] | percent:'1.0-1' }}</td></tr>
                }
              </tbody>
            </table>
          } @else { <p class="empty">Not declared.</p> }
        </div>
        <div class="card">
          <h3 class="section-title">Substances of concern</h3>
          @if (r['substancesOfConcern']?.length) {
            <table class="data-table mt-2">
              <thead><tr><th>Substance</th><th>CAS</th><th>Where</th></tr></thead>
              <tbody>
                @for (s of r['substancesOfConcern']; track $index) {
                  <tr><td>{{ s['name'] }}</td><td class="mono">{{ s['casNumber'] }}</td><td>{{ s['location'] }}</td></tr>
                }
              </tbody>
            </table>
          } @else { <p class="empty">None declared.</p> }
        </div>
      </section>

      @if (r['dismantling']?.['steps']?.length) {
        <section class="card">
          <h3 class="section-title">Dismantling information</h3>
          <ol class="list-decimal ml-5 mt-2 space-y-1 text-sm text-gray-700 dark:text-gray-200">
            @for (s of r['dismantling']['steps']; track $index) { <li>{{ s }}</li> }
          </ol>
          @if (r['dismantling']['manual']) { <p class="hint mt-2">Manual: {{ r['dismantling']['manual'] }}</p> }
        </section>
      }
    }
  `,
    host: { class: 'bpn bpn-stack' }
})
export class PassportViewComponent {
    readonly doc = input<Record<string, any> | null | undefined>(null);

    readonly pub = computed(() => this.doc()?.['public'] as Record<string, any> | undefined);
    readonly restricted = computed(() => {
        const r = this.doc()?.['legitimateInterest'] as Record<string, any> | undefined;
        return r && Object.keys(r).length ? r : undefined;
    });
    readonly recycled = computed(() => Object.entries(this.pub()?.['recycledContent'] ?? {})
        .map(([name, share]) => ({ name, share: Number(share) || 0 })));
    readonly contributions = computed(() => (this.restricted()?.['supplyChain']?.['contributions'] ?? []) as Record<string, any>[]);

    share(value: number): number {
        const max = Math.max(...this.contributions().map(c => Number(c['kgCo2e']) || 0), 1);
        return ((Number(value) || 0) / max) * 100;
    }

    statusLabel(status: string): string {
        switch (status) {
            case 'REPURPOSED': return 'Repurposed (second life)';
            case 'ORIGINAL': return 'Original';
            case 'WASTE': return 'Waste';
            default: return status || 'Unknown';
        }
    }
}
