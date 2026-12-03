import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { CommonModule, DatePipe, DecimalPipe } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { interval, startWith, switchMap, catchError, of, firstValueFrom } from 'rxjs';
import { BatteryService } from '../../core/services/battery.service';
import { RemoteData, SohReading } from '../../core/models/battery.model';
import { PassportViewComponent } from './components/passport-view.component';
import { DeclarationViewComponent } from './components/declaration-view.component';
import { SohChartComponent } from './components/soh-chart.component';

/**
 * A partner's data product, fetched over the dataspace. For a state-of-health stream (UC3) only new readings are
 * requested every 10 seconds, using the agreement and token Redline keeps for this asset.
 */
@Component({
    selector: 'app-remote-view',
    standalone: true,
    imports: [CommonModule, RouterLink, DatePipe, DecimalPipe, PassportViewComponent, DeclarationViewComponent, SohChartComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'bpn bpn-stack block p-4 md:p-8' },
    template: `
    <a routerLink="/battery/network" class="text-sm text-primary-700 dark:text-primary-300 hover:underline">← Partners' battery data</a>
    <header>
      <p class="eyebrow">From {{ providerName() }} · over the dataspace</p>
      <h1 class="page-title">{{ name() }}</h1>
      @if (data(); as d) { <p class="mono mt-1">Asset {{ assetId }} · version {{ d.version }} · contract and token handled automatically</p> }
    </header>

    @if (error()) {
      <div class="card"><p class="text-sm text-red-700 dark:text-red-300">{{ error() }}</p></div>
    } @else if (!data()) {
      <div class="card"><p class="empty">Negotiating a contract and starting the transfer...</p></div>
    } @else if (kind === 'SOH_STREAM') {
      <section class="grid grid-cols-2 md:grid-cols-4 gap-4">
        <div class="tile"><p class="label">State of health</p><p class="tile-value">{{ latest()?.stateOfHealth | number:'1.2-2' }} <span class="unit">%</span></p></div>
        <div class="tile"><p class="label">Capacity</p><p class="tile-value">{{ latest()?.capacityAh | number:'1.1-1' }} <span class="unit">Ah</span></p></div>
        <div class="tile"><p class="label">Cycles</p><p class="tile-value">{{ latest()?.cycleCount }}</p></div>
        <div class="tile"><p class="label">Last reading</p><p class="tile-value text-base">{{ latest()?.timestamp | date:'mediumTime' }}</p>
          <p class="hint">{{ readings().length }} readings received</p></div>
      </section>
      <section class="card">
        <app-soh-chart [readings]="readings()" [threshold]="70" [title]="'State of health of ' + (data()?.content?.['batteryId'] || name())"/>
      </section>
    } @else if (kind === 'PASSPORT') {
      <app-passport-view [doc]="data()!.content"/>
    } @else {
      <app-declaration-view [doc]="data()!.content"/>
    }
  `
})
export class RemoteViewComponent implements OnInit {
    private battery = inject(BatteryService);
    private route = inject(ActivatedRoute);
    private destroyRef = inject(DestroyRef);

    readonly data = signal<RemoteData | null>(null);
    readonly readings = signal<SohReading[]>([]);
    readonly latest = signal<SohReading | null>(null);
    readonly error = signal<string | null>(null);
    readonly name = signal('');
    readonly providerName = signal('');
    assetId = '';
    kind = 'PASSPORT';
    private providerDid = '';

    ngOnInit(): void {
        this.assetId = this.route.snapshot.paramMap.get('assetId') ?? '';
        const query = this.route.snapshot.queryParamMap;
        this.providerDid = query.get('providerDid') ?? '';
        this.kind = query.get('kind') ?? 'PASSPORT';
        this.name.set(query.get('name') ?? this.assetId);
        this.providerName.set(this.providerDid.substring(this.providerDid.lastIndexOf(':') + 1));

        if (this.kind !== 'SOH_STREAM') {
            firstValueFrom(this.battery.fetchRemote(this.assetId, this.providerDid))
                .then(d => this.data.set(d))
                .catch(e => this.error.set((e as Error).message));
            return;
        }

        interval(10_000).pipe(
            startWith(0),
            switchMap(() => {
                const known = this.readings();
                const since = known.length ? known[known.length - 1].timestamp : 0;
                return this.battery.fetchRemote(this.assetId, this.providerDid, since, since ? 200 : 500).pipe(
                    catchError(e => { this.error.set((e as Error).message); return of(null); }));
            }),
            takeUntilDestroyed(this.destroyRef)
        ).subscribe(d => {
            if (!d) return;
            this.error.set(null);
            this.data.set(d);
            const fresh = d.readings ?? [];
            if (fresh.length) {
                this.readings.update(r => [...r, ...fresh].slice(-1000));
            }
            this.latest.set(d.latest ?? this.readings()[this.readings().length - 1] ?? null);
        });
    }
}
