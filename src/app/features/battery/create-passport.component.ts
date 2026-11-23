import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { AudiencePickerComponent } from './components/audience-picker.component';
import { BatteryService } from '../../core/services/battery.service';
import { AuthService } from '../../core/services/auth.service';
import { DataspaceService } from '../../core/services/dataspace.service';
import { NotificationService } from '../../shared/services/notification.service';
import { DataspaceResource } from '../../core/models/dataspace.model';
import { DiscoveredProduct, MaterialLine } from '../../core/models/battery.model';

interface InputRow { product: DiscoveredProduct; quantity: number; component: string; }

/** Economic operators create the passport of a new battery, linking supplier declarations and a live SoH stream. */
@Component({
    selector: 'app-create-passport',
    standalone: true,
    imports: [CommonModule, FormsModule, RouterLink, AudiencePickerComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'bpn bpn-stack block p-4 md:p-8' },
    template: `
    <a routerLink="/battery" class="text-sm text-primary-700 dark:text-primary-300 hover:underline">← My battery data</a>
    <header>
      <p class="eyebrow">Economic operator</p>
      <h1 class="page-title">New battery passport</h1>
      <p class="page-intro">Enter your own data. Carbon footprint, recycled content and substances from your suppliers are pulled over the dataspace
        and kept up to date automatically. A live state-of-health stream is created with the passport.</p>
    </header>

    <section class="card">
      <h2 class="section-title">Identification and technical data</h2>
      <div class="grid md:grid-cols-3 gap-4 mt-3">
        <label class="text-sm">Battery ID *<input class="input mt-1" [(ngModel)]="spec['batteryId']"/></label>
        <label class="text-sm">Model<input class="input mt-1" [(ngModel)]="spec['batteryModel']"/></label>
        <label class="text-sm">Category
          <select class="input mt-1" [(ngModel)]="spec['category']">
            <option value="INDUSTRIAL">Industrial (> 2 kWh)</option><option value="EV">Electric vehicle</option><option value="LMT">Light means of transport</option>
          </select></label>
        <label class="text-sm">Dataspace
          <select class="input mt-1" [(ngModel)]="dataspaceId">@for (d of dataspaces(); track d.id) { <option [ngValue]="d.id">{{ d.name }}</option> }</select></label>
        <label class="text-sm">Manufacturing place<input class="input mt-1" [(ngModel)]="spec['manufacturingPlace']"/></label>
        <label class="text-sm">Weight (kg)<input class="input mt-1" type="number" min="0" [(ngModel)]="spec['weightKg']"/></label>
        <label class="text-sm">Chemistry<input class="input mt-1" [(ngModel)]="spec['chemistry']" placeholder="LFP, NMC811, ..."/></label>
        <label class="text-sm">Rated capacity (Ah)<input class="input mt-1" type="number" min="0" [(ngModel)]="spec['ratedCapacityAh']"/></label>
        <label class="text-sm">Nominal voltage (V)<input class="input mt-1" type="number" min="0" [(ngModel)]="spec['nominalVoltageV']"/></label>
        <label class="text-sm">Rated energy (kWh)<input class="input mt-1" type="number" min="0" [(ngModel)]="spec['ratedEnergyKWh']"/></label>
        <label class="text-sm">Expected lifetime (cycles)<input class="input mt-1" type="number" min="0" [(ngModel)]="spec['expectedLifetimeCycles']"/></label>
        <label class="text-sm">Own process kg CO₂e *<input class="input mt-1" type="number" min="0" [(ngModel)]="spec['ownProcessKgCo2ePerUnit']"/></label>
        <label class="text-sm">Current state of health (%)<input class="input mt-1" type="number" min="0" max="100" step="0.1" [(ngModel)]="spec['initialStateOfHealth']" placeholder="100 for a new battery"/></label>
        <label class="text-sm">Cycles so far<input class="input mt-1" type="number" min="0" [(ngModel)]="spec['initialCycleCount']" placeholder="0 for a new battery"/></label>
      </div>
    </section>

    <section class="card">
      <div class="flex items-center justify-between"><h2 class="section-title">Own materials</h2>
        <button class="btn-secondary" (click)="materials.push({material: '', massKg: 0, recycledShare: 0})">Add material</button></div>
      @for (m of materials; track $index) {
        <div class="grid grid-cols-12 gap-2 mt-2 items-end">
          <label class="col-span-5 text-xs">Material<input class="input mt-1" [(ngModel)]="m.material"/></label>
          <label class="col-span-3 text-xs">kg<input class="input mt-1" type="number" min="0" [(ngModel)]="m.massKg"/></label>
          <label class="col-span-3 text-xs">Recycled share (0-1)<input class="input mt-1" type="number" min="0" max="1" step="0.01" [(ngModel)]="m.recycledShare"/></label>
          <button class="col-span-1 text-sm text-gray-500 hover:text-red-600" (click)="materials.splice($index, 1)" aria-label="Remove material">✕</button>
        </div>
      }
    </section>

    <section class="card">
      <div class="flex items-center justify-between">
        <h2 class="section-title">Supplier declarations</h2>
        <button class="btn-secondary" (click)="loadOffers()" [disabled]="loadingOffers()">{{ loadingOffers() ? 'Reading catalogs...' : 'Find declarations of my partners' }}</button>
      </div>
      @for (o of offers(); track o.assetId) {
        <div class="py-2 flex items-center justify-between gap-3 border-b border-gray-100 dark:border-gray-700">
          <div><p class="text-sm font-medium text-gray-900 dark:text-white">{{ o.name }}</p><p class="hint">{{ o.providerName }}</p></div>
          @if (o.accessGranted) {
            <button class="btn-secondary" (click)="addInput(o)" [disabled]="isSelected(o)">{{ isSelected(o) ? 'Added' : 'Add' }}</button>
          } @else {
            <a routerLink="/battery/network" class="btn-secondary">Request access first</a>
          }
        </div>
      }
      @for (row of inputs(); track row.product.assetId) {
        <div class="grid grid-cols-12 gap-2 mt-3 items-end">
          <label class="col-span-6 text-xs">Component<input class="input mt-1" [(ngModel)]="row.component"/></label>
          <label class="col-span-5 text-xs">Quantity per battery<input class="input mt-1" type="number" min="0" step="0.01" [(ngModel)]="row.quantity"/></label>
          <button class="col-span-1 text-sm text-gray-500 hover:text-red-600" (click)="removeInput(row)" aria-label="Remove input">✕</button>
        </div>
      }
    </section>

    <app-audience-picker [dataspaceId]="dataspaceId" note="still only those with the legitimate-interest credential" (audienceChange)="audience = $event"/>

    <div class="flex justify-end">
      <button class="btn-primary" (click)="create()" [disabled]="saving() || !spec['batteryId'] || audience === null">{{ saving() ? 'Publishing...' : 'Create and publish passport' }}</button>
    </div>
  `
})
export class CreatePassportComponent implements OnInit {
    private battery = inject(BatteryService);
    private auth = inject(AuthService);
    private dataspaceService = inject(DataspaceService);
    private notifications = inject(NotificationService);
    private router = inject(Router);

    readonly dataspaces = signal<DataspaceResource[]>([]);
    readonly offers = signal<DiscoveredProduct[]>([]);
    readonly inputs = signal<InputRow[]>([]);
    readonly loadingOffers = signal(false);
    readonly saving = signal(false);
    dataspaceId: number | null = null;
    audience: string[] | null = [];
    spec: Record<string, any> = { category: 'INDUSTRIAL', ownProcessKgCo2ePerUnit: 0 };
    materials: MaterialLine[] = [];

    async ngOnInit(): Promise<void> {
        const user = this.auth.getRedlineUser();
        if (!user) return;
        const dataspaces = await firstValueFrom(this.dataspaceService.getParticipantDataspaces(user.providerId, user.tenantId, user.participantId));
        this.dataspaces.set(dataspaces);
        this.dataspaceId = dataspaces[0]?.id ?? null;
    }

    async loadOffers(): Promise<void> {
        this.loadingOffers.set(true);
        try {
            this.offers.set(await firstValueFrom(this.battery.discover('MATERIAL_DECLARATION')));
        } catch (e) {
            this.notifications.showError('Catalog request failed', (e as Error).message);
        } finally {
            this.loadingOffers.set(false);
        }
    }

    addInput(product: DiscoveredProduct): void {
        this.inputs.update(rows => [...rows, { product, quantity: 1, component: product.name ?? product.assetId }]);
    }

    removeInput(row: InputRow): void {
        this.inputs.update(rows => rows.filter(r => r !== row));
    }

    isSelected(product: DiscoveredProduct): boolean {
        return this.inputs().some(r => r.product.assetId === product.assetId);
    }

    async create(): Promise<void> {
        if (!this.dataspaceId) return;
        this.saving.set(true);
        const spec = { ...this.spec, materials: this.materials.filter(m => m.material.trim()), audience: this.audience ?? [] };
        const inputs = this.inputs().map(r => ({ component: r.component, providerDid: r.product.providerDid, assetId: r.product.assetId, quantity: r.quantity }));
        try {
            const created = await firstValueFrom(this.battery.createPassport(this.dataspaceId, spec, inputs, true));
            if (inputs.length) {
                await firstValueFrom(this.battery.sync(created.id));
            }
            this.notifications.showSuccess('Passport published', `${created.batteryId} is live.`);
            this.router.navigate(['/battery/products', created.id]);
        } catch (e) {
            this.notifications.showError('Not published', (e as Error).message);
        } finally {
            this.saving.set(false);
        }
    }
}
