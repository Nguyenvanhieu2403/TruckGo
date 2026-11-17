import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Observable } from 'rxjs';
import { PageResponse, toApiError } from '../../core/api.service';
import {
  AdminPayment, DriverBalance, FinanceApi, FinanceSummary, PAYMENT_METHOD_LABELS, PAYMENT_STATUS_LABELS, PAYOUT_STATUS_LABELS, Payout,
} from '../../core/api/payment.api';
import { formatVnd } from '../../shared/money';
import { ToastService } from '../../shared/toast.service';

type Tab = 'summary' | 'transfers' | 'unpaid' | 'payouts' | 'balances';
interface Action { kind: 'reject-payment' | 'pay-payout' | 'reject-payout' | 'deposit' | 'adjust'; id: string; label: string; }

/** Admin finance: reconciliation, bank transfers to confirm, unpaid orders, payout requests and driver balances. */
@Component({
  selector: 'app-admin-finance',
  standalone: true,
  imports: [DatePipe, FormsModule],
  template: `
  <main class="container">
    <div class="page-head"><div><div class="kicker">Quản trị</div><h1>Tài chính</h1></div></div>
    <nav class="actions-row" role="tablist" aria-label="Mục tài chính" style="margin-bottom:16px;flex-wrap:wrap">
      @for (t of tabs; track t.id) {
        <button class="btn" type="button" role="tab" [attr.aria-selected]="tab() === t.id" [class.btn-primary]="tab() === t.id" [class.btn-ghost]="tab() !== t.id"
                (click)="open(t.id)">{{ t.label }}</button>
      }
    </nav>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }

    @if (action(); as a) {
      <div class="card confirm" role="dialog" [attr.aria-label]="a.label">
        <p style="margin:0 0 10px"><strong>{{ a.label }}</strong></p>
        @if (a.kind === 'deposit' || a.kind === 'adjust') {
          <div class="field"><label for="act-amount">Số tiền (VNĐ){{ a.kind === 'adjust' ? ', âm để trừ' : '' }}</label>
            <input id="act-amount" type="number" step="1000" [(ngModel)]="actionAmount" /></div>
        }
        <div class="field"><label for="act-text">{{ a.kind === 'pay-payout' ? 'Mã giao dịch chuyển tiền' : a.kind.startsWith('reject') ? 'Lý do' : 'Ghi chú' }}</label>
          <input id="act-text" maxlength="500" [(ngModel)]="actionText" /></div>
        <div class="actions-row">
          <button class="btn btn-primary" type="button" (click)="submitAction(a)" [disabled]="busy()">{{ busy() ? 'Đang xử lý…' : 'Xác nhận' }}</button>
          <button class="btn btn-ghost" type="button" (click)="action.set(null)" [disabled]="busy()">Hủy</button>
        </div>
      </div>
    }

    @switch (tab()) {
      @case ('summary') {
        <section class="card">
          <div class="grid-3">
            <div class="field"><label for="from">Từ ngày</label><input id="from" type="date" [(ngModel)]="from" /></div>
            <div class="field"><label for="to">Đến ngày</label><input id="to" type="date" [(ngModel)]="to" /></div>
            <div class="actions-row" style="align-items:flex-end">
              <button class="btn btn-primary" type="button" (click)="loadSummary()">Xem</button>
              <button class="btn btn-ghost" type="button" (click)="downloadCsv()">Xuất CSV sổ cái</button>
            </div>
          </div>
          @if (summary(); as s) {
            <h2>Trong kỳ</h2>
            <div class="stat-grid">
              <div class="stat"><div class="label">Đơn đã thanh toán</div><div class="value">{{ s.paidOrders }}</div></div>
              <div class="stat"><div class="label">Doanh thu đơn</div><div class="value">{{ vnd(s.paidAmount) }}</div></div>
              <div class="stat"><div class="label">Hoa hồng TruckGo</div><div class="value money-pos">{{ vnd(s.commission) }}</div></div>
              <div class="stat"><div class="label">Thu tiền mặt (tài xế giữ)</div><div class="value">{{ vnd(s.paidCash) }}</div></div>
              <div class="stat"><div class="label">Chuyển khoản về TruckGo</div><div class="value">{{ vnd(s.paidTransfer) }}</div></div>
              <div class="stat"><div class="label">Thu nhập ghi cho tài xế</div><div class="value">{{ vnd(s.earnings) }}</div></div>
              <div class="stat"><div class="label">Đã chi trả tài xế</div><div class="value">{{ vnd(s.payouts) }}</div></div>
              <div class="stat"><div class="label">Tài xế đã nộp</div><div class="value">{{ vnd(s.deposits) }}</div></div>
              <div class="stat"><div class="label">Điều chỉnh</div><div class="value">{{ vnd(s.adjustments) }}</div></div>
            </div>
            <h2 style="margin-top:22px">Hiện tại</h2>
            <div class="stat-grid">
              <div class="stat"><div class="label">Đơn chưa thanh toán</div><div class="value">{{ s.unpaidOrders }} · {{ vnd(s.unpaidAmount) }}</div></div>
              <div class="stat"><div class="label">Chuyển khoản chờ xác nhận</div><div class="value">{{ s.awaitingConfirmation }}</div></div>
              <div class="stat"><div class="label">TruckGo nợ tài xế</div><div class="value">{{ vnd(s.owedToDrivers) }}</div></div>
              <div class="stat"><div class="label">Tài xế nợ TruckGo</div><div class="value money-neg">{{ vnd(s.owedByDrivers) }}</div></div>
              <div class="stat"><div class="label">Yêu cầu rút tiền chờ</div><div class="value">{{ s.openPayouts }} · {{ vnd(s.openPayoutAmount) }}</div></div>
            </div>
          }
        </section>
      }
      @case ('transfers') {
        <section class="card">
          @if (payments(); as ps) {
            @if (ps.items.length === 0) { <div class="empty">Không có chuyển khoản chờ xác nhận.</div> }
            @for (p of ps.items; track p.id) {
              <div class="list-row" style="padding:12px 0;border-bottom:1px solid var(--tg-line)">
                <div><strong>Đơn {{ p.shipmentCode }}</strong> · {{ p.customerName }} · {{ vnd(p.amount) }}</div>
                <div class="muted">Mã giao dịch: {{ p.transferReference }} · báo lúc {{ p.reportedAt | date: 'HH:mm dd/MM/yyyy' }}</div>
                <div class="actions-row" style="margin-top:8px">
                  <button class="btn btn-primary" type="button" (click)="confirmTransfer(p)" [disabled]="busy()">Đã nhận tiền</button>
                  <button class="btn btn-ghost" type="button" (click)="start('reject-payment', p.id, 'Từ chối chuyển khoản đơn ' + p.shipmentCode)">Chưa nhận được</button>
                </div>
              </div>
            }
          } @else { <p class="muted">Đang tải…</p> }
        </section>
      }
      @case ('unpaid') {
        <section class="card">
          @if (payments(); as ps) {
            @if (ps.items.length === 0) { <div class="empty">Không có đơn chưa thanh toán.</div> }
            @else {
              <div class="table-wrap"><table class="table">
                <thead><tr><th>Đơn</th><th>Khách</th><th>Số tiền</th><th>Hoàn thành</th><th></th></tr></thead>
                <tbody>@for (p of ps.items; track p.id) {
                  <tr><td>{{ p.shipmentCode }}</td><td>{{ p.customerName }}</td><td>{{ vnd(p.amount) }}</td><td>{{ p.createdAt | date: 'dd/MM/yyyy' }}</td>
                    <td><button class="btn btn-ghost" type="button" (click)="recordCash(p)" [disabled]="busy()">Ghi nhận tài xế đã thu tiền mặt</button></td></tr>
                }</tbody></table></div>
            }
          } @else { <p class="muted">Đang tải…</p> }
        </section>
      }
      @case ('payouts') {
        <section class="card">
          @if (payoutList(); as ps) {
            @if (ps.items.length === 0) { <div class="empty">Không có yêu cầu rút tiền chờ xử lý.</div> }
            @for (p of ps.items; track p.id) {
              <div style="padding:12px 0;border-bottom:1px solid var(--tg-line)">
                <div><strong>{{ p.driverName }}</strong> · {{ vnd(p.amount) }} · {{ payoutLabels[p.status] }}</div>
                <div class="muted">{{ p.bankName }} · {{ p.accountNumber }} · {{ p.accountHolder }} · yêu cầu lúc {{ p.requestedAt | date: 'HH:mm dd/MM/yyyy' }}</div>
                <div class="actions-row" style="margin-top:8px">
                  <button class="btn btn-primary" type="button" (click)="start('pay-payout', p.id, 'Đã chuyển ' + vnd(p.amount) + ' cho ' + p.driverName)">Đã chuyển tiền</button>
                  <button class="btn btn-ghost" type="button" (click)="start('reject-payout', p.id, 'Từ chối yêu cầu của ' + p.driverName)">Từ chối</button>
                </div>
              </div>
            }
          } @else { <p class="muted">Đang tải…</p> }
        </section>
      }
      @case ('balances') {
        <section class="card">
          <div class="field" style="max-width:280px"><label for="owing">Lọc</label>
            <select id="owing" [(ngModel)]="owing" (ngModelChange)="loadBalances(0)"><option value="">Tất cả</option><option value="true">Tài xế nợ TruckGo</option><option value="false">TruckGo nợ tài xế</option></select></div>
          @if (balances(); as bs) {
            @if (bs.items.length === 0) { <div class="empty">Không có số dư phù hợp.</div> }
            @else {
              <div class="table-wrap"><table class="table">
                <thead><tr><th>Tài xế</th><th>Số dư</th><th>Giao dịch gần nhất</th><th></th></tr></thead>
                <tbody>@for (b of bs.items; track b.driverId) {
                  <tr><td>{{ b.fullName }}<br><span class="muted">{{ b.phone || '' }}</span></td>
                    <td [class.money-pos]="b.balance > 0" [class.money-neg]="b.balance < 0">{{ vnd(b.balance) }}</td>
                    <td>{{ b.lastEntryAt | date: 'dd/MM/yyyy' }}</td>
                    <td><div class="actions-row">
                      <button class="btn btn-ghost" type="button" (click)="start('deposit', b.driverId, 'Ghi nhận ' + b.fullName + ' nộp tiền', b.balance < 0 ? -b.balance : null)">Ghi nhận nộp tiền</button>
                      <button class="btn btn-ghost" type="button" (click)="start('adjust', b.driverId, 'Điều chỉnh số dư của ' + b.fullName)">Điều chỉnh</button>
                    </div></td></tr>
                }</tbody></table></div>
              <div class="pager">
                <button class="btn btn-ghost" type="button" (click)="loadBalances(bs.page - 1)" [disabled]="bs.page === 0">‹ Trước</button>
                <span>Trang {{ bs.page + 1 }} / {{ bs.totalPages || 1 }}</span>
                <button class="btn btn-ghost" type="button" (click)="loadBalances(bs.page + 1)" [disabled]="bs.page + 1 >= bs.totalPages">Sau ›</button>
              </div>
            }
          } @else { <p class="muted">Đang tải…</p> }
        </section>
      }
    }
  </main>`,
})
export class AdminFinanceComponent implements OnInit {
  private readonly api = inject(FinanceApi);
  private readonly toast = inject(ToastService);
  protected readonly tabs: { id: Tab; label: string }[] = [
    { id: 'summary', label: 'Đối soát' }, { id: 'transfers', label: 'Chuyển khoản chờ xác nhận' }, { id: 'unpaid', label: 'Đơn chưa thanh toán' },
    { id: 'payouts', label: 'Yêu cầu rút tiền' }, { id: 'balances', label: 'Số dư tài xế' },
  ];
  protected readonly tab = signal<Tab>('summary');
  protected readonly summary = signal<FinanceSummary | null>(null);
  protected readonly payments = signal<PageResponse<AdminPayment> | null>(null);
  protected readonly payoutList = signal<PageResponse<Payout> | null>(null);
  protected readonly balances = signal<PageResponse<DriverBalance> | null>(null);
  protected readonly action = signal<Action | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly statusLabels = PAYMENT_STATUS_LABELS;
  protected readonly methodLabels = PAYMENT_METHOD_LABELS;
  protected readonly payoutLabels = PAYOUT_STATUS_LABELS;
  protected readonly vnd = formatVnd;
  protected from = '';
  protected to = '';
  protected owing: '' | 'true' | 'false' = '';
  protected actionText = '';
  protected actionAmount: number | null = null;

  ngOnInit(): void { this.loadSummary(); }

  open(tab: Tab): void {
    this.tab.set(tab);
    this.error.set(null);
    this.action.set(null);
    if (tab === 'summary') this.loadSummary();
    if (tab === 'transfers') this.loadPayments('AWAITING_CONFIRMATION');
    if (tab === 'unpaid') this.loadPayments('PENDING');
    if (tab === 'payouts') this.loadPayouts();
    if (tab === 'balances') this.loadBalances(0);
  }

  loadSummary(): void {
    this.api.summary(this.from || undefined, this.to || undefined).subscribe({ next: s => this.summary.set(s), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  private loadPayments(status: 'AWAITING_CONFIRMATION' | 'PENDING'): void {
    this.payments.set(null);
    this.api.payments(status).subscribe({ next: p => this.payments.set(p), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  private loadPayouts(): void {
    this.api.payouts('REQUESTED').subscribe({ next: p => this.payoutList.set(p), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  loadBalances(page: number): void {
    const owing = this.owing === '' ? undefined : this.owing === 'true';
    this.api.balances(owing, Math.max(page, 0)).subscribe({ next: b => this.balances.set(b), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  protected downloadCsv(): void {
    this.api.ledgerCsv(this.from || undefined, this.to || undefined).subscribe({
      next: blob => {
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = `truckgo-so-cai-${this.from || 'dau-thang'}-${this.to || 'hom-nay'}.csv`;
        a.click();
        URL.revokeObjectURL(url);
      },
      error: (e: unknown) => this.error.set(toApiError(e).message),
    });
  }

  protected confirmTransfer(p: AdminPayment): void {
    this.run(this.api.confirm(p.id), `Đã xác nhận thanh toán đơn ${p.shipmentCode}`, () => this.loadPayments('AWAITING_CONFIRMATION'));
  }

  protected recordCash(p: AdminPayment): void {
    this.run(this.api.recordCash(p.id), `Đã ghi nhận tiền mặt đơn ${p.shipmentCode}`, () => this.loadPayments('PENDING'));
  }

  protected start(kind: Action['kind'], id: string, label: string, amount: number | null = null): void {
    this.action.set({ kind, id, label });
    this.actionText = '';
    this.actionAmount = amount;
    this.error.set(null);
  }

  protected submitAction(a: Action): void {
    const text = this.actionText.trim();
    if (a.kind === 'pay-payout' ? !text : text.length < 5) {
      this.error.set(a.kind === 'pay-payout' ? 'Vui lòng nhập mã giao dịch' : 'Nội dung dài 5–500 ký tự'); return;
    }
    const amount = Number(this.actionAmount);
    if ((a.kind === 'deposit' && !(amount > 0)) || (a.kind === 'adjust' && !amount) || ((a.kind === 'deposit' || a.kind === 'adjust') && !Number.isInteger(amount))) {
      this.error.set('Số tiền không hợp lệ'); return;
    }
    switch (a.kind) {
      case 'reject-payment': this.run(this.api.reject(a.id, text), 'Đã báo khách chưa nhận được chuyển khoản', () => this.loadPayments('AWAITING_CONFIRMATION')); break;
      case 'pay-payout': this.run(this.api.pay(a.id, text), 'Đã ghi nhận chi trả', () => this.loadPayouts()); break;
      case 'reject-payout': this.run(this.api.rejectPayout(a.id, text), 'Đã từ chối yêu cầu rút tiền', () => this.loadPayouts()); break;
      case 'deposit': this.run(this.api.deposit(a.id, amount, text), 'Đã ghi nhận tài xế nộp tiền', () => this.loadBalances(0)); break;
      case 'adjust': this.run(this.api.adjust(a.id, amount, text), 'Đã điều chỉnh số dư', () => this.loadBalances(0)); break;
    }
  }

  private run(call: Observable<unknown>, success: string, after: () => void): void {
    this.busy.set(true);
    this.error.set(null);
    call.subscribe({
      next: () => { this.busy.set(false); this.action.set(null); this.toast.success(success); after(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
