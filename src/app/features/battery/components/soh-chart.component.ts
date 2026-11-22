import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, afterNextRender, computed, inject, input, signal } from '@angular/core';
import { CommonModule, DatePipe, DecimalPipe } from '@angular/common';
import { SohReading } from '../../../core/models/battery.model';

/**
 * State-of-health over time: one series, so no legend; the title names it. Thin 2px line, recessive grid,
 * a dashed neutral reference line for the repurposing threshold, crosshair + tooltip on hover and a table view.
 */
@Component({
    selector: 'app-soh-chart',
    standalone: true,
    imports: [CommonModule, DatePipe, DecimalPipe],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'block' },
    template: `
    <div class="soh-chart">
      <div class="flex items-center justify-between mb-2">
        <h4 class="text-sm font-semibold text-gray-900 dark:text-white">{{ title() }}</h4>
        <button type="button" (click)="showTable.set(!showTable())"
                class="text-xs font-medium text-primary-700 dark:text-primary-300 hover:underline">
          {{ showTable() ? 'Show chart' : 'Show table' }}
        </button>
      </div>

      @if (points().length < 2) {
        <p class="text-sm text-gray-500 dark:text-gray-400 py-8 text-center">Waiting for readings from the battery management system...</p>
      } @else if (!showTable()) {
        <div class="relative" (mouseleave)="hover.set(null)">
          <svg [attr.viewBox]="'0 0 ' + W + ' ' + H" [attr.width]="W" [attr.height]="H" class="block" role="img"
               [attr.aria-label]="title() + ': from ' + (first().stateOfHealth | number:'1.1-1') + ' % to ' + (last().stateOfHealth | number:'1.1-1') + ' %'"
               (mousemove)="onMove($event)">
            <!-- grid + y labels -->
            @for (t of yTicks(); track t) {
              <line [attr.x1]="PAD_L" [attr.x2]="W - PAD_R" [attr.y1]="y(t)" [attr.y2]="y(t)" class="grid"/>
              <text [attr.x]="PAD_L - 6" [attr.y]="y(t) + 4" text-anchor="end" class="axis-label">{{ t }} %</text>
            }
            <!-- threshold -->
            @if (threshold() !== null && threshold()! >= yMin() && threshold()! <= yMax()) {
              <line [attr.x1]="PAD_L" [attr.x2]="W - PAD_R" [attr.y1]="y(threshold()!)" [attr.y2]="y(threshold()!)" class="threshold"/>
              <text [attr.x]="W - PAD_R" [attr.y]="y(threshold()!) - 5" text-anchor="end" class="axis-label">Repurposing minimum {{ threshold() }} %</text>
            }
            <!-- x labels -->
            <text [attr.x]="PAD_L" [attr.y]="H - 6" class="axis-label">{{ first().timestamp | date:'HH:mm' }}</text>
            <text [attr.x]="W - PAD_R" [attr.y]="H - 6" text-anchor="end" class="axis-label">{{ last().timestamp | date:'HH:mm' }}</text>
            <!-- line -->
            <path [attr.d]="path()" class="line"/>
            <!-- events -->
            @for (e of events(); track e.timestamp) {
              <circle [attr.cx]="x(e.timestamp)" [attr.cy]="y(e.stateOfHealth)" r="4.5" class="event"/>
            }
            <!-- latest point, direct label -->
            <circle [attr.cx]="x(last()!.timestamp)" [attr.cy]="y(last()!.stateOfHealth)" r="4" class="point"/>
            <!-- crosshair -->
            @if (hover(); as h) {
              <line [attr.x1]="x(h.timestamp)" [attr.x2]="x(h.timestamp)" [attr.y1]="PAD_T" [attr.y2]="H - PAD_B" class="crosshair"/>
              <circle [attr.cx]="x(h.timestamp)" [attr.cy]="y(h.stateOfHealth)" r="4" class="point"/>
            }
          </svg>
          @if (hover(); as h) {
            <div class="tooltip" [style.left.%]="(x(h.timestamp) / W) * 100" [style.top.px]="4">
              <div class="font-semibold">{{ h.stateOfHealth | number:'1.2-2' }} % SoH</div>
              <div>{{ h.capacityAh | number:'1.1-1' }} Ah · {{ h.cycleCount }} cycles · {{ h.temperatureC | number:'1.0-1' }} °C</div>
              @if (h.event) { <div class="font-medium">Event: {{ h.event }}</div> }
              <div class="opacity-70">{{ h.timestamp | date:'medium' }}</div>
            </div>
          }
        </div>
      } @else {
        <div class="max-h-64 overflow-y-auto border border-gray-200 dark:border-gray-700 rounded">
          <table class="min-w-full text-xs">
            <thead class="bg-gray-50 dark:bg-gray-800 sticky top-0">
              <tr>
                <th class="px-3 py-2 text-left font-medium text-gray-600 dark:text-gray-300">Time</th>
                <th class="px-3 py-2 text-right font-medium text-gray-600 dark:text-gray-300">SoH %</th>
                <th class="px-3 py-2 text-right font-medium text-gray-600 dark:text-gray-300">Capacity Ah</th>
                <th class="px-3 py-2 text-right font-medium text-gray-600 dark:text-gray-300">Cycles</th>
                <th class="px-3 py-2 text-right font-medium text-gray-600 dark:text-gray-300">°C</th>
                <th class="px-3 py-2 text-left font-medium text-gray-600 dark:text-gray-300">Event</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-gray-100 dark:divide-gray-700">
              @for (r of reversed(); track r.timestamp) {
                <tr class="text-gray-800 dark:text-gray-200">
                  <td class="px-3 py-1.5">{{ r.timestamp | date:'short' }}</td>
                  <td class="px-3 py-1.5 text-right tabular-nums">{{ r.stateOfHealth | number:'1.2-2' }}</td>
                  <td class="px-3 py-1.5 text-right tabular-nums">{{ r.capacityAh | number:'1.1-1' }}</td>
                  <td class="px-3 py-1.5 text-right tabular-nums">{{ r.cycleCount }}</td>
                  <td class="px-3 py-1.5 text-right tabular-nums">{{ r.temperatureC | number:'1.0-1' }}</td>
                  <td class="px-3 py-1.5">{{ r.event || '' }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    </div>
  `,
    styles: [`
    .soh-chart { --series: #047857; --grid: #e5e7eb; --ink-muted: #6b7280; --ref: #9ca3af; }
    :host-context(.dark) .soh-chart { --series: #34d399; --grid: #374151; --ink-muted: #9ca3af; --ref: #6b7280; }
    .grid { stroke: var(--grid); stroke-width: 1; }
    .axis-label { fill: var(--ink-muted); font-size: 11px; }
    .threshold { stroke: var(--ref); stroke-width: 1.5; stroke-dasharray: 5 4; }
    .line { fill: none; stroke: var(--series); stroke-width: 2; stroke-linejoin: round; stroke-linecap: round; }
    .point { fill: var(--series); stroke: white; stroke-width: 2; }
    .event { fill: white; stroke: var(--ink-muted); stroke-width: 2; }
    .crosshair { stroke: var(--ink-muted); stroke-width: 1; stroke-dasharray: 2 3; }
    .tooltip { position: absolute; transform: translateX(-50%); pointer-events: none; white-space: nowrap;
      background: rgba(17, 24, 39, 0.92); color: white; font-size: 11px; line-height: 1.4; padding: 6px 8px; border-radius: 6px; }
  `]
})
export class SohChartComponent {
    readonly readings = input<SohReading[]>([]);
    readonly threshold = input<number | null>(70);
    readonly title = input('State of health');

    /** drawing width follows the rendered width, so text and strokes keep their real pixel size */
    private readonly width = signal(640);
    get W(): number { return this.width(); }
    readonly H = 240;
    readonly PAD_L = 44;
    readonly PAD_R = 12;
    readonly PAD_T = 12;
    readonly PAD_B = 22;

    readonly showTable = signal(false);

    constructor() {
        const host = inject(ElementRef<HTMLElement>);
        const destroyRef = inject(DestroyRef);
        afterNextRender(() => {
            const observer = new ResizeObserver(entries => {
                const w = Math.round(entries[0]?.contentRect.width ?? 0);
                if (w > 200) this.width.set(w);
            });
            observer.observe(host.nativeElement);
            destroyRef.onDestroy(() => observer.disconnect());
        });
    }
    readonly hover = signal<SohReading | null>(null);

    readonly points = computed(() => [...(this.readings() ?? [])].sort((a, b) => a.timestamp - b.timestamp));
    readonly reversed = computed(() => [...this.points()].reverse());
    readonly first = computed(() => this.points()[0]);
    readonly last = computed(() => this.points()[this.points().length - 1]);
    readonly events = computed(() => this.points().filter(p => !!p.event));

    readonly yMin = computed(() => {
        const min = Math.min(...this.points().map(p => p.stateOfHealth), this.threshold() ?? 100);
        return Math.max(0, Math.floor((min - 2) / 5) * 5);
    });
    readonly yMax = computed(() => {
        const max = Math.max(...this.points().map(p => p.stateOfHealth));
        return Math.min(100, Math.ceil((max + 1) / 5) * 5);
    });
    readonly yTicks = computed(() => {
        const ticks: number[] = [];
        const step = this.yMax() - this.yMin() > 20 ? 10 : 5;
        for (let t = this.yMin(); t <= this.yMax(); t += step) ticks.push(t);
        return ticks;
    });
    readonly path = computed(() => {
        this.width(); // redraw on resize
        return this.points()
            .map((p, i) => `${i === 0 ? 'M' : 'L'}${this.x(p.timestamp).toFixed(1)},${this.y(p.stateOfHealth).toFixed(1)}`)
            .join(' ');
    });

    x(timestamp: number): number {
        const pts = this.points();
        const t0 = pts[0]?.timestamp ?? 0;
        const t1 = pts[pts.length - 1]?.timestamp ?? 1;
        const span = Math.max(1, t1 - t0);
        return this.PAD_L + ((timestamp - t0) / span) * (this.W - this.PAD_L - this.PAD_R);
    }

    y(value: number): number {
        const span = Math.max(1, this.yMax() - this.yMin());
        return this.PAD_T + (1 - (value - this.yMin()) / span) * (this.H - this.PAD_T - this.PAD_B);
    }

    onMove(event: MouseEvent): void {
        const svg = event.currentTarget as SVGSVGElement;
        const rect = svg.getBoundingClientRect();
        const xView = ((event.clientX - rect.left) / rect.width) * this.W;
        let nearest: SohReading | null = null;
        let best = Infinity;
        for (const p of this.points()) {
            const d = Math.abs(this.x(p.timestamp) - xView);
            if (d < best) { best = d; nearest = p; }
        }
        this.hover.set(nearest);
    }
}
