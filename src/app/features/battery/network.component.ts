import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { BatteryService } from '../../core/services/battery.service';
import { DiscoveredProduct, ProductKind } from '../../core/models/battery.model';

/**
 * What partners offer to this company across all its dataspaces. Restricted offers only show up when the company holds
 * the legitimate-interest credential in that dataspace, because the provider's policy filters the catalog.
 */
@Component({
    selector: 'app-battery-network',
    standalone: true,
    imports: [CommonModule, RouterLink],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'bpn bpn-stack block p-4 md:p-8' },
    template: `
    <header class="flex flex-wrap items-end justify-between gap-4">
      <div>
        <p class="eyebrow">Network</p>
        <h1 class="page-title">Partners' battery data</h1>
        <p class="page-intro">Offers from partners in all your dataspaces. Request access to one on the Explore page (an EDC contract
          negotiation that the partner's policy decides). Once granted, opening it starts a transfer and reads the partner's data plane with a
          token that only opens that one asset.</p>
      </div>
      <button class="btn-secondary" (click)="load()" [disabled]="loading()">{{ loading() ? 'Reading catalogs...' : 'Refresh' }}</button>
    </header>

    <div class="flex flex-wrap gap-2">
      @for (t of tabs; track t.label) {
        <button class="tab" [class.tab-active]="filter() === t.kind" (click)="filter.set(t.kind)">{{ t.label }} ({{ count(t.kind) }})</button>
      }
    </div>

    @if (error()) { <div class="card"><p class="text-sm text-red-700 dark:text-red-300">{{ error() }}</p></div> }

    <section class="card">
      @if (visible().length) {
        <div class="overflow-x-auto">
          <table class="data-table">
            <thead><tr><th>Data product</th><th>Type</th><th>Partner</th><th>Dataspace</th><th>Policy</th><th>Your access</th><th></th></tr></thead>
            <tbody>
              @for (o of visible(); track o.assetId) {
                <tr>
                  <td><p class="font-medium">{{ o.batteryId || o.name }}</p><p class="hint">{{ o.description }}</p></td>
                  <td>{{ kindLabel(o.kind) }}{{ o.chemistry ? ' · ' + o.chemistry : '' }}</td>
                  <td>{{ o.providerName }}</td>
                  <td>{{ o.dataspace }}</td>
                  <td>@if (o.accessLevel === 'LEGITIMATE_INTEREST') { <span class="badge badge-restricted">Legitimate interest</span> }
                      @else { <span class="badge badge-neutral">Members</span> }
                      @if (o.visibility === 'SELECTED_PARTNERS') { <span class="badge badge-neutral">Selected partners</span> }</td>
                  <td>@if (o.accessGranted) { <span class="badge">Granted</span> } @else { <span class="badge badge-neutral">Not requested</span> }</td>
                  <td class="text-right whitespace-nowrap">
                    @if (!o.accessGranted) {
                      <a routerLink="/explore" class="text-sm font-medium text-primary-700 dark:text-primary-300 hover:underline">Request access</a>
                    } @else {
                    <a [routerLink]="['/battery/remote', o.assetId]" [queryParams]="{ providerDid: o.providerDid, kind: o.kind, name: o.batteryId || o.name }"
                       class="text-sm font-medium text-primary-700 dark:text-primary-300 hover:underline">{{ o.kind === 'SOH_STREAM' ? 'Live view' : 'Open' }}</a>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      } @else if (!loading()) {
        <p class="empty">No offers. Add partners under Partners, or ask them to publish their data in a dataspace you share.</p>
      } @else { <p class="empty">Reading your partners' catalogs...</p> }
    </section>
  `
})
export class NetworkComponent implements OnInit {
    private battery = inject(BatteryService);
    readonly offers = signal<DiscoveredProduct[]>([]);
    readonly loading = signal(false);
    readonly error = signal<string | null>(null);
    readonly filter = signal<ProductKind | null>(null);
    readonly visible = computed(() => this.offers().filter(o => !this.filter() || o.kind === this.filter()));
    readonly tabs: { label: string; kind: ProductKind | null }[] = [
        { label: 'All', kind: null }, { label: 'Passports', kind: 'PASSPORT' },
        { label: 'Live state of health', kind: 'SOH_STREAM' }, { label: 'Material declarations', kind: 'MATERIAL_DECLARATION' }
    ];

    ngOnInit(): void {
        this.load();
    }

    async load(): Promise<void> {
        this.loading.set(true);
        this.error.set(null);
        try {
            this.offers.set(await firstValueFrom(this.battery.discover()));
        } catch (e) {
            this.error.set((e as Error).message);
        } finally {
            this.loading.set(false);
        }
    }

    count(kind: ProductKind | null): number {
        return kind ? this.offers().filter(o => o.kind === kind).length : this.offers().length;
    }

    kindLabel(kind: ProductKind): string {
        return kind === 'PASSPORT' ? 'Passport' : kind === 'SOH_STREAM' ? 'Live SoH' : 'Declaration';
    }
}
