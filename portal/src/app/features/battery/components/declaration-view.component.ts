import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { CommonModule, DecimalPipe, PercentPipe } from '@angular/common';

/** Renders a supplier's material declaration (UC2): own figures plus everything rolled up from its own suppliers. */
@Component({
    selector: 'app-declaration-view',
    standalone: true,
    imports: [CommonModule, DecimalPipe, PercentPipe],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'bpn bpn-stack' },
    template: `
    @if (doc(); as d) {
      <section class="card">
        <p class="eyebrow">Material declaration</p>
        <h2 class="text-xl font-bold text-gray-900 dark:text-white">{{ d['component'] }}</h2>
        <dl class="grid grid-cols-2 md:grid-cols-4 gap-4 mt-4 text-sm">
          <div><dt class="label">Supplier</dt><dd class="value">{{ d['supplier']?.['name'] || '-' }}</dd></div>
          <div><dt class="label">Unit</dt><dd class="value">{{ d['unit'] }}{{ d['massKgPerUnit'] ? ' (' + d['massKgPerUnit'] + ' kg)' : '' }}</dd></div>
          <div><dt class="label">Site</dt><dd class="value">{{ d['productionSite'] || '-' }}</dd></div>
          <div><dt class="label">Verification</dt><dd class="value">{{ d['verification'] || '-' }}</dd></div>
        </dl>
        @if (d['steelRoute']) { <p class="hint mt-3">Steel route: {{ d['steelRoute'] }}</p> }
        @if (d['methodology']) { <p class="hint">Method: {{ d['methodology'] }}</p> }
      </section>

      <section class="grid grid-cols-1 md:grid-cols-3 gap-4">
        <div class="tile"><p class="label">Carbon footprint per {{ d['unit'] }}</p>
          <p class="tile-value">{{ carbon()['totalKgCo2ePerUnit'] | number:'1.0-3' }} <span class="unit">kg CO₂e</span></p></div>
        <div class="tile"><p class="label">Own process</p>
          <p class="tile-value">{{ carbon()['ownProcessKgCo2ePerUnit'] | number:'1.0-3' }} <span class="unit">kg CO₂e</span></p></div>
        <div class="tile"><p class="label">From own suppliers</p>
          <p class="tile-value">{{ carbon()['inputsKgCo2ePerUnit'] | number:'1.0-3' }} <span class="unit">kg CO₂e</span></p>
          @if (d['inputsComplete'] === false) { <p class="hint">Missing: {{ d['missingInputs']?.join(', ') }}</p> }</div>
      </section>

      <section class="grid md:grid-cols-2 gap-4">
        <div class="card">
          <h3 class="section-title">Materials per {{ d['unit'] }}</h3>
          @if (d['materials']?.length) {
            <table class="data-table mt-2">
              <thead><tr><th>Material</th><th class="num">kg</th><th class="num">Recycled</th></tr></thead>
              <tbody>
                @for (m of d['materials']; track m['material']) {
                  <tr><td class="capitalize">{{ m['material'] }}</td><td class="num">{{ m['massKg'] | number:'1.0-3' }}</td><td class="num">{{ m['recycledShare'] | percent:'1.0-1' }}</td></tr>
                }
              </tbody>
            </table>
          } @else { <p class="empty">Not declared.</p> }
        </div>
        <div class="card">
          <h3 class="section-title">Substances of concern</h3>
          @if (d['substancesOfConcern']?.length) {
            <table class="data-table mt-2">
              <thead><tr><th>Substance</th><th>CAS</th><th>Where</th></tr></thead>
              <tbody>
                @for (s of d['substancesOfConcern']; track $index) {
                  <tr><td>{{ s['name'] }}</td><td class="mono">{{ s['casNumber'] }}</td><td>{{ s['location'] }}</td></tr>
                }
              </tbody>
            </table>
          } @else { <p class="empty">None declared.</p> }
        </div>
      </section>

      @if (carbon()['contributions']?.length) {
        <section class="card">
          <h3 class="section-title">Upstream declarations</h3>
          <table class="data-table mt-2">
            <thead><tr><th>Component</th><th>Supplier</th><th class="num">Quantity</th><th class="num">kg CO₂e</th><th class="num">Version</th></tr></thead>
            <tbody>
              @for (c of carbon()['contributions']; track c['declarationAssetId']) {
                <tr><td class="font-medium">{{ c['component'] }}</td><td>{{ c['supplierName'] }}</td><td class="num">{{ c['quantity'] | number:'1.0-2' }}</td>
                  <td class="num">{{ c['kgCo2e'] | number:'1.0-2' }}</td><td class="num">v{{ c['declarationVersion'] }}</td></tr>
              }
            </tbody>
          </table>
        </section>
      }
    }
  `
})
export class DeclarationViewComponent {
    readonly doc = input<Record<string, any> | null | undefined>(null);
    readonly carbon = computed(() => (this.doc()?.['carbonFootprint'] ?? {}) as Record<string, any>);
}
