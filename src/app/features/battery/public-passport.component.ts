import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule, DatePipe } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { BatteryService } from '../../core/services/battery.service';
import { PassportViewComponent } from './components/passport-view.component';
import { QrCodeComponent } from './components/qr-code.component';

/** The page behind the QR code on the battery: public data only (Annex XIII point 1), no login. */
@Component({
    selector: 'app-public-passport',
    standalone: true,
    imports: [CommonModule, DatePipe, RouterLink, PassportViewComponent, QrCodeComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'bpn block min-h-screen bg-gray-50 dark:bg-gray-900' },
    template: `
    <div class="max-w-5xl mx-auto p-4 md:p-8 bpn-stack">
      <a routerLink="/passports" class="text-sm text-primary-700 dark:text-primary-300 hover:underline">← All battery passports</a>
      <header class="flex items-center justify-between gap-4">
        <div class="flex items-center gap-3">
          <svg viewBox="0 0 100 100" class="w-9 h-9" aria-hidden="true">
            <rect width="100" height="100" rx="22" fill="var(--primary, #047857)"/>
            <rect x="22" y="30" width="50" height="40" rx="7" fill="none" stroke="white" stroke-width="6"/>
            <rect x="74" y="42" width="6" height="16" rx="2" fill="white"/>
            <path d="M50 36 L38 52 H48 L44 64 L58 47 H48 Z" fill="white"/>
          </svg>
          <div><p class="text-sm font-bold text-gray-900 dark:text-white">EU Battery Passport</p>
            <p class="text-xs text-gray-500 dark:text-gray-400">Regulation (EU) 2023/1542 · public information</p></div>
        </div>
        @if (url()) { <app-qr-code [value]="url()" [size]="72"/> }
      </header>

      @if (error()) {
        <div class="card"><p class="text-sm text-red-700 dark:text-red-300">This passport could not be found or is not published.</p></div>
      } @else if (doc()) {
        <app-passport-view [doc]="{ public: doc() }"/>
        <p class="hint text-center">Version {{ doc()?.['version'] }} · updated {{ doc()?.['updatedAt'] | date:'medium' }}</p>
      } @else {
        <div class="card"><p class="empty">Loading passport...</p></div>
      }
    </div>
  `
})
export class PublicPassportComponent implements OnInit {
    private battery = inject(BatteryService);
    private route = inject(ActivatedRoute);
    readonly doc = signal<Record<string, any> | null>(null);
    readonly error = signal(false);
    readonly url = signal('');

    async ngOnInit(): Promise<void> {
        const id = this.route.snapshot.paramMap.get('id') ?? '';
        this.url.set(this.battery.publicPageUrl(id));
        try {
            this.doc.set(await firstValueFrom(this.battery.getPublicPassport(id)));
        } catch {
            this.error.set(true);
        }
    }
}
