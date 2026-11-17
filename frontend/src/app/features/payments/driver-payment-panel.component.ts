import { Component, OnInit, inject, input, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { DriverPayment, PAYMENT_METHOD_LABELS, PAYMENT_STATUS_LABELS, PaymentApi } from '../../core/api/payment.api';
import { toApiError } from '../../core/api.service';
import { formatVnd } from '../../shared/money';
import { ToastService } from '../../shared/toast.service';

/** Driver side: the order's payment, the driver's share after commission, and the lead driver's cash confirmation. */
@Component({
  selector: 'app-driver-payment-panel',
  standalone: true,
  imports: [DatePipe],
  template: `
  <section class="card" aria-labelledby="driver-payment-title">
    <h2 id="driver-payment-title">Thanh toán và thu nhập</h2>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (payment(); as p) {
      <dl class="dl compact">
        <dt>Khách cần trả</dt><dd><strong>{{ vnd(p.amount) }}</strong></dd>
        <dt>Trạng thái</dt><dd>{{ statusLabels[p.status] }}@if (p.method) { · {{ methodLabels[p.method] }} }</dd>
        @if (p.paidAt) { <dt>Thanh toán lúc</dt><dd>{{ p.paidAt | date: 'HH:mm dd/MM/yyyy' }}</dd> }
        <dt>Phần của bạn</dt><dd>{{ vnd(p.myShare) }}</dd>
        <dt>Hoa hồng TruckGo</dt><dd>− {{ vnd(p.myCommission) }}</dd>
        <dt>Thu nhập</dt><dd><strong>{{ vnd(p.myEarning) }}</strong></dd>
      </dl>
      @if (p.canConfirmCash) {
        @if (confirming()) {
          <div class="confirm" role="dialog" aria-label="Xác nhận thu tiền mặt" style="margin-top:12px">
            <p style="margin:0 0 10px">Bạn đã nhận đủ <strong>{{ vnd(p.amount) }}</strong> tiền mặt từ khách? Hoa hồng {{ vnd(p.myCommission) }} sẽ được ghi nợ vào ví.</p>
            <div class="actions-row">
              <button class="btn btn-primary" type="button" (click)="confirmCash(p)" [disabled]="busy()">{{ busy() ? 'Đang xử lý…' : 'Xác nhận đã thu' }}</button>
              <button class="btn btn-ghost" type="button" (click)="confirming.set(false)" [disabled]="busy()">Hủy</button>
            </div>
          </div>
        } @else { <button class="btn btn-primary" type="button" style="margin-top:12px" (click)="confirming.set(true)">Đã thu tiền mặt</button> }
      }
      @if (p.status === 'PENDING' && !p.lead) { <p class="muted" style="margin:12px 0 0">Tài xế chính của đơn xác nhận khi thu tiền mặt.</p> }
    } @else if (!error()) { <p class="muted">Đang tải…</p> }
  </section>`,
})
export class DriverPaymentPanelComponent implements OnInit {
  readonly shipmentId = input.required<string>();
  private readonly api = inject(PaymentApi);
  private readonly toast = inject(ToastService);
  protected readonly payment = signal<DriverPayment | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly confirming = signal(false);
  protected readonly statusLabels = PAYMENT_STATUS_LABELS;
  protected readonly methodLabels = PAYMENT_METHOD_LABELS;
  protected readonly vnd = formatVnd;

  ngOnInit(): void {
    this.api.driver(this.shipmentId()).subscribe({ next: p => this.payment.set(p), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  protected confirmCash(p: DriverPayment): void {
    this.busy.set(true);
    this.error.set(null);
    this.api.confirmCash(p.shipmentId).subscribe({
      next: updated => { this.busy.set(false); this.confirming.set(false); this.payment.set(updated); this.toast.success('Đã ghi nhận thu tiền mặt'); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
