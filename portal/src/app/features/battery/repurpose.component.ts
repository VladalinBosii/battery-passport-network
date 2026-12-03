import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule, DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { AudiencePickerComponent } from './components/audience-picker.component';
import { BatteryService } from '../../core/services/battery.service';
import { AuthService } from '../../core/services/auth.service';
import { DataspaceService } from '../../core/services/dataspace.service';
import { NotificationService } from '../../shared/services/notification.service';
import { DataspaceResource } from '../../core/models/dataspace.model';
import { DiscoveredProduct, RepurposeResult } from '../../core/models/battery.model';

/**
 * Repurposing (UC1, Art. 77(7)): pick used EV batteries offered in the automotive dataspace, check them, and create the
 * passport of the new industrial battery with links to the originals. Picking is the only manual step.
 */
@Component({
    selector: 'app-repurpose',
    standalone: true,
    imports: [CommonModule, FormsModule, RouterLink, DecimalPipe, AudiencePickerComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'bpn bpn-stack block p-4 md:p-8' },
    template: `
    <header>
      <p class="eyebrow">Second life · Art. 77(7)</p>
      <h1 class="page-title">Repurpose used batteries</h1>
      <p class="page-intro">Batteries below are offered to you because you joined the automotive dataspace with a legitimate interest. Select the packs
        to reuse: their passports and latest state of health are fetched over the dataspace, checked, and a new passport linked to the originals is published.</p>
    </header>

    <section class="card">
      <div class="flex items-center justify-between">
        <h2 class="section-title">1. Select source batteries</h2>
        <button class="btn-secondary" (click)="loadSources()" [disabled]="loading()">{{ loading() ? 'Reading catalogs...' : 'Refresh' }}</button>
      </div>
      @if (sources().length) {
        <table class="data-table mt-3">
          <thead><tr><th></th><th>Battery</th><th>Chemistry</th><th>Operator</th><th>Dataspace</th><th>Passport</th><th>Live SoH</th></tr></thead>
          <tbody>
            @for (s of sources(); track s.assetId) {
              <tr>
                <td><input type="checkbox" class="rounded" [checked]="selected().has(s.assetId)" (change)="toggle(s)" [disabled]="!s.accessGranted" [attr.aria-label]="'Select ' + s.batteryId"/></td>
                <td class="font-medium">{{ s.batteryId }}</td><td>{{ s.chemistry }}</td><td>{{ s.providerName }}</td><td>{{ s.dataspace }}</td>
                <td>@if (s.accessGranted) { access granted } @else { <a routerLink="/battery/network" class="text-primary-700 dark:text-primary-300 hover:underline">request access</a> }</td>
                <td>@if (!s.sohAssetId) { not offered } @else if (sohGranted(s)) { access granted } @else { <a routerLink="/battery/network" class="text-primary-700 dark:text-primary-300 hover:underline">request access</a> }</td>
              </tr>
            }
          </tbody>
        </table>
      } @else if (!loading()) {
        <p class="empty">No EV passports are offered to you. You need the legitimate-interest credential of the automotive dataspace (join it with that role) and the manufacturer as partner.</p>
      }
      <p class="hint mt-2">Request access to a battery's passport and live SoH first (Network or Explore); the operator's policy decides.</p>
      <div class="flex justify-end mt-4">
        <button class="btn-secondary" (click)="run(true)" [disabled]="!selected().size || running()">Check suitability</button>
      </div>
    </section>

    <section class="card">
      <h2 class="section-title">2. New battery</h2>
      <div class="grid md:grid-cols-3 gap-4 mt-3">
        <label class="text-sm">New battery ID *<input class="input mt-1" [(ngModel)]="batteryId"/></label>
        <label class="text-sm">Model<input class="input mt-1" [(ngModel)]="batteryModel"/></label>
        <label class="text-sm">Assembled in<input class="input mt-1" [(ngModel)]="manufacturingPlace"/></label>
        <label class="text-sm">Repurposing process kg CO₂e<input class="input mt-1" type="number" min="0" [(ngModel)]="ownCo2"/></label>
        <label class="text-sm">Expected second-life cycles<input class="input mt-1" type="number" min="0" [(ngModel)]="cycles"/></label>
        <label class="text-sm">Publish in
          <select class="input mt-1" [(ngModel)]="dataspaceId">@for (d of dataspaces(); track d.id) { <option [ngValue]="d.id">{{ d.name }}</option> }</select></label>
      </div>
      <div class="mt-4">
        <p class="label">New components (optional)</p>
        <p class="hint">A rack or enclosure from a supplier in the network: its declaration is rolled into the new passport like any other input. Only declarations you have been granted access to are listed.</p>
        <div class="flex flex-wrap gap-2 mt-2">
          @for (d of declarations(); track d.assetId) {
            <button class="btn-secondary" [class.tab-active]="componentAsset() === d.assetId" (click)="componentAsset.set(componentAsset() === d.assetId ? null : d.assetId)">
              {{ d.name }} · {{ d.providerName }}</button>
          }
        </div>
        @if (componentAsset()) {
          <label class="text-sm inline-block mt-2">Quantity<input class="input mt-1 w-32" type="number" min="1" [(ngModel)]="componentQuantity"/></label>
        }
      </div>
      <div class="mt-4"><app-audience-picker [dataspaceId]="dataspaceId" note="still only those with the legitimate-interest credential" (audienceChange)="audience = $event"/></div>
      <div class="flex justify-end mt-4">
        <button class="btn-primary" (click)="run(false)" [disabled]="!selected().size || !batteryId || running() || audience === null">
          {{ running() ? 'Fetching and checking...' : 'Create repurposed battery' }}</button>
      </div>
    </section>

    @if (result(); as r) {
      <section class="card">
        <div class="flex items-center justify-between">
          <h2 class="section-title">3. Result</h2>
          @if (r.created) { <span class="badge">Passport published</span> }
          @else if (r.accepted) { <span class="badge">Suitable</span> }
          @else { <span class="badge badge-warning">Not suitable</span> }
        </div>
        <ol class="mt-3 space-y-2">
          @for (s of r.steps; track $index) {
            <li class="flex items-start gap-3 text-sm">
              <span class="mt-0.5 inline-flex w-16 justify-center rounded text-xs font-semibold py-0.5"
                    [class]="s.status === 'OK' ? 'bg-primary-100 text-primary-800 dark:bg-primary-900 dark:text-primary-100' : 'bg-amber-100 text-amber-900 dark:bg-amber-900 dark:text-amber-100'">{{ s.status }}</span>
              <span><span class="font-medium text-gray-900 dark:text-white">{{ s.name }}</span> <span class="text-gray-600 dark:text-gray-300">· {{ s.detail }}</span></span>
            </li>
          }
        </ol>
        @for (w of r.warnings; track w) { <p class="text-sm text-amber-800 dark:text-amber-200 mt-2">{{ w }}</p> }
        @if (r.technical['ratedEnergyKWh']) {
          <div class="grid grid-cols-2 md:grid-cols-4 gap-4 mt-4">
            <div class="tile"><p class="label">Usable energy</p><p class="tile-value">{{ r.technical['ratedEnergyKWh'] | number:'1.0-1' }} <span class="unit">kWh</span></p></div>
            <div class="tile"><p class="label">Capacity</p><p class="tile-value">{{ r.technical['ratedCapacityAh'] | number:'1.0-0' }} <span class="unit">Ah</span></p></div>
            <div class="tile"><p class="label">Voltage</p><p class="tile-value">{{ r.technical['nominalVoltageV'] | number:'1.0-0' }} <span class="unit">V</span></p></div>
            <div class="tile"><p class="label">Original packs</p><p class="tile-value">{{ r.links.length }}</p></div>
          </div>
        }
        @if (r.created && r.productId) {
          <a [routerLink]="['/battery/products', r.productId]" class="btn-primary mt-4">Open the new passport</a>
        }
      </section>
    }
  `
})
export class RepurposeComponent implements OnInit {
    private battery = inject(BatteryService);
    private auth = inject(AuthService);
    private dataspaceService = inject(DataspaceService);
    private notifications = inject(NotificationService);

    readonly offers = signal<DiscoveredProduct[]>([]);
    readonly dataspaces = signal<DataspaceResource[]>([]);
    readonly selected = signal<Set<string>>(new Set());
    readonly loading = signal(false);
    readonly running = signal(false);
    readonly result = signal<RepurposeResult | null>(null);
    readonly componentAsset = signal<string | null>(null);
    readonly sources = computed(() => this.offers().filter(o => o.kind === 'PASSPORT' && (o.batteryCategory === 'EV' || o.batteryCategory === 'LMT')));
    readonly declarations = computed(() => this.offers().filter(o => o.kind === 'MATERIAL_DECLARATION' && o.accessGranted));

    batteryId = '';
    batteryModel = 'Second-life storage unit';
    manufacturingPlace = '';
    ownCo2 = 450;
    cycles = 3000;
    componentQuantity = 1;
    dataspaceId: number | null = null;
    audience: string[] | null = [];

    async ngOnInit(): Promise<void> {
        const user = this.auth.getRedlineUser();
        if (user) {
            const dataspaces = await firstValueFrom(this.dataspaceService.getParticipantDataspaces(user.providerId, user.tenantId, user.participantId));
            this.dataspaces.set(dataspaces);
            this.dataspaceId = (dataspaces.find(d => d.name === 'Battery-Industrial') ?? dataspaces[0])?.id ?? null;
        }
        this.batteryId = `RC-SL-${new Date().getFullYear()}-${Math.floor(1000 + Math.random() * 9000)}`;
        await this.loadSources();
    }

    async loadSources(): Promise<void> {
        this.loading.set(true);
        try {
            this.offers.set(await firstValueFrom(this.battery.discover()));
        } catch (e) {
            this.notifications.showError('Catalog request failed', (e as Error).message);
        } finally {
            this.loading.set(false);
        }
    }

    toggle(source: DiscoveredProduct): void {
        const next = new Set(this.selected());
        next.has(source.assetId) ? next.delete(source.assetId) : next.add(source.assetId);
        this.selected.set(next);
    }

    /** Whether access to the battery's live SoH stream has been granted (requested on the Explore page). */
    sohGranted(s: DiscoveredProduct): boolean {
        return !!s.sohAssetId && !!this.offers().find(o => o.assetId === s.sohAssetId)?.accessGranted;
    }

    async run(dryRun: boolean): Promise<void> {
        if (!this.dataspaceId) return;
        this.running.set(true);
        const sources = this.sources().filter(s => this.selected().has(s.assetId))
            .map(s => ({ providerDid: s.providerDid, passportAssetId: s.assetId, sohAssetId: this.sohGranted(s) ? s.sohAssetId : undefined }));
        const component = this.declarations().find(d => d.assetId === this.componentAsset());
        try {
            const result = await firstValueFrom(this.battery.repurpose({
                dataspaceId: this.dataspaceId, batteryId: this.batteryId, batteryModel: this.batteryModel,
                manufacturingPlace: this.manufacturingPlace || undefined, ownProcessKgCo2ePerUnit: this.ownCo2,
                expectedLifetimeCycles: this.cycles, sources, dryRun, audience: this.audience ?? [],
                inputs: component ? [{ component: component.name ?? 'Component', providerDid: component.providerDid, assetId: component.assetId, quantity: this.componentQuantity }] : []
            }));
            this.result.set(result);
            if (result.created) {
                this.notifications.showSuccess('Repurposed battery created', `${this.batteryId} is linked to ${result.links.length} original passports.`);
            }
        } catch (e) {
            this.notifications.showError('Repurposing failed', (e as Error).message);
        } finally {
            this.running.set(false);
        }
    }
}
