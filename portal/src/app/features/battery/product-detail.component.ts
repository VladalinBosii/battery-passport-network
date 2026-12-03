import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule, DatePipe, DecimalPipe } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { FormsModule } from '@angular/forms';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom, interval, startWith, switchMap, catchError, of } from 'rxjs';
import { BatteryService } from '../../core/services/battery.service';
import { NotificationService } from '../../shared/services/notification.service';
import { ProductDetail, SyncResult } from '../../core/models/battery.model';
import { PassportViewComponent } from './components/passport-view.component';
import { DeclarationViewComponent } from './components/declaration-view.component';
import { SohChartComponent } from './components/soh-chart.component';
import { QrCodeComponent } from './components/qr-code.component';

/** One own product: what was published, its supply chain inputs and, for batteries, the live state of health. */
@Component({
    selector: 'app-product-detail',
    standalone: true,
    imports: [CommonModule, RouterLink, FormsModule, DatePipe, DecimalPipe, PassportViewComponent, DeclarationViewComponent, SohChartComponent, QrCodeComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'bpn bpn-stack block p-4 md:p-8' },
    template: `
    <a routerLink="/battery" class="text-sm text-primary-700 dark:text-primary-300 hover:underline">← My battery data</a>

    @if (product(); as p) {
      <header class="flex flex-wrap items-start justify-between gap-4">
        <div>
          <p class="eyebrow">{{ kindLabel(p.kind) }} · version {{ p.publishedVersion }}</p>
          <h1 class="page-title">{{ p.batteryId || p.title }}</h1>
          <p class="mono mt-1">Asset {{ p.resourceId }} · published {{ p.lastPublishedAt | date:'medium' }}</p>
          <p class="hint mt-1">Visible to: {{ p.audience?.length ? p.audience!.length + ' selected partner' + (p.audience!.length > 1 ? 's' : '') : 'everyone in the dataspace' }}{{ p.kind !== 'MATERIAL_DECLARATION' ? ' with the legitimate-interest credential' : '' }}</p>
        </div>
        <div class="flex flex-wrap gap-2">
          @if (p.inputs.length) {
            <button class="btn-secondary" (click)="syncNow()" [disabled]="syncing()">{{ syncing() ? 'Fetching suppliers...' : 'Sync suppliers now' }}</button>
          }
        </div>
      </header>

      @if (lastSync(); as s) {
        <div class="card">
          <p class="text-sm text-gray-700 dark:text-gray-200">
            @if (s.republished) { New version {{ s.productVersion }} published. Changed: {{ s.changedInputs.join(', ') }}. }
            @else { No supplier declaration changed, version {{ s.productVersion }} stays current. }
          </p>
          @for (e of s.errors; track e) { <p class="text-sm text-red-700 dark:text-red-300 mt-1">{{ e }}</p> }
        </div>
      }

      @if (p.kind === 'PASSPORT') {
        <div class="grid lg:grid-cols-3 gap-4">
          <div class="lg:col-span-2 card">
            <app-soh-chart [readings]="p.readings || []" [threshold]="70" title="State of health (live, from the BMS)"/>
            <p class="hint mt-2">Refreshed every 10 seconds. Partners with a legitimate interest read the same series through an EDC contract.</p>
          </div>
          <div class="card flex flex-col items-center text-center gap-2">
            <p class="label">QR code on the battery label</p>
            <app-qr-code [value]="publicPage()" [size]="150"/>
            <a [href]="publicPage()" target="_blank" rel="noopener" class="text-sm font-medium text-primary-700 dark:text-primary-300 hover:underline">Open public passport</a>
            <p class="hint">Shows only Annex XIII point 1 data. No login needed.</p>
          </div>
        </div>
        <app-passport-view [doc]="p.content"/>
      } @else if (p.kind === 'MATERIAL_DECLARATION') {
        <section class="card">
          <h2 class="section-title">Update your own figures</h2>
          <p class="hint">Publishing a new version is all you do. Every downstream passport picks it up on its next sync, without files or emails.</p>
          <div class="grid sm:grid-cols-3 gap-4 mt-4">
            <label class="text-sm">Own process kg CO₂e per unit
              <input class="input mt-1" type="number" step="0.001" min="0" [(ngModel)]="ownCo2"/></label>
            <div class="sm:col-span-2 flex items-end">
              <button class="btn-primary" (click)="saveOwnFigures()" [disabled]="saving()">{{ saving() ? 'Publishing...' : 'Publish new version' }}</button>
            </div>
          </div>
        </section>
        <app-declaration-view [doc]="p.content"/>
      } @else {
        <div class="card"><app-soh-chart [readings]="p.readings || []"/></div>
      }

      @if (p.inputs.length) {
        <section class="card">
          <h2 class="section-title">Supplier inputs</h2>
          <table class="data-table mt-2">
            <thead><tr><th>Component</th><th>Supplier</th><th class="num">Quantity</th><th class="num">Declaration</th><th>Last sync</th><th>Status</th></tr></thead>
            <tbody>
              @for (i of p.inputs; track i.assetId) {
                <tr><td class="font-medium">{{ i.component }}</td><td class="mono">{{ shortDid(i.providerDid) }}</td>
                  <td class="num">{{ i.quantity | number:'1.0-2' }}</td><td class="num">v{{ i.lastVersion }}</td>
                  <td class="text-xs text-gray-500">{{ i.lastSyncedAt | date:'short' }}</td>
                  <td>@if (i.lastError) { <span class="badge badge-warning" [title]="i.lastError">error</span> } @else { <span class="text-xs text-primary-700 dark:text-primary-300">ok</span> }</td></tr>
              }
            </tbody>
          </table>
        </section>
      }
    } @else if (error()) {
      <div class="card"><p class="text-sm text-red-700 dark:text-red-300">{{ error() }}</p></div>
    } @else {
      <div class="card"><p class="empty">Loading...</p></div>
    }
  `
})
export class ProductDetailComponent implements OnInit {
    private battery = inject(BatteryService);
    private route = inject(ActivatedRoute);
    private notifications = inject(NotificationService);
    private destroyRef = inject(DestroyRef);

    readonly product = signal<ProductDetail | null>(null);
    readonly error = signal<string | null>(null);
    readonly syncing = signal(false);
    readonly saving = signal(false);
    readonly lastSync = signal<SyncResult | null>(null);
    readonly publicPage = computed(() => this.product() ? this.battery.publicPageUrl(this.product()!.resourceId) : '');
    ownCo2: number | null = null;
    private id = 0;

    ngOnInit(): void {
        this.id = Number(this.route.snapshot.paramMap.get('id'));
        interval(10_000).pipe(
            startWith(0),
            switchMap(() => this.battery.getProduct(this.id).pipe(catchError(e => {
                this.error.set((e as Error).message);
                return of(null);
            }))),
            takeUntilDestroyed(this.destroyRef)
        ).subscribe(p => {
            if (!p) return;
            if (this.ownCo2 === null) {
                this.ownCo2 = Number(p.spec?.['ownProcessKgCo2ePerUnit'] ?? 0);
            }
            this.product.set(p);
        });
    }

    async syncNow(): Promise<void> {
        this.syncing.set(true);
        try {
            const result = await firstValueFrom(this.battery.sync(this.id));
            this.lastSync.set(result.sync);
            this.product.set(await firstValueFrom(this.battery.getProduct(this.id)));
        } catch (e) {
            this.notifications.showError('Sync failed', (e as Error).message);
        } finally {
            this.syncing.set(false);
        }
    }

    async saveOwnFigures(): Promise<void> {
        if (this.ownCo2 === null || this.ownCo2 < 0) return;
        this.saving.set(true);
        try {
            const summary = await firstValueFrom(this.battery.updateSpec(this.id, { ownProcessKgCo2ePerUnit: this.ownCo2 }));
            this.notifications.showSuccess('Published', `Version ${summary.publishedVersion} is live for your customers.`);
            this.product.set(await firstValueFrom(this.battery.getProduct(this.id)));
        } catch (e) {
            this.notifications.showError('Not published', (e as Error).message);
        } finally {
            this.saving.set(false);
        }
    }

    kindLabel(kind: string): string {
        return kind === 'PASSPORT' ? 'Battery passport' : kind === 'MATERIAL_DECLARATION' ? 'Material declaration' : 'State-of-health stream';
    }

    shortDid(did: string): string {
        return did?.substring(did.lastIndexOf(':') + 1) ?? did;
    }
}
