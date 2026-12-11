import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AdminDisputeApi, DISPUTE_CATEGORY_LABELS, DISPUTE_STATUS_LABELS, Dispute, DisputeApi, RefundMethod } from '../../core/api/dispute.api';
import { PageResponse, toApiError } from '../../core/api.service';
import { SecureImageComponent } from '../../shared/secure-image.component';
import { formatVnd } from '../../shared/money';

/** Admin queue of customer complaints: take into review, resolve (optionally with a refund) or reject. */
@Component({
  selector: 'app-admin-disputes',
  standalone: true,
  imports: [DatePipe, FormsModule, RouterLink, SecureImageComponent],
  template: `
  <main class="container">
    <div class="page-head"><div><div class="kicker">Quản trị</div><h1>Khiếu nại</h1></div></div>
    <div class="actions-row" style="margin-bottom:12px">
      <label class="checkbox"><input type="checkbox" [(ngModel)]="openOnly" (ngModelChange)="load(0)" /> Chỉ khiếu nại chưa xử lý</label>
    </div>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (data(); as d) {
      @for (x of d.items; track x.id) {
        <section class="card" [attr.data-dispute]="x.id">
          <div class="actions-row" style="justify-content:space-between">
            <div><strong>{{ categoryLabels[x.category] }}</strong> · đơn <a [routerLink]="['/admin/shipments', x.shipmentId]">{{ x.shipmentCode }}</a> · {{ x.customerName }}</div>
            <span class="badge" [class.badge--approved]="x.status === 'RESOLVED'" [class.badge--rejected]="x.status === 'REJECTED'" [class.badge--pending_review]="x.status === 'OPEN' || x.status === 'IN_REVIEW'">{{ statusLabels[x.status] }}</span>
          </div>
          <p>{{ x.description }}</p>
          @if (x.attachmentIds.length) { <div class="doc-grid">@for (a of x.attachmentIds; track a) { <app-secure-img [src]="photos.photoUrl(x.shipmentId, a)" [zoom]="true" alt="Ảnh minh chứng" /> }</div> }
          <p class="muted" style="font-size:12px">Gửi {{ x.createdAt | date: 'HH:mm dd/MM/yyyy' }}</p>
          @if (x.resolution) { <p><strong>Kết quả:</strong> {{ x.resolution }}@if (x.refundAmount) { · đã hoàn {{ vnd(x.refundAmount) }} }</p> }
          @if (x.status === 'OPEN') { <button type="button" class="btn btn-ghost" (click)="review(x)" [disabled]="busy()">Tiếp nhận</button> }
          @if (x.status === 'OPEN' || x.status === 'IN_REVIEW') {
            @if (resolving() !== x.id) { <button type="button" class="btn btn-primary" (click)="startResolve(x)">Xử lý</button> }
            @else {
              <div class="field"><label>Kết quả xử lý (gửi cho khách)</label><textarea rows="3" maxlength="2000" [(ngModel)]="resolution"></textarea></div>
              <label class="checkbox"><input type="checkbox" [(ngModel)]="withRefund" /> Kèm hoàn tiền (đơn đã thanh toán)</label>
              @if (withRefund) {
                <div class="form-grid">
                  <div class="field"><label>Số tiền hoàn (₫)</label><input type="number" min="1" [(ngModel)]="refundAmount" /></div>
                  <div class="field"><label>Hình thức</label><select [(ngModel)]="refundMethod"><option value="BANK_TRANSFER">Chuyển khoản</option><option value="CASH">Tiền mặt</option><option value="ONLINE">Qua cổng thanh toán đã dùng (VNPay/MoMo/ZaloPay)</option></select></div>
                  <div class="field"><label>Mã giao dịch</label><input maxlength="100" [(ngModel)]="refundReference" /></div>
                  <div class="field"><label>Trừ vào ví tài xế (₫)</label><input type="number" min="0" [(ngModel)]="driverDeduction" /></div>
                </div>
              }
              <div class="actions-row">
                <button type="button" class="btn btn-primary" (click)="resolve(x, true)" [disabled]="busy()">Chấp nhận</button>
                <button type="button" class="btn btn-danger" (click)="resolve(x, false)" [disabled]="busy() || withRefund">Từ chối</button>
                <button type="button" class="btn btn-ghost" (click)="resolving.set(null)">Đóng</button>
              </div>
            }
          }
        </section>
      } @empty { <div class="card empty">Không có khiếu nại.</div> }
      @if (d.totalPages > 1) {
        <div class="actions-row"><button class="btn btn-ghost" [disabled]="d.page === 0" (click)="load(d.page - 1)">Trước</button>
          <span>Trang {{ d.page + 1 }}/{{ d.totalPages }}</span><button class="btn btn-ghost" [disabled]="d.page + 1 >= d.totalPages" (click)="load(d.page + 1)">Sau</button></div>
      }
    }
  </main>`,
})
export class AdminDisputesComponent implements OnInit {
  private readonly api = inject(AdminDisputeApi);
  protected readonly photos = inject(DisputeApi);
  protected readonly data = signal<PageResponse<Dispute> | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly resolving = signal<string | null>(null);
  protected readonly categoryLabels = DISPUTE_CATEGORY_LABELS;
  protected readonly statusLabels = DISPUTE_STATUS_LABELS;
  protected readonly vnd = formatVnd;
  protected openOnly = true;
  protected resolution = '';
  protected withRefund = false;
  protected refundAmount: number | null = null;
  protected refundMethod: RefundMethod = 'BANK_TRANSFER';
  protected refundReference = '';
  protected driverDeduction: number | null = null;

  ngOnInit(): void { this.load(0); }

  load(page: number): void {
    this.api.list(this.openOnly, page).subscribe({ next: d => this.data.set(d), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  review(x: Dispute): void {
    this.busy.set(true);
    this.api.review(x.id).subscribe({ next: () => { this.busy.set(false); this.load(this.data()?.page ?? 0); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); } });
  }

  startResolve(x: Dispute): void {
    this.resolving.set(x.id); this.resolution = ''; this.withRefund = false; this.refundAmount = null; this.refundReference = ''; this.driverDeduction = null;
  }

  resolve(x: Dispute, accepted: boolean): void {
    if (!this.resolution.trim()) { this.error.set('Vui lòng nhập kết quả xử lý'); return; }
    if (this.withRefund && !(this.refundAmount && this.refundAmount > 0)) { this.error.set('Vui lòng nhập số tiền hoàn'); return; }
    this.busy.set(true);
    this.error.set(null);
    const refund = this.withRefund ? { amount: this.refundAmount!, method: this.refundMethod, reference: this.refundReference.trim() || null,
      reason: 'Khiếu nại: ' + this.resolution.trim().slice(0, 480), driverDeduction: this.driverDeduction } : null;
    this.api.resolve(x.id, { accepted, resolution: this.resolution.trim(), refund }).subscribe({
      next: () => { this.busy.set(false); this.resolving.set(null); this.load(this.data()?.page ?? 0); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
