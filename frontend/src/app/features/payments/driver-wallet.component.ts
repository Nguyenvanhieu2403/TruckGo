import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { PageResponse, toApiError } from '../../core/api.service';
import { PAYOUT_STATUS_LABELS, Payout, PaymentApi, WALLET_ENTRY_LABELS, Wallet, WalletEntry } from '../../core/api/payment.api';
import { formatVnd } from '../../shared/money';
import { ToastService } from '../../shared/toast.service';

/** The driver's balance, ledger and payout requests. A negative balance is commission owed on cash the driver collected. */
@Component({
  selector: 'app-driver-wallet',
  standalone: true,
  imports: [DatePipe, FormsModule],
  template: `
  <main class="container">
    <div class="page-head"><div><div class="kicker">Tài xế</div><h1>Ví của tôi</h1></div></div>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (wallet(); as w) {
      <section class="card">
        <div class="stat-grid">
          <div class="stat"><div class="label">Số dư</div><div class="value" [class.money-pos]="w.balance > 0" [class.money-neg]="w.balance < 0">{{ vnd(w.balance) }}</div></div>
          <div class="stat"><div class="label">Đang chờ rút</div><div class="value">{{ vnd(w.pendingPayouts) }}</div></div>
          <div class="stat"><div class="label">Có thể rút</div><div class="value">{{ vnd(w.available) }}</div></div>
        </div>
        @if (w.balance < 0) {
          <div class="alert alert-warn" style="margin-top:14px">Bạn đang giữ hộ hoa hồng của các đơn thu tiền mặt. Vui lòng nộp {{ vnd(-w.balance) }} cho TruckGo
            @if (w.platformBank; as b) { qua {{ b.bankName }} · {{ b.accountNumber }} · {{ b.accountHolder }} }; quản trị viên sẽ ghi nhận vào ví.</div>
        }
      </section>

      <section class="card" aria-labelledby="payout-title">
        <h2 id="payout-title">Rút tiền</h2>
        @if (openPayout(); as o) {
          <p>Yêu cầu rút <strong>{{ vnd(o.amount) }}</strong> về {{ o.bankName }} · {{ o.accountNumber }} đang chờ xử lý.</p>
          <button class="btn btn-ghost" type="button" (click)="cancel(o)" [disabled]="busy()">Hủy yêu cầu</button>
        } @else if (w.available >= w.payoutMinimum) {
          <form (ngSubmit)="request(w)" class="grid-2">
            <div class="field"><label for="amount">Số tiền (tối thiểu {{ vnd(w.payoutMinimum) }})</label>
              <input id="amount" name="amount" type="number" inputmode="numeric" min="0" step="1000" [(ngModel)]="form.amount" /></div>
            <div class="field"><label for="bank">Ngân hàng</label><input id="bank" name="bankName" maxlength="100" [(ngModel)]="form.bankName" /></div>
            <div class="field"><label for="account">Số tài khoản</label><input id="account" name="accountNumber" inputmode="numeric" maxlength="20" [(ngModel)]="form.accountNumber" /></div>
            <div class="field"><label for="holder">Chủ tài khoản</label><input id="holder" name="accountHolder" maxlength="100" [(ngModel)]="form.accountHolder" /></div>
            <div><button class="btn btn-primary" type="submit" [disabled]="busy()">{{ busy() ? 'Đang gửi…' : 'Gửi yêu cầu rút tiền' }}</button></div>
          </form>
        } @else { <p class="muted" style="margin:0">Cần số dư khả dụng tối thiểu {{ vnd(w.payoutMinimum) }} để rút tiền.</p> }
        @if (payouts(); as ps) {
          @if (ps.items.length) {
            <div class="table-wrap" style="margin-top:14px"><table class="table">
              <thead><tr><th>Yêu cầu lúc</th><th>Số tiền</th><th>Tài khoản</th><th>Trạng thái</th></tr></thead>
              <tbody>@for (p of ps.items; track p.id) {
                <tr><td>{{ p.requestedAt | date: 'HH:mm dd/MM/yyyy' }}</td><td>{{ vnd(p.amount) }}</td><td>{{ p.bankName }} · {{ p.accountNumber }}</td>
                  <td>{{ payoutLabels[p.status] }}@if (p.transferReference) { <br><span class="muted">{{ p.transferReference }}</span> }
                    @if (p.rejectionReason) { <br><span class="muted">{{ p.rejectionReason }}</span> }</td></tr>
              }</tbody></table></div>
          }
        }
      </section>

      <section class="card" aria-labelledby="ledger-title">
        <h2 id="ledger-title">Lịch sử giao dịch</h2>
        @if (entries(); as es) {
          @if (es.items.length === 0) { <div class="empty">Chưa có giao dịch.</div> }
          @else {
            <div class="table-wrap"><table class="table">
              <thead><tr><th>Thời điểm</th><th>Loại</th><th>Số tiền</th><th>Ghi chú</th></tr></thead>
              <tbody>@for (e of es.items; track e.id) {
                <tr><td>{{ e.createdAt | date: 'HH:mm dd/MM/yyyy' }}</td><td>{{ entryLabels[e.type] }}</td>
                  <td [class.money-pos]="e.amount > 0" [class.money-neg]="e.amount < 0">{{ e.amount > 0 ? '+' : '' }}{{ vnd(e.amount) }}</td>
                  <td>{{ e.note || '' }}@if (e.shipmentCode) { <br><span class="muted">Đơn {{ e.shipmentCode }}</span> }</td></tr>
              }</tbody></table></div>
            <div class="pager">
              <button class="btn btn-ghost" type="button" (click)="loadEntries(es.page - 1)" [disabled]="es.page === 0">‹ Trước</button>
              <span>Trang {{ es.page + 1 }} / {{ es.totalPages || 1 }}</span>
              <button class="btn btn-ghost" type="button" (click)="loadEntries(es.page + 1)" [disabled]="es.page + 1 >= es.totalPages">Sau ›</button>
            </div>
          }
        }
      </section>
    } @else if (!error()) { <p class="muted">Đang tải…</p> }
  </main>`,
})
export class DriverWalletComponent implements OnInit {
  private readonly api = inject(PaymentApi);
  private readonly toast = inject(ToastService);
  protected readonly wallet = signal<Wallet | null>(null);
  protected readonly entries = signal<PageResponse<WalletEntry> | null>(null);
  protected readonly payouts = signal<PageResponse<Payout> | null>(null);
  protected readonly openPayout = signal<Payout | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly entryLabels = WALLET_ENTRY_LABELS;
  protected readonly payoutLabels = PAYOUT_STATUS_LABELS;
  protected readonly vnd = formatVnd;
  protected form = { amount: null as number | null, bankName: '', accountNumber: '', accountHolder: '' };

  ngOnInit(): void { this.reload(); }

  reload(): void {
    this.api.wallet().subscribe({ next: w => this.wallet.set(w), error: (e: unknown) => this.error.set(toApiError(e).message) });
    this.loadEntries(0);
    this.api.myPayouts().subscribe({
      next: p => { this.payouts.set(p); this.openPayout.set(p.items.find(x => x.status === 'REQUESTED') ?? null); },
      error: (e: unknown) => this.error.set(toApiError(e).message),
    });
  }

  loadEntries(page: number): void {
    this.api.entries(Math.max(page, 0)).subscribe({ next: e => this.entries.set(e), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  protected request(w: Wallet): void {
    const amount = Number(this.form.amount);
    if (!Number.isInteger(amount) || amount < w.payoutMinimum || amount > w.available) {
      this.error.set(`Số tiền rút từ ${this.vnd(w.payoutMinimum)} đến ${this.vnd(w.available)}`); return;
    }
    if (!this.form.bankName.trim() || !/^[0-9]{6,20}$/.test(this.form.accountNumber.trim()) || !this.form.accountHolder.trim()) {
      this.error.set('Vui lòng nhập đủ ngân hàng, số tài khoản (6–20 chữ số) và chủ tài khoản'); return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api.requestPayout({ amount, bankName: this.form.bankName.trim(), accountNumber: this.form.accountNumber.trim(), accountHolder: this.form.accountHolder.trim() }).subscribe({
      next: () => { this.busy.set(false); this.toast.success('Đã gửi yêu cầu rút tiền'); this.reload(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }

  protected cancel(p: Payout): void {
    this.busy.set(true);
    this.api.cancelPayout(p.id).subscribe({
      next: () => { this.busy.set(false); this.toast.info('Đã hủy yêu cầu rút tiền'); this.reload(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
