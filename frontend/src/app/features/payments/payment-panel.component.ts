import { Component, OnInit, inject, input, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { PAYMENT_METHOD_LABELS, PAYMENT_STATUS_LABELS, Payment, PaymentApi } from '../../core/api/payment.api';
import { toApiError } from '../../core/api.service';
import { formatVnd } from '../../shared/money';
import { ToastService } from '../../shared/toast.service';

/** Customer side of paying a completed order: cash to the driver, or a bank transfer reported for admin confirmation. */
@Component({
  selector: 'app-payment-panel',
  standalone: true,
  imports: [DatePipe, FormsModule],
  template: `
  <section class="card" aria-labelledby="payment-title">
    <h2 id="payment-title">Thanh toán</h2>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (payment(); as p) {
      <dl class="dl compact">
        <dt>Số tiền</dt><dd><strong>{{ vnd(p.amount) }}</strong></dd>
        <dt>Trạng thái</dt><dd><span class="badge" [class.badge--approved]="p.status === 'PAID'" [class.badge--pending_review]="p.status !== 'PAID'">{{ statusLabels[p.status] }}</span></dd>
        @if (p.method) { <dt>Hình thức</dt><dd>{{ methodLabels[p.method] }}</dd> }
        @if (p.transferReference) { <dt>Mã giao dịch</dt><dd>{{ p.transferReference }}</dd> }
        @if (p.paidAt) { <dt>Thanh toán lúc</dt><dd>{{ p.paidAt | date: 'HH:mm dd/MM/yyyy' }}</dd> }
        @if (p.refundedAmount) { <dt>Đã hoàn</dt><dd>{{ vnd(p.refundedAmount) }}</dd> }
      </dl>
      @if (p.status === 'PENDING') {
        @if (p.rejectionReason) { <div class="alert alert-warn" style="margin-top:12px">Chuyển khoản trước chưa được xác nhận: {{ p.rejectionReason }}</div> }
        @if (onlineEnabled()) {
          <p style="margin:14px 0 6px"><strong>Thanh toán trực tuyến:</strong> thẻ ATM, thẻ quốc tế, QR ngân hàng qua VNPay.</p>
          <button class="btn btn-primary" type="button" (click)="payOnline(p)" [disabled]="busy()">Thanh toán qua VNPay</button>
        }
        <p style="margin:14px 0 6px"><strong>Trả tiền mặt:</strong> đưa tài xế {{ vnd(p.amount) }}; tài xế sẽ xác nhận trong ứng dụng.</p>
        @if (p.bank; as b) {
          <p style="margin:14px 0 6px"><strong>Hoặc chuyển khoản:</strong></p>
          <dl class="dl compact">
            <dt>Ngân hàng</dt><dd>{{ b.bankName || '—' }}</dd>
            <dt>Số tài khoản</dt><dd>{{ b.accountNumber }}</dd>
            <dt>Chủ tài khoản</dt><dd>{{ b.accountHolder || '—' }}</dd>
            <dt>Nội dung</dt><dd><code>{{ p.transferContent }}</code></dd>
          </dl>
          <form (ngSubmit)="report(p)" style="margin-top:10px">
            <div class="field"><label for="transfer-ref">Mã giao dịch ngân hàng</label>
              <input id="transfer-ref" name="reference" maxlength="100" [(ngModel)]="reference" placeholder="VD: FT26321..." /></div>
            <button class="btn btn-primary" type="submit" [disabled]="busy() || !reference.trim()">{{ busy() ? 'Đang gửi…' : 'Tôi đã chuyển khoản' }}</button>
          </form>
        }
      }
      @if (p.status === 'AWAITING_CONFIRMATION') { <p class="muted" style="margin:12px 0 0">TruckGo đang kiểm tra giao dịch {{ p.transferReference }}. Bạn sẽ nhận thông báo khi xác nhận xong.</p> }
    } @else if (!error()) { <p class="muted">Đang tải…</p> }
  </section>`,
})
export class PaymentPanelComponent implements OnInit {
  readonly shipmentId = input.required<string>();
  private readonly api = inject(PaymentApi);
  private readonly toast = inject(ToastService);
  protected readonly payment = signal<Payment | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly statusLabels = PAYMENT_STATUS_LABELS;
  protected readonly methodLabels = PAYMENT_METHOD_LABELS;
  protected readonly vnd = formatVnd;
  protected readonly onlineEnabled = signal(false);

  protected payOnline(p: Payment): void {
    this.busy.set(true);
    this.api.startOnline(p.shipmentId).subscribe({
      next: r => { window.location.assign(r.redirectUrl); },
      error: (e: unknown) => { this.busy.set(false); this.toast.error(toApiError(e).message); },
    });
  }
  protected reference = '';

  ngOnInit(): void {
    this.api.onlineOptions().subscribe({ next: o => this.onlineEnabled.set(o.enabled), error: () => this.onlineEnabled.set(false) });
    this.api.customer(this.shipmentId()).subscribe({ next: p => this.payment.set(p), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  protected report(p: Payment): void {
    const reference = this.reference.trim();
    if (!reference) return;
    this.busy.set(true);
    this.error.set(null);
    this.api.reportTransfer(p.shipmentId, reference).subscribe({
      next: updated => { this.busy.set(false); this.payment.set(updated); this.toast.success('Đã ghi nhận chuyển khoản, chờ TruckGo xác nhận'); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
