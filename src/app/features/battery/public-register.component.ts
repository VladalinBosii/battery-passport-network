import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { CommonModule, DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { BatteryService } from '../../core/services/battery.service';
import { QrCodeComponent } from './components/qr-code.component';

/**
 * Public register of battery passports: what is printed on each battery anyway (Annex XIII point 1). Every entry
 * shows the QR code and links to the public passport page. No login; restricted data is never part of it.
 */
@Component({
    selector: 'app-public-register',
    standalone: true,
    imports: [CommonModule, RouterLink, DatePipe, QrCodeComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
    template: `
    <div class="bpn min-h-screen bg-gray-50 dark:bg-gray-900">
    <div class="max-w-6xl mx-auto p-4 md:p-8 bpn-stack">
      <header class="flex flex-wrap items-center justify-between gap-4">
        <div>
          <a routerLink="/" class="text-sm text-primary-700 dark:text-primary-300 hover:underline">← Battery Passport Network</a>
          <h1 class="text-2xl font-bold text-gray-900 dark:text-white mt-1">Public battery passports</h1>
          <p class="hint mt-1 max-w-3xl">Every battery on the market carries a QR code that opens its passport (Regulation (EU) 2023/1542,
            Art. 77 and Annex XIII point 1). Scan a code or open a passport to see what anyone may see; detailed composition, supply chain
            and state-of-health history stay with the companies that have a legitimate interest.</p>
        </div>
        <button class="btn-secondary" (click)="load()" [disabled]="loading()">Refresh</button>
      </header>

      <div class="flex flex-wrap gap-3 items-center">
        <input class="input max-w-sm" placeholder="Search battery ID, model, manufacturer..." [value]="query()"
               (input)="query.set($any($event.target).value)" aria-label="Search passports"/>
        @for (c of categories; track c.value) {
          <button class="text-sm px-3 py-1.5 rounded-full border"
                  [class]="category() === c.value ? 'bg-primary-600 text-white border-primary-600' : 'border-gray-300 dark:border-gray-600 text-gray-700 dark:text-gray-300'"
                  (click)="category.set(c.value)">{{ c.label }}</button>
        }
      </div>

      @if (error()) {
        <div class="card"><p class="text-sm text-red-700 dark:text-red-300">The passport register could not be loaded: {{ error() }}</p></div>
      } @else if (loading() && !passports().length) {
        <div class="card"><p class="empty">Loading passports...</p></div>
      } @else if (!visible().length) {
        <div class="card"><p class="empty">No passports published yet.</p></div>
      } @else {
        <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          @for (p of visible(); track p['id']) {
            <article class="card flex flex-col">
              <div class="flex items-start justify-between gap-2">
                <div>
                  <p class="text-xs font-semibold uppercase tracking-wide text-primary-700 dark:text-primary-300">{{ categoryLabel(p['category']) }}</p>
                  <h2 class="font-semibold text-gray-900 dark:text-white mt-1">{{ p['batteryId'] }}</h2>
                  <p class="text-sm text-gray-600 dark:text-gray-400">{{ p['batteryModel'] }}</p>
                </div>
                @if (p['status'] === 'REPURPOSED') { <span class="badge badge-warning">Second life</span> }
              </div>
              <div class="flex justify-center my-4">
                <a [routerLink]="['/p', p['id']]" [attr.aria-label]="'Open passport ' + p['batteryId']">
                  <app-qr-code [value]="pageUrl(p['id'])" [size]="150"/>
                </a>
              </div>
              <dl class="text-sm grid grid-cols-2 gap-x-3 gap-y-1 text-gray-600 dark:text-gray-400">
                <dt>Manufacturer</dt><dd class="text-gray-900 dark:text-white text-right">{{ p['manufacturer']?.['name'] || '-' }}</dd>
                <dt>Chemistry</dt><dd class="text-gray-900 dark:text-white text-right">{{ p['chemistry'] || '-' }}</dd>
                <dt>Made in</dt><dd class="text-gray-900 dark:text-white text-right">{{ p['manufacturingPlace'] || '-' }}</dd>
                <dt>Updated</dt><dd class="text-gray-900 dark:text-white text-right">{{ p['updatedAt'] | date:'mediumDate' }}</dd>
              </dl>
              <a [routerLink]="['/p', p['id']]" class="btn-primary mt-4 text-center">Open passport</a>
            </article>
          }
        </div>
      }
    </div>
    </div>
  `
})
export class PublicRegisterComponent implements OnInit {
    private battery = inject(BatteryService);

    readonly passports = signal<Record<string, any>[]>([]);
    readonly loading = signal(false);
    readonly error = signal<string | null>(null);
    readonly query = signal('');
    readonly category = signal<string | null>(null);
    readonly categories = [
        { label: 'All', value: null },
        { label: 'Industrial', value: 'INDUSTRIAL' },
        { label: 'Electric vehicle', value: 'EV' },
        { label: 'Second life', value: 'REPURPOSED' }
    ];

    readonly visible = computed(() => {
        const q = this.query().trim().toLowerCase();
        const c = this.category();
        return this.passports().filter(p => {
            if (c === 'REPURPOSED' ? p['status'] !== 'REPURPOSED' : c && p['category'] !== c) return false;
            if (!q) return true;
            return [p['batteryId'], p['batteryModel'], p['manufacturer']?.['name'], p['chemistry']]
                .some(v => String(v ?? '').toLowerCase().includes(q));
        });
    });

    ngOnInit(): void {
        this.load();
    }

    async load(): Promise<void> {
        this.loading.set(true);
        this.error.set(null);
        try {
            this.passports.set(await firstValueFrom(this.battery.getPublicRegister()));
        } catch (e) {
            this.error.set((e as Error).message);
        } finally {
            this.loading.set(false);
        }
    }

    pageUrl(id: string): string {
        return this.battery.publicPageUrl(id);
    }

    categoryLabel(category: string): string {
        return category === 'EV' ? 'Electric vehicle battery' : category === 'INDUSTRIAL' ? 'Industrial battery' : category === 'LMT' ? 'Light means of transport battery'
            : category ? category.charAt(0) + category.slice(1).toLowerCase() + ' battery' : 'Battery';
    }
}
