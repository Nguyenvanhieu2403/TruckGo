import { Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { PaymentApi } from '../../core/api/payment.api';
import { toApiError } from '../../core/api.service';

/** VNPay, MoMo or ZaloPay (route data.provider) sends the customer back here; the query string is verified by the backend, never trusted by the page. */
@Component({
  selector: 'app-vnpay-return',
  standalone: true,
  imports: [RouterLink],
  template: `
  <main class="page" style="max-width:560px">
    <section class="card">
      <h1>Kết quả thanh toán</h1>
      @if (loading()) { <p aria-busy="true">Đang xác minh giao dịch với {{ label }}…</p> }
      @else if (paid()) { <div class="alert alert-success">Thanh toán thành công. Cảm ơn bạn!</div> }
      @else { <div class="alert alert-error">{{ message() }}</div> }
      @if (shipmentId(); as id) { <a class="btn btn-primary" [routerLink]="['/customer/shipments', id]">Về đơn hàng</a> }
      @else { <a class="btn btn-ghost" routerLink="/customer/shipments">Danh sách đơn</a> }
    </section>
  </main>`,
})
export class VnpayReturnComponent implements OnInit {
  private readonly api = inject(PaymentApi);
  private readonly provider = (inject(ActivatedRoute).snapshot.data['provider'] ?? 'vnpay') as 'vnpay' | 'momo' | 'zalopay';
  protected readonly label = { vnpay: 'VNPay', momo: 'MoMo', zalopay: 'ZaloPay' }[this.provider];
  protected readonly loading = signal(true);
  protected readonly paid = signal(false);
  protected readonly message = signal('Thanh toán không thành công hoặc đã bị hủy.');
  protected readonly shipmentId = signal<string | null>(null);

  ngOnInit(): void {
    const query = window.location.search;
    const marker = { vnpay: 'vnp_', momo: 'orderId=', zalopay: 'apptransid=' }[this.provider];
    if (!query.includes(marker)) { this.loading.set(false); this.message.set('Không có thông tin giao dịch.'); return; }
    this.api.gatewayReturn(this.provider, query).subscribe({
      next: r => {
        this.loading.set(false);
        this.paid.set(r.paid);
        this.shipmentId.set(r.shipmentId);
        if (!r.paid) this.message.set(r.code === '97' ? 'Chữ ký giao dịch không hợp lệ.' : 'Thanh toán không thành công hoặc đã bị hủy. Bạn có thể thử lại.');
      },
      error: (e: unknown) => { this.loading.set(false); this.message.set(toApiError(e).message); },
    });
  }
}
