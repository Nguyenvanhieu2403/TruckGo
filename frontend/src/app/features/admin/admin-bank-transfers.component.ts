import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API_BASE, ApiResponse, PageResponse, toApiError } from '../../core/api.service';
import { formatVnd } from '../../shared/money';

type Status = 'UNMATCHED' | 'MATCHED' | 'RESOLVED' | 'IGNORED';
interface Transfer { id: string; providerTxnId: string; bank: string | null; accountNumber: string | null; transactionDate: string | null; amount: number; content: string | null;
  referenceCode: string | null; status: Status; paymentId: string | null; shipmentCode: string | null; note: string | null; receivedAt: string; resolvedAt: string | null; }

const LABELS: Record<Status, string> = { UNMATCHED: 'Chờ xử lý', MATCHED: 'Tự động khớp', RESOLVED: 'Đã khớp tay', IGNORED: 'Bỏ qua' };

/** Bank transfers reported by SePay: automatic matches, and the queue of transfers an admin must match or ignore. */
@Component({
  selector: 'app-admin-bank-transfers',
  standalone: true,
  imports: [DatePipe, FormsModule],
  template: `
  <main class="container">
    <div class="page-head"><div><div class="kicker">Quản trị</div><h1>Đối soát chuyển khoản</h1></div></div>
    @if (summary(); as s) {
      @if (!s.enabled) { <div class="alert alert-error">Chưa cấu hình SePay (SEPAY_API_KEY). Webhook: <code>/api/v1/payments/sepay/webhook</code>.</div> }
      <p class="muted">Chuyển khoản có nội dung "TRUCKGO &lt;mã đơn&gt;" và đúng số tiền được ghi nhận tự động. Còn <strong>{{ s.unmatched }}</strong> giao dịch chờ xử lý.</p>
    }
    <div class="segmented" role="tablist">
      @for (t of tabs; track t) { <button type="button" role="tab" [class.active]="status() === t" (click)="select(t)">{{ t ? labels[t] : 'Tất cả' }}</button> }
    </div>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (saved()) { <div class="alert alert-success" role="status">{{ saved() }}</div> }
    <div class="card table-card"><table class="table">
      <thead><tr><th>Thời gian</th><th>Số tiền</th><th>Nội dung</th><th>Trạng thái</th><th>Xử lý</th></tr></thead>
      <tbody>
        @for (t of rows(); track t.id) {
          <tr>
            <td>{{ t.transactionDate || (t.receivedAt | date: 'HH:mm dd/MM/yyyy') }}<div class="muted small">{{ t.bank }} {{ t.referenceCode }}</div></td>
            <td><strong>{{ vnd(t.amount) }}</strong></td>
            <td class="content">{{ t.content }}</td>
            <td><span class="badge">{{ labels[t.status] }}</span> @if (t.shipmentCode) { <div class="small">{{ t.shipmentCode }}</div> }
              @if (t.note) { <div class="muted small">{{ t.note }}</div> }</td>
            <td>
              @if (t.status === 'UNMATCHED') {
                <div class="act"><input [(ngModel)]="codes[t.id]" placeholder="Mã đơn TG…" [attr.aria-label]="'Mã đơn cho giao dịch ' + t.providerTxnId" />
                  <button class="btn btn-primary" type="button" (click)="match(t)" [disabled]="busy() || !codes[t.id]?.trim()">Khớp</button></div>
                <div class="act"><input [(ngModel)]="reasons[t.id]" placeholder="Lý do bỏ qua" [attr.aria-label]="'Lý do bỏ qua ' + t.providerTxnId" />
                  <button class="btn btn-ghost" type="button" (click)="ignore(t)" [disabled]="busy() || !reasons[t.id]?.trim()">Bỏ qua</button></div>
              }
            </td>
          </tr>
        } @empty { <tr><td colspan="5" class="muted">Không có giao dịch.</td></tr> }
      </tbody>
    </table></div>
  </main>`,
  styles: [`.small{font-size:12px}.content{max-width:320px;word-break:break-word}.act{display:flex;gap:6px;margin-bottom:6px}.act input{min-width:140px}.segmented{margin-bottom:12px;flex-wrap:wrap}`],
})
export class AdminBankTransfersComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly base = `${API_BASE}/admin/finance/bank-transfers`;
  protected readonly tabs: (Status | '')[] = ['UNMATCHED', 'MATCHED', 'RESOLVED', 'IGNORED', ''];
  protected readonly labels = LABELS;
  protected readonly vnd = formatVnd;
  protected readonly status = signal<Status | ''>('UNMATCHED');
  protected readonly rows = signal<Transfer[]>([]);
  protected readonly summary = signal<{ enabled: boolean; unmatched: number } | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly saved = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected codes: Record<string, string> = {};
  protected reasons: Record<string, string> = {};

  ngOnInit(): void { this.load(); }

  select(s: Status | ''): void { this.status.set(s); this.load(); }

  load(): void {
    const params: Record<string, string> = this.status() ? { status: this.status() } : {};
    this.http.get<ApiResponse<PageResponse<Transfer>>>(this.base, { params }).pipe(map(r => r.data))
      .subscribe({ next: p => this.rows.set(p.items), error: (e: unknown) => this.error.set(toApiError(e).message) });
    this.http.get<ApiResponse<{ enabled: boolean; unmatched: number }>>(`${this.base}/summary`).pipe(map(r => r.data))
      .subscribe({ next: s => this.summary.set(s), error: () => undefined });
  }

  match(t: Transfer): void {
    this.run(this.http.post(`${this.base}/${t.id}/match`, { shipmentCode: this.codes[t.id].trim() }), `Đã khớp giao dịch với đơn ${this.codes[t.id].trim()}.`);
  }

  ignore(t: Transfer): void { this.run(this.http.post(`${this.base}/${t.id}/ignore`, { reason: this.reasons[t.id].trim() }), 'Đã bỏ qua giao dịch.'); }

  private run(req: Observable<unknown>, message: string): void {
    this.busy.set(true); this.error.set(null); this.saved.set(null);
    req.subscribe({
      next: () => { this.busy.set(false); this.saved.set(message); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
