import { Component, effect, inject, input, signal, untracked } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { toApiError } from '../../core/api.service';
import { INVOICE_STATUS_LABELS, InvoiceApi, OrderInvoice } from '../../core/api/invoice.api';
import { formatVnd } from '../../shared/money';

/** E-invoice of a paid order: request it, see its number and open the document. */
@Component({
  selector: 'app-invoice-panel',
  standalone: true,
  imports: [DatePipe, RouterLink],
  template: `
  @if (data(); as d) {
    @if (d.enabled || d.invoice) {
      <section class="card">
        <h2>Hóa đơn điện tử</h2>
        @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
        @if (d.invoice; as i) {
          <p><span class="badge">{{ labels[i.status] }}</span>
            @if (i.invoiceNo) { Ký hiệu <strong>{{ i.series }}</strong> số <strong>{{ i.invoiceNo }}</strong> · mã tra cứu {{ i.lookupCode }} }</p>
          <p class="muted small">{{ i.buyerType === 'COMPANY' ? i.companyName + ' – MST ' + i.taxCode : i.buyerName }} ·
            Tiền hàng {{ vnd(i.amountBeforeTax) }} + VAT {{ i.vatRate * 100 }}% {{ vnd(i.vatAmount) }} = <strong>{{ vnd(i.totalAmount) }}</strong></p>
          @if (i.status === 'FAILED') { <p class="error small">Phát hành lỗi: {{ i.failureReason }}. Bộ phận hỗ trợ sẽ phát hành lại.</p> }
          @if (i.status === 'CANCELLED') { <p class="muted small">Đã hủy {{ i.cancelledAt | date: 'dd/MM/yyyy' }}: {{ i.cancelReason }}</p> }
          @if (i.status === 'ISSUED' || i.status === 'CANCELLED') { <button class="btn btn-ghost" type="button" (click)="api.open(i.id)">Xem / in hóa đơn</button> }
        }
        @if (d.canRequest) {
          @if (d.hasProfile) {
            <button class="btn btn-primary" type="button" (click)="request()" [disabled]="busy()">Xuất hóa đơn cho đơn này</button>
          } @else {
            <p class="muted">Nhập thông tin xuất hóa đơn ở <a routerLink="/profile">Tài khoản</a> trước khi yêu cầu.</p>
          }
        } @else if (!d.invoice) { <p class="muted small">Có thể xuất hóa đơn sau khi đơn được thanh toán.</p> }
      </section>
    }
  }`,
  styles: [`.small{font-size:13px}`],
})
export class InvoicePanelComponent {
  protected readonly api = inject(InvoiceApi);
  readonly shipmentId = input.required<string>();
  protected readonly labels = INVOICE_STATUS_LABELS;
  protected readonly vnd = formatVnd;
  protected readonly data = signal<OrderInvoice | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);

  constructor() {
    effect(() => { const id = this.shipmentId(); untracked(() => this.api.forOrder(id).subscribe({ next: d => this.data.set(d), error: () => this.data.set(null) })); });
  }

  request(): void {
    this.busy.set(true); this.error.set(null);
    this.api.request(this.shipmentId()).subscribe({
      next: d => { this.busy.set(false); this.data.set(d); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
