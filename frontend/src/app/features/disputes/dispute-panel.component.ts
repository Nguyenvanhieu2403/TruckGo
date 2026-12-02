import { Component, OnInit, inject, input, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { DISPUTE_CATEGORY_LABELS, DISPUTE_STATUS_LABELS, Dispute, DisputeApi, DisputeCategory, Refund, UploadedPhoto } from '../../core/api/dispute.api';
import { toApiError } from '../../core/api.service';
import { SecureImageComponent } from '../../shared/secure-image.component';
import { formatVnd } from '../../shared/money';

/** Customer: complaints about the order (with evidence photos) and refunds received. */
@Component({
  selector: 'app-dispute-panel',
  standalone: true,
  imports: [DatePipe, FormsModule, SecureImageComponent],
  template: `
  <section class="card" aria-labelledby="dispute-title" data-testid="dispute-panel">
    <h2 id="dispute-title">Khiếu nại & hoàn tiền</h2>
    @for (r of refunds(); track r.id) {
      <div class="alert alert-success">Đã hoàn {{ vnd(r.amount) }} ({{ r.method === 'CASH' ? 'tiền mặt' : 'chuyển khoản' }}@if (r.reference) {, mã {{ r.reference }} }) ngày {{ r.createdAt | date: 'dd/MM/yyyy' }}: {{ r.reason }}</div>
    }
    @for (d of disputes(); track d.id) {
      <div class="dispute">
        <div class="actions-row" style="justify-content:space-between"><strong>{{ categoryLabels[d.category] }}</strong>
          <span class="badge" [class.badge--approved]="d.status === 'RESOLVED'" [class.badge--rejected]="d.status === 'REJECTED'" [class.badge--pending_review]="d.status === 'OPEN' || d.status === 'IN_REVIEW'">{{ statusLabels[d.status] }}</span></div>
        <p>{{ d.description }}</p>
        @if (d.attachmentIds.length) { <div class="doc-grid">@for (a of d.attachmentIds; track a) { <app-secure-img [src]="api.photoUrl(shipmentId(), a)" [zoom]="true" alt="Ảnh minh chứng" /> }</div> }
        <p class="muted small">Gửi {{ d.createdAt | date: 'HH:mm dd/MM/yyyy' }}</p>
        @if (d.resolution) { <p><strong>Kết quả:</strong> {{ d.resolution }}@if (d.refundAmount) { · hoàn {{ vnd(d.refundAmount) }} }</p> }
      </div>
    }
    @if (!hasOpen()) {
      @if (!open()) { <button type="button" class="btn btn-ghost" (click)="open.set(true)">Gửi khiếu nại</button> }
      @else {
        <div class="field"><label for="d-cat">Vấn đề</label>
          <select id="d-cat" [(ngModel)]="category">@for (c of categories; track c) { <option [value]="c">{{ categoryLabels[c] }}</option> }</select></div>
        <div class="field"><label for="d-desc">Mô tả chi tiết</label><textarea id="d-desc" rows="4" maxlength="2000" [(ngModel)]="description"></textarea>
          <span class="hint">Tối thiểu 10 ký tự. Nêu rõ thời điểm, hàng hóa, thiệt hại.</span></div>
        <div class="field"><label for="d-photo">Ảnh minh chứng (tối đa 5)</label>
          <input id="d-photo" type="file" accept="image/jpeg,image/png,image/webp" (change)="upload($event)" [disabled]="uploading() || photos().length >= 5" />
          @if (photos().length) { <span class="muted small">Đã đính kèm {{ photos().length }} ảnh</span> }</div>
        @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
        <div class="actions-row">
          <button type="button" class="btn btn-primary" (click)="submit()" [disabled]="busy() || uploading()">Gửi khiếu nại</button>
          <button type="button" class="btn btn-ghost" (click)="open.set(false)">Hủy</button>
        </div>
      }
    }
  </section>`,
  styles: [`.dispute{border-top:1px solid var(--tg-line);padding:12px 0}.small{font-size:12px}`],
})
export class DisputePanelComponent implements OnInit {
  readonly shipmentId = input.required<string>();
  protected readonly api = inject(DisputeApi);
  protected readonly disputes = signal<Dispute[]>([]);
  protected readonly refunds = signal<Refund[]>([]);
  protected readonly photos = signal<UploadedPhoto[]>([]);
  protected readonly open = signal(false);
  protected readonly busy = signal(false);
  protected readonly uploading = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly categoryLabels = DISPUTE_CATEGORY_LABELS;
  protected readonly statusLabels = DISPUTE_STATUS_LABELS;
  protected readonly categories = Object.keys(DISPUTE_CATEGORY_LABELS) as DisputeCategory[];
  protected readonly vnd = formatVnd;
  protected category: DisputeCategory = 'DAMAGED_GOODS';
  protected description = '';

  ngOnInit(): void { this.load(); }

  hasOpen(): boolean { return this.disputes().some(d => d.status === 'OPEN' || d.status === 'IN_REVIEW'); }

  load(): void {
    this.api.list(this.shipmentId()).subscribe({ next: d => this.disputes.set(d), error: () => this.disputes.set([]) });
    this.api.refunds(this.shipmentId()).subscribe({ next: r => this.refunds.set(r), error: () => this.refunds.set([]) });
  }

  upload(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) return;
    this.uploading.set(true);
    this.api.uploadPhoto(this.shipmentId(), file).subscribe({
      next: p => { this.photos.update(l => [...l, p]); this.uploading.set(false); },
      error: (e: unknown) => { const err = toApiError(e); this.error.set(err.fieldErrors['file'] ?? err.message); this.uploading.set(false); },
    });
  }

  submit(): void {
    if (this.description.trim().length < 10) { this.error.set('Mô tả tối thiểu 10 ký tự'); return; }
    this.busy.set(true);
    this.error.set(null);
    this.api.create(this.shipmentId(), { category: this.category, description: this.description.trim(), attachments: this.photos().map(p => p.id) }).subscribe({
      next: d => { this.disputes.update(l => [d, ...l]); this.open.set(false); this.description = ''; this.photos.set([]); this.busy.set(false); },
      error: (e: unknown) => { this.error.set(toApiError(e).message); this.busy.set(false); },
    });
  }
}
