import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Observable } from 'rxjs';
import { toApiError } from '../../core/api.service';
import { INVOICE_STATUS_LABELS, Invoice, InvoiceApi, InvoiceStatus } from '../../core/api/invoice.api';
import { formatVnd } from '../../shared/money';

/** All e-invoices: retry failed ones, cancel issued ones (e.g. after a full refund), open documents. */
@Component({
  selector: 'app-admin-invoices',
  standalone: true,
  imports: [DatePipe, FormsModule],
  template: `
  <main class="container">
    <div class="page-head"><div><div class="kicker">Quản trị</div><h1>Hóa đơn điện tử</h1></div></div>
    <div class="segmented" role="tablist">
      @for (t of tabs; track t) { <button type="button" role="tab" [class.active]="status() === t" (click)="select(t)">{{ t ? labels[t] : 'Tất cả' }}</button> }
    </div>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (saved()) { <div class="alert alert-success" role="status">{{ saved() }}</div> }
    <div class="card table-card"><table class="table">
      <thead><tr><th>Đơn</th><th>Người mua</th><th>Số HĐ</th><th>Tổng tiền</th><th>Trạng thái</th><th></th></tr></thead>
      <tbody>
        @for (i of rows(); track i.id) {
          <tr>
            <td>{{ i.shipmentCode }}<div class="muted small">{{ i.createdAt | date: 'HH:mm dd/MM/yyyy' }}</div></td>
            <td>{{ i.buyerType === 'COMPANY' ? i.companyName : i.buyerName }} @if (i.taxCode) { <div class="muted small">MST {{ i.taxCode }}</div> }</td>
            <td>{{ i.series }} {{ i.invoiceNo }}</td>
            <td>{{ vnd(i.totalAmount) }}</td>
            <td><span class="badge">{{ labels[i.status] }}</span> @if (i.failureReason) { <div class="error small">{{ i.failureReason }}</div> }
              @if (i.cancelReason) { <div class="muted small">{{ i.cancelReason }}</div> }</td>
            <td class="act">
              @if (i.status === 'ISSUED' || i.status === 'CANCELLED') { <button class="btn btn-ghost" type="button" (click)="api.open(i.id)">Xem</button> }
              @if (i.status === 'FAILED') { <button class="btn btn-primary" type="button" (click)="retry(i)" [disabled]="busy()">Phát hành lại</button> }
              @if (i.status !== 'CANCELLED') {
                <input [(ngModel)]="reasons[i.id]" placeholder="Lý do hủy" [attr.aria-label]="'Lý do hủy hóa đơn ' + (i.invoiceNo ?? '')" />
                <button class="btn btn-ghost" type="button" (click)="cancel(i)" [disabled]="busy() || !reasons[i.id]?.trim()">Hủy</button>
              }
            </td>
          </tr>
        } @empty { <tr><td colspan="6" class="muted">Không có hóa đơn.</td></tr> }
      </tbody>
    </table></div>
  </main>`,
  styles: [`.small{font-size:12px}.act{display:flex;gap:6px;flex-wrap:wrap;align-items:center}.act input{min-width:120px}.segmented{margin-bottom:12px;flex-wrap:wrap}`],
})
export class AdminInvoicesComponent implements OnInit {
  protected readonly api = inject(InvoiceApi);
  protected readonly tabs: (InvoiceStatus | '')[] = ['', 'ISSUED', 'FAILED', 'PENDING', 'CANCELLED'];
  protected readonly labels = INVOICE_STATUS_LABELS;
  protected readonly vnd = formatVnd;
  protected readonly status = signal<InvoiceStatus | ''>('');
  protected readonly rows = signal<Invoice[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly saved = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected reasons: Record<string, string> = {};

  ngOnInit(): void { this.load(); }
  select(s: InvoiceStatus | ''): void { this.status.set(s); this.load(); }
  load(): void { this.api.list(this.status()).subscribe({ next: p => this.rows.set(p.items), error: (e: unknown) => this.error.set(toApiError(e).message) }); }
  retry(i: Invoice): void { this.run(this.api.retry(i.id), 'Đã gửi phát hành lại.'); }
  cancel(i: Invoice): void { this.run(this.api.cancel(i.id, this.reasons[i.id].trim()), 'Đã hủy hóa đơn.'); }

  private run(req: Observable<unknown>, message: string): void {
    this.busy.set(true); this.error.set(null); this.saved.set(null);
    req.subscribe({
      next: () => { this.busy.set(false); this.saved.set(message); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
