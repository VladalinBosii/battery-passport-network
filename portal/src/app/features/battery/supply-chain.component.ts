import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AudiencePickerComponent } from './components/audience-picker.component';
import { firstValueFrom } from 'rxjs';
import { BatteryService } from '../../core/services/battery.service';
import { AuthService } from '../../core/services/auth.service';
import { DataspaceService } from '../../core/services/dataspace.service';
import { NotificationService } from '../../shared/services/notification.service';
import { DataspaceResource } from '../../core/models/dataspace.model';
import { DiscoveredProduct, InputSpec, MaterialLine, SubstanceLine } from '../../core/models/battery.model';

interface InputRow { product: DiscoveredProduct; quantity: number; component: string; }

/**
 * Suppliers publish a material declaration (UC2): their own process emissions, materials and substances, plus the
 * declarations of their own suppliers as inputs. Battery makers then link it to their passports.
 */
@Component({
    selector: 'app-supply-chain',
    standalone: true,
    imports: [CommonModule, FormsModule, RouterLink, AudiencePickerComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'bpn bpn-stack block p-4 md:p-8' },
    template: `
    <header>
      <p class="eyebrow">Supply chain</p>
      <h1 class="page-title">Publish a material declaration</h1>
      <p class="page-intro">Declare what you deliver once. Your customers' passports pull it over the dataspace and recalculate when you publish a new
        version. If you buy from suppliers in the network yourself, add their declarations as inputs: their figures roll up into yours.</p>
    </header>

    <section class="card">
      <h2 class="section-title">Product</h2>
      <div class="grid md:grid-cols-3 gap-4 mt-3">
        <label class="text-sm md:col-span-2">Component name *<input class="input mt-1" [(ngModel)]="component" placeholder="e.g. Press-hardened steel battery enclosure"/></label>
        <label class="text-sm">Dataspace
          <select class="input mt-1" [(ngModel)]="dataspaceId">
            @for (d of dataspaces(); track d.id) { <option [ngValue]="d.id">{{ d.name }}</option> }
          </select></label>
        <label class="text-sm">Unit
          <select class="input mt-1" [(ngModel)]="unit"><option value="piece">piece</option><option value="kg">kg</option></select></label>
        <label class="text-sm">Mass per unit (kg)<input class="input mt-1" type="number" min="0" step="0.001" [(ngModel)]="massKgPerUnit"/></label>
        <label class="text-sm">Own process kg CO₂e per unit *<input class="input mt-1" type="number" min="0" step="0.001" [(ngModel)]="ownCo2"/></label>
        <label class="text-sm">Production site<input class="input mt-1" [(ngModel)]="productionSite"/></label>
        <label class="text-sm">Steel route (if steel)<input class="input mt-1" [(ngModel)]="steelRoute" placeholder="e.g. EAF, 75 % scrap"/></label>
        <label class="text-sm">Methodology<input class="input mt-1" [(ngModel)]="methodology"/></label>
      </div>
    </section>

    <section class="card">
      <div class="flex items-center justify-between"><h2 class="section-title">Own materials per unit</h2>
        <button class="btn-secondary" (click)="materials.push({material: '', massKg: 0, recycledShare: 0})">Add material</button></div>
      <p class="hint">Only materials you add yourself. Materials from supplier inputs are added automatically.</p>
      @for (m of materials; track $index) {
        <div class="grid grid-cols-12 gap-2 mt-2 items-end">
          <label class="col-span-5 text-xs">Material<input class="input mt-1" [(ngModel)]="m.material"/></label>
          <label class="col-span-3 text-xs">kg<input class="input mt-1" type="number" min="0" step="0.001" [(ngModel)]="m.massKg"/></label>
          <label class="col-span-3 text-xs">Recycled share (0-1)<input class="input mt-1" type="number" min="0" max="1" step="0.01" [(ngModel)]="m.recycledShare"/></label>
          <button class="col-span-1 text-sm text-gray-500 hover:text-red-600" (click)="materials.splice($index, 1)" aria-label="Remove material">✕</button>
        </div>
      }
    </section>

    <section class="card">
      <div class="flex items-center justify-between"><h2 class="section-title">Substances of concern</h2>
        <button class="btn-secondary" (click)="substances.push({name: '', casNumber: '', concentrationPercent: 0})">Add substance</button></div>
      @for (s of substances; track $index) {
        <div class="grid grid-cols-12 gap-2 mt-2 items-end">
          <label class="col-span-5 text-xs">Substance<input class="input mt-1" [(ngModel)]="s.name"/></label>
          <label class="col-span-3 text-xs">CAS number<input class="input mt-1" [(ngModel)]="s.casNumber"/></label>
          <label class="col-span-3 text-xs">Concentration %<input class="input mt-1" type="number" min="0" step="0.001" [(ngModel)]="s.concentrationPercent"/></label>
          <button class="col-span-1 text-sm text-gray-500 hover:text-red-600" (click)="substances.splice($index, 1)" aria-label="Remove substance">✕</button>
        </div>
      }
    </section>

    <section class="card">
      <div class="flex items-center justify-between">
        <h2 class="section-title">Inputs from your suppliers</h2>
        <button class="btn-secondary" (click)="loadOffers()" [disabled]="loadingOffers()">{{ loadingOffers() ? 'Reading catalogs...' : 'Find declarations of my partners' }}</button>
      </div>
      @if (offers().length) {
        <ul class="mt-3 divide-y divide-gray-100 dark:divide-gray-700">
          @for (o of offers(); track o.assetId) {
            <li class="py-2 flex items-center justify-between gap-3">
              <div><p class="text-sm font-medium text-gray-900 dark:text-white">{{ o.name }}</p>
                <p class="hint">{{ o.providerName }} · {{ o.dataspace }}</p></div>
              @if (o.accessGranted) {
                <button class="btn-secondary" (click)="addInput(o)" [disabled]="isSelected(o)">{{ isSelected(o) ? 'Added' : 'Add as input' }}</button>
              } @else {
                <a routerLink="/battery/network" class="btn-secondary">Request access first</a>
              }
            </li>
          }
        </ul>
      }
      @for (row of inputs(); track row.product.assetId) {
        <div class="grid grid-cols-12 gap-2 mt-3 items-end">
          <label class="col-span-6 text-xs">Component<input class="input mt-1" [(ngModel)]="row.component"/></label>
          <label class="col-span-5 text-xs">Quantity per unit ({{ row.product.name }})<input class="input mt-1" type="number" min="0" step="0.01" [(ngModel)]="row.quantity"/></label>
          <button class="col-span-1 text-sm text-gray-500 hover:text-red-600" (click)="removeInput(row)" aria-label="Remove input">✕</button>
        </div>
      }
    </section>

    <app-audience-picker [dataspaceId]="dataspaceId" (audienceChange)="audience = $event"/>

    <div class="flex justify-end">
      <button class="btn-primary" (click)="publish()" [disabled]="publishing() || !component || ownCo2 === null || audience === null">
        {{ publishing() ? 'Publishing...' : 'Publish declaration' }}</button>
    </div>
  `
})
export class SupplyChainComponent implements OnInit {
    private battery = inject(BatteryService);
    private auth = inject(AuthService);
    private dataspaceService = inject(DataspaceService);
    private notifications = inject(NotificationService);
    private router = inject(Router);

    readonly dataspaces = signal<DataspaceResource[]>([]);
    readonly offers = signal<DiscoveredProduct[]>([]);
    readonly inputs = signal<InputRow[]>([]);
    readonly loadingOffers = signal(false);
    readonly publishing = signal(false);

    component = '';
    dataspaceId: number | null = null;
    unit = 'piece';
    massKgPerUnit: number | null = null;
    ownCo2: number | null = null;
    productionSite = '';
    steelRoute = '';
    methodology = 'ISO 14067:2018, cradle-to-gate';
    materials: MaterialLine[] = [];
    substances: SubstanceLine[] = [];
    audience: string[] | null = [];

    async ngOnInit(): Promise<void> {
        const user = this.auth.getRedlineUser();
        if (!user) return;
        const dataspaces = await firstValueFrom(this.dataspaceService.getParticipantDataspaces(user.providerId, user.tenantId, user.participantId));
        this.dataspaces.set(dataspaces);
        this.dataspaceId = (dataspaces.find(d => d.name === 'Battery-Industrial') ?? dataspaces[0])?.id ?? null;
    }

    async loadOffers(): Promise<void> {
        this.loadingOffers.set(true);
        try {
            this.offers.set(await firstValueFrom(this.battery.discover('MATERIAL_DECLARATION')));
            if (!this.offers().length) {
                this.notifications.showError('No declarations found', 'Your partners do not offer material declarations to you yet.');
            }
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

    async publish(): Promise<void> {
        if (!this.dataspaceId) {
            this.notifications.showError('No dataspace', 'Join a battery dataspace first.');
            return;
        }
        this.publishing.set(true);
        const spec: Record<string, any> = {
            component: this.component.trim(), unit: this.unit, massKgPerUnit: this.massKgPerUnit,
            ownProcessKgCo2ePerUnit: this.ownCo2, productionSite: this.productionSite || undefined,
            steelRoute: this.steelRoute || undefined, methodology: this.methodology, verification: 'Self-declared',
            materials: this.materials.filter(m => m.material.trim()),
            substancesOfConcern: this.substances.filter(s => s.name.trim()),
            audience: this.audience ?? []
        };
        const inputs: InputSpec[] = this.inputs().map(r => ({ component: r.component, providerDid: r.product.providerDid, assetId: r.product.assetId, quantity: r.quantity }));
        try {
            const created = await firstValueFrom(this.battery.createDeclaration(this.dataspaceId, spec, inputs));
            if (inputs.length) {
                await firstValueFrom(this.battery.sync(created.id));
            }
            this.notifications.showSuccess('Declaration published', this.audience?.length ? `${created.title} is now offered to the selected partners.` : `${created.title} is now offered to dataspace members.`);
            this.router.navigate(['/battery/products', created.id]);
        } catch (e) {
            this.notifications.showError('Not published', (e as Error).message);
        } finally {
            this.publishing.set(false);
        }
    }
}
