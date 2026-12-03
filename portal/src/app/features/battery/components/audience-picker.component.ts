import { ChangeDetectionStrategy, Component, EventEmitter, Input, OnChanges, Output, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { firstValueFrom } from 'rxjs';
import { BatteryService } from '../../../core/services/battery.service';
import { Partner } from '../../../core/models/battery.model';

/**
 * Who may see a data product: every member of the dataspace (with the credentials the product requires anyway),
 * or only selected partners. Emits the selected partner DIDs; an empty list means the whole dataspace, and null
 * means "selected partners" was chosen without picking any (not publishable yet).
 */
@Component({
    selector: 'app-audience-picker',
    standalone: true,
    imports: [CommonModule],
    changeDetection: ChangeDetectionStrategy.OnPush,
    template: `
    <section class="card">
      <h2 class="section-title">Who can see this</h2>
      <div class="mt-3 space-y-2">
        <label class="flex items-center gap-2 text-sm">
          <input type="radio" name="audience-mode" [checked]="!restricted()" (change)="setRestricted(false)"/>
          Everyone in the dataspace{{ note ? ' (' + note + ')' : '' }}
        </label>
        <label class="flex items-center gap-2 text-sm">
          <input type="radio" name="audience-mode" [checked]="restricted()" (change)="setRestricted(true)"/>
          Only selected partners
        </label>
      </div>
      @if (restricted()) {
        <div class="mt-3 pl-6">
          @if (loading()) {
            <p class="hint">Loading partners...</p>
          } @else if (!partners().length) {
            <p class="text-sm text-amber-700 dark:text-amber-300">You have no partners in this dataspace yet. Add them under Partners.</p>
          } @else {
            @for (p of partners(); track p.did) {
              <label class="flex items-center gap-2 text-sm py-1">
                <input type="checkbox" class="rounded" [checked]="selected().has(p.did)" (change)="toggle(p.did)"/>
                {{ p.nickname || p.did }}
              </label>
            }
          }
          <p class="hint mt-2">Other members do not see it in their catalog and cannot request access.</p>
        </div>
      }
    </section>
  `
})
export class AudiencePickerComponent implements OnChanges {
    private battery = inject(BatteryService);

    /** Dataspace the product is published in; partners are listed per dataspace. */
    @Input() dataspaceId: number | null = null;
    /** Extra wording for the "everyone" option, e.g. which credential is still required. */
    @Input() note = '';
    @Output() audienceChange = new EventEmitter<string[] | null>();

    readonly partners = signal<Partner[]>([]);
    readonly selected = signal<Set<string>>(new Set());
    readonly restricted = signal(false);
    readonly loading = signal(false);

    async ngOnChanges(): Promise<void> {
        this.selected.set(new Set());
        this.emit();
        if (!this.dataspaceId) {
            this.partners.set([]);
            return;
        }
        this.loading.set(true);
        try {
            this.partners.set(await firstValueFrom(this.battery.partners(this.dataspaceId)));
        } catch {
            this.partners.set([]);
        } finally {
            this.loading.set(false);
        }
    }

    setRestricted(value: boolean): void {
        this.restricted.set(value);
        this.emit();
    }

    toggle(did: string): void {
        const next = new Set(this.selected());
        next.has(did) ? next.delete(did) : next.add(did);
        this.selected.set(next);
        this.emit();
    }

    private emit(): void {
        if (!this.restricted()) {
            this.audienceChange.emit([]);
        } else {
            this.audienceChange.emit(this.selected().size ? [...this.selected()] : null);
        }
    }
}
