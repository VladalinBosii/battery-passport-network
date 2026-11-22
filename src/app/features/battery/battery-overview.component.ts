import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule, DatePipe, DecimalPipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { BatteryService } from '../../core/services/battery.service';
import { ProductSummary } from '../../core/models/battery.model';

/** Everything this company publishes: passports, live SoH streams and material declarations. */
@Component({
    selector: 'app-battery-overview',
    standalone: true,
    imports: [CommonModule, RouterLink, DatePipe, DecimalPipe],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'bpn bpn-stack block p-4 md:p-8' },
    template: `
    <header class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <p class="eyebrow">Battery Passport Network</p>
        <h1 class="page-title">My battery data</h1>
        <p class="page-intro">Passports, live state-of-health streams and material declarations your company publishes. Content lives on
          your data plane; partners get it only through an EDC contract that matches its access level.</p>
      </div>
      <div class="flex gap-2">
        <a routerLink="/battery/supply-chain" class="btn-secondary">New material declaration</a>
        <a routerLink="/battery/new-passport" class="btn-primary">New battery passport</a>
      </div>
    </header>

    <section class="grid grid-cols-2 md:grid-cols-4 gap-4">
      <div class="tile"><p class="label">Passports</p><p class="tile-value">{{ passports().length }}</p></div>
      <div class="tile"><p class="label">Repurposed</p><p class="tile-value">{{ repurposed() }}</p></div>
      <div class="tile"><p class="label">Material declarations</p><p class="tile-value">{{ declarations().length }}</p></div>
      <div class="tile"><p class="label">Live SoH streams</p><p class="tile-value">{{ streams().length }}</p></div>
    </section>

    @if (loading()) {
      <div class="card"><p class="empty">Loading...</p></div>
    } @else if (error()) {
      <div class="card"><p class="text-sm text-red-700 dark:text-red-300">{{ error() }}</p></div>
    } @else {
      <section class="card">
        <h2 class="section-title">Battery passports</h2>
        @if (passports().length) {
          <div class="overflow-x-auto mt-2">
            <table class="data-table">
              <thead><tr><th>Battery</th><th>Status</th><th class="num">kg CO₂e</th><th>Supply chain</th><th class="num">Version</th><th>Published</th><th></th></tr></thead>
              <tbody>
                @for (p of passports(); track p.id) {
                  <tr>
                    <td class="font-medium">{{ p.batteryId || p.title }}</td>
                    <td><span class="badge" [class.badge-repurposed]="p.status === 'REPURPOSED'">{{ p.status }}</span></td>
                    <td class="num">{{ p.totalKgCo2ePerUnit | number:'1.0-0' }}</td>
                    <td>@if (!p.inputs.length) { <span class="hint">own data only</span> }
                        @else if (p.inputsComplete) { <span class="text-xs text-primary-700 dark:text-primary-300">{{ p.inputs.length }} supplier(s), complete</span> }
                        @else { <span class="badge badge-warning">incomplete</span> }</td>
                    <td class="num">v{{ p.publishedVersion }}</td>
                    <td class="text-xs text-gray-500">{{ p.lastPublishedAt | date:'short' }}</td>
                    <td class="text-right"><a [routerLink]="['/battery/products', p.id]" class="text-sm font-medium text-primary-700 dark:text-primary-300 hover:underline">Open</a></td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else { <p class="empty">No passports yet.</p> }
      </section>

      <section class="card">
        <h2 class="section-title">Material declarations</h2>
        @if (declarations().length) {
          <div class="overflow-x-auto mt-2">
            <table class="data-table">
              <thead><tr><th>Component</th><th class="num">kg CO₂e / unit</th><th>Inputs</th><th class="num">Version</th><th></th></tr></thead>
              <tbody>
                @for (d of declarations(); track d.id) {
                  <tr>
                    <td class="font-medium">{{ d.title }}</td>
                    <td class="num">{{ d.totalKgCo2ePerUnit | number:'1.0-3' }}</td>
                    <td>{{ d.inputs.length ? d.inputs.length + ' supplier declaration(s)' : 'own data only' }}</td>
                    <td class="num">v{{ d.publishedVersion }}</td>
                    <td class="text-right"><a [routerLink]="['/battery/products', d.id]" class="text-sm font-medium text-primary-700 dark:text-primary-300 hover:underline">Open</a></td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        } @else { <p class="empty">No declarations yet. Suppliers publish one per product they deliver.</p> }
      </section>
    }
  `
})
export class BatteryOverviewComponent implements OnInit {
    private battery = inject(BatteryService);
    readonly products = signal<ProductSummary[]>([]);
    readonly loading = signal(true);
    readonly error = signal<string | null>(null);

    readonly passports = computed(() => this.products().filter(p => p.kind === 'PASSPORT'));
    readonly declarations = computed(() => this.products().filter(p => p.kind === 'MATERIAL_DECLARATION'));
    readonly streams = computed(() => this.products().filter(p => p.kind === 'SOH_STREAM'));
    readonly repurposed = computed(() => this.passports().filter(p => p.status === 'REPURPOSED').length);

    async ngOnInit(): Promise<void> {
        try {
            this.products.set(await firstValueFrom(this.battery.listProducts()));
        } catch (e) {
            this.error.set((e as Error).message);
        } finally {
            this.loading.set(false);
        }
    }
}
