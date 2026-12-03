import { ChangeDetectionStrategy, Component, effect, input, signal } from '@angular/core';
import QRCode from 'qrcode';

/** QR code for the passport's public page, as required on the battery label (Art. 13). */
@Component({
    selector: 'app-qr-code',
    standalone: true,
    changeDetection: ChangeDetectionStrategy.OnPush,
    template: `
    @if (dataUrl()) {
      <img [src]="dataUrl()" [attr.width]="size()" [attr.height]="size()" [alt]="'QR code linking to ' + value()"
           class="rounded bg-white p-1 border border-gray-200"/>
    }
  `
})
export class QrCodeComponent {
    readonly value = input.required<string>();
    readonly size = input(140);
    readonly dataUrl = signal<string | null>(null);

    constructor() {
        effect(() => {
            const value = this.value();
            QRCode.toDataURL(value, { margin: 1, width: this.size() * 2, errorCorrectionLevel: 'M' })
                .then(url => this.dataUrl.set(url))
                .catch(() => this.dataUrl.set(null));
        });
    }
}
