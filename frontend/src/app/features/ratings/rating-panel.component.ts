import { Component, OnInit, inject, input, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RateableDriver, RatingApi, ShipmentRatings } from '../../core/api/rating.api';
import { toApiError } from '../../core/api.service';
import { ToastService } from '../../shared/toast.service';

const STAR_LABELS = ['', 'Rất tệ', 'Chưa tốt', 'Bình thường', 'Tốt', 'Rất tốt'];

/** Lets the owner of a completed order rate each driver who carried it, once, within the rating window. */
@Component({
  selector: 'app-rating-panel',
  standalone: true,
  imports: [DatePipe, FormsModule],
  template: `
  <section class="card" aria-labelledby="rating-title">
    <h2 id="rating-title">Đánh giá tài xế</h2>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (data(); as d) {
      @if (d.drivers.length === 0) { <p class="muted">Không có tài xế nào để đánh giá.</p> }
      @if (d.closedReason === 'RATING_WINDOW_CLOSED') { <p class="muted">Đã hết thời hạn đánh giá đơn này.</p> }
      @else if (d.rateUntil && hasOpen(d)) { <p class="muted">Bạn có thể đánh giá đến {{ d.rateUntil | date: 'dd/MM/yyyy' }}.</p> }
      @for (driver of d.drivers; track driver.driverId) {
        <div class="rating-row" style="border-top:1px solid var(--tg-line);padding-top:14px;margin-top:14px">
          <div><strong>{{ driver.fullName || 'Tài xế' }}</strong>@if (driver.plateNumber) { <span class="muted"> · {{ driver.plateNumber }}</span> }</div>
          @if (driver.rating; as r) {
            <p style="margin:6px 0 0"><span class="stars-static" [attr.aria-label]="r.stars + ' trên 5 sao'">{{ starText(r.stars) }}</span>
              <span class="muted"> · {{ r.createdAt | date: 'dd/MM/yyyy' }}</span></p>
            @if (r.comment) { <p style="margin:4px 0 0">“{{ r.comment }}”</p> }
          } @else if (driver.canRate) {
            <div class="stars" role="radiogroup" [attr.aria-label]="'Số sao cho ' + (driver.fullName || 'tài xế')">
              @for (n of [1, 2, 3, 4, 5]; track n) {
                <button type="button" role="radio" [class.on]="n <= starsOf(driver)" [attr.aria-checked]="n === starsOf(driver)"
                        [attr.aria-label]="n + ' sao — ' + label(n)" (click)="pick(driver, n)" [disabled]="busy() === driver.driverId">★</button>
              }
            </div>
            @if (starsOf(driver)) { <div class="muted" style="font-size:13px">{{ label(starsOf(driver)) }}</div> }
            <div class="field" style="margin-top:8px">
              <label [for]="'comment-' + driver.driverId">Nhận xét (không bắt buộc)</label>
              <textarea [id]="'comment-' + driver.driverId" rows="2" maxlength="500" [(ngModel)]="comments[driver.driverId]"></textarea>
            </div>
            <button class="btn btn-primary" type="button" (click)="submit(d, driver)" [disabled]="!starsOf(driver) || busy() === driver.driverId">
              {{ busy() === driver.driverId ? 'Đang gửi…' : 'Gửi đánh giá' }}</button>
          } @else { <p class="muted" style="margin:6px 0 0">Chưa đánh giá.</p> }
        </div>
      }
    } @else if (!error()) { <p class="muted">Đang tải…</p> }
  </section>`,
})
export class RatingPanelComponent implements OnInit {
  readonly shipmentId = input.required<string>();
  private readonly api = inject(RatingApi);
  private readonly toast = inject(ToastService);
  protected readonly data = signal<ShipmentRatings | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal<string | null>(null);
  private readonly stars = signal<Record<string, number>>({});
  protected comments: Record<string, string> = {};

  ngOnInit(): void {
    this.api.forShipment(this.shipmentId()).subscribe({
      next: d => this.data.set(d),
      error: (e: unknown) => this.error.set(toApiError(e).message),
    });
  }

  protected hasOpen(d: ShipmentRatings): boolean { return d.drivers.some(x => x.canRate); }
  protected starsOf(driver: RateableDriver): number { return this.stars()[driver.driverId] ?? 0; }
  protected pick(driver: RateableDriver, n: number): void { this.stars.update(s => ({ ...s, [driver.driverId]: n })); }
  protected label(n: number): string { return STAR_LABELS[n] ?? ''; }
  protected starText(n: number): string { return '★'.repeat(n) + '☆'.repeat(5 - n); }

  protected submit(d: ShipmentRatings, driver: RateableDriver): void {
    const stars = this.starsOf(driver);
    if (!stars) return;
    const comment = (this.comments[driver.driverId] ?? '').trim();
    this.busy.set(driver.driverId);
    this.error.set(null);
    this.api.rate(d.shipmentId, { driverId: driver.driverId, stars, ...(comment ? { comment } : {}) }).subscribe({
      next: rating => {
        this.busy.set(null);
        this.data.update(cur => cur && { ...cur, drivers: cur.drivers.map(x => x.driverId === driver.driverId ? { ...x, rating, canRate: false } : x) });
        this.toast.success('Cảm ơn bạn đã đánh giá');
      },
      error: (e: unknown) => { this.busy.set(null); this.error.set(toApiError(e).message); },
    });
  }
}
