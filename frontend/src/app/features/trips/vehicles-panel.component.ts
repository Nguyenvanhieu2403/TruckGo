import { Component, OnDestroy, effect, inject, input, output, signal, untracked } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { toApiError } from '../../core/api.service';
import { LEG_STATUS_LABELS, Leg, VehicleLegApi, VehiclesView } from '../../core/api/vehicle-leg.api';
import { PhotoStripComponent } from '../../shared/photo-strip.component';
import { ShipmentStatusBadgeComponent } from '../shipments/shipment-status-badge.component';

const ACTIVE = ['ASSIGNED', 'DRIVER_ARRIVED', 'PICKED_UP', 'IN_TRANSIT', 'DELIVERED', 'DELIVERY_FAILED', 'RETURNING'];

/**
 * Every vehicle of a multi-vehicle order: progress, last position and proof photos per vehicle. The customer confirms
 * each extra vehicle with its own code; an admin can confirm on the receiver's behalf with a reason.
 */
@Component({
  selector: 'app-vehicles-panel',
  standalone: true,
  imports: [DatePipe, FormsModule, PhotoStripComponent, ShipmentStatusBadgeComponent],
  template: `
  @if (view(); as v) {
    <section class="card" aria-label="Từng xe của đơn">
      <h2>Từng xe ({{ v.legs.length + 1 }} xe)</h2>
      @if (v.waitingVehicles > 0 && v.status === 'DELIVERED') {
        <p class="muted">Đơn hoàn tất khi tất cả các xe được xác nhận. Còn {{ v.waitingVehicles }} xe chờ xác nhận{{ v.lead.confirmed ? '' : ' cùng với xe chính' }}.</p>
      }
      @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
      @if (saved()) { <div class="alert alert-success" role="status">{{ saved() }}</div> }
      <div class="vehicle">
        <div class="head"><strong>Xe 1 (xe chính)</strong> <app-shipment-status [status]="v.lead.status" /> @if (v.lead.confirmed) { <span class="badge badge--approved">Đã xác nhận</span> }</div>
        <div class="muted small">{{ v.lead.driverName }} · {{ v.lead.vehicle?.plateNumber }} @if (v.lead.tracking.latitude !== null) { · vị trí {{ v.lead.tracking.latitude }}, {{ v.lead.tracking.longitude }} ({{ v.lead.tracking.state }}) }</div>
        <div class="muted small">Xác nhận xe chính bằng mã ở mục "Xác nhận nhận hàng" của chuyến.</div>
      </div>
      @for (l of v.legs; track l.id) {
        <div class="vehicle" [attr.data-testid]="'leg-' + l.slotNo">
          <div class="head"><strong>Xe {{ l.slotNo }}</strong> <span class="badge" [class.badge--approved]="l.status === 'CONFIRMED'">{{ labels[l.status] }}</span></div>
          <div class="muted small">{{ l.driverName }} @if (l.driverPhone) { · <a [href]="'tel:' + l.driverPhone">{{ l.driverPhone }}</a> } · {{ l.vehicle?.plateNumber }}</div>
          <div class="small">
            @if (l.pickedUpAt) { Nhận hàng {{ l.pickedUpAt | date: 'HH:mm dd/MM' }}. }
            @if (l.deliveredAt) { Giao {{ l.deliveredAt | date: 'HH:mm dd/MM' }}. }
            @if (l.position.latitude !== null) {
              Vị trí: <a [href]="'https://www.google.com/maps?q=' + l.position.latitude + ',' + l.position.longitude" target="_blank" rel="noopener">{{ l.position.latitude }}, {{ l.position.longitude }}</a>
              ({{ positionLabel(l) }})
            } @else if (l.status === 'IN_TRANSIT') { Chưa có vị trí ({{ positionLabel(l) }}). }
            @if (l.eta; as e) { <br>Dự kiến đến điểm giao {{ e.estimatedArrival | date: 'HH:mm dd/MM' }} · còn {{ e.distanceKm }} km <span class="muted">({{ e.basis }})</span> }
          </div>
          @if (l.photos.length) { <app-photo-strip [photos]="l.photos" /> }
          @if (l.status === 'DELIVERED') {
            @if (mode() === 'customer') {
              <form class="confirm" (ngSubmit)="confirm(l)">
                <label>Mã xác nhận của xe {{ l.slotNo }}
                  <input name="otp-{{ l.id }}" inputmode="numeric" maxlength="6" pattern="\\d{6}" [(ngModel)]="codes[l.id]" [disabled]="l.codeLocked" /></label>
                <button class="btn btn-primary" type="submit" [disabled]="busy() || l.codeLocked || !(codes[l.id] && codes[l.id].length === 6)">Xác nhận đã nhận</button>
                <button class="btn btn-ghost" type="button" (click)="resend(l)" [disabled]="busy() || !l.resendAvailableAt">Gửi lại mã</button>
              </form>
              <div class="muted small">@if (l.codeLocked) { Mã đã bị khóa do nhập sai nhiều lần, hãy gửi lại mã. } @else if (l.codePending) { Còn {{ l.attemptsLeft }} lần nhập, hết hạn {{ l.codeExpiresAt | date: 'HH:mm dd/MM' }}. } @else { Mã đã hết hạn, hãy gửi lại mã. }</div>
            }
          }
          @if (mode() === 'admin' && l.status !== 'CONFIRMED') {
            <form class="confirm" (ngSubmit)="force(l)">
              <input name="reason-{{ l.id }}" placeholder="Lý do xác nhận thay khách" [(ngModel)]="reasons[l.id]" maxlength="500" />
              <button class="btn btn-ghost" type="submit" [disabled]="busy() || !reasons[l.id]?.trim()">Xác nhận thay</button>
            </form>
          }
        </div>
      }
    </section>
  }`,
  styles: [`.vehicle{border-top:1px solid var(--tg-border,#e5e7eb);padding:10px 0;display:grid;gap:4px}.head{display:flex;gap:8px;align-items:center;flex-wrap:wrap}
  .small{font-size:13px}.confirm{display:flex;gap:8px;align-items:flex-end;flex-wrap:wrap}.confirm label{display:flex;flex-direction:column;font-size:13px;gap:4px}`],
})
export class VehiclesPanelComponent implements OnDestroy {
  private readonly api = inject(VehicleLegApi);
  readonly shipmentId = input.required<string>();
  readonly status = input.required<string>();
  readonly mode = input<'customer' | 'admin'>('customer');
  readonly changed = output<void>();
  protected readonly labels = LEG_STATUS_LABELS;
  protected readonly view = signal<VehiclesView | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly saved = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected codes: Record<string, string> = {};
  protected reasons: Record<string, string> = {};
  private timer: ReturnType<typeof setInterval> | null = null;

  constructor() {
    effect(() => {
      const id = this.shipmentId();
      const status = this.status();
      untracked(() => {
        this.load(id);
        if (this.timer) clearInterval(this.timer);
        // Positions of extra vehicles are polled while the order is on the road.
        this.timer = ACTIVE.includes(status) ? setInterval(() => this.load(id), 20_000) : null;
      });
    });
  }

  ngOnDestroy(): void { if (this.timer) clearInterval(this.timer); }

  positionLabel(l: Leg): string {
    return { NOT_STARTED: 'chưa bắt đầu', LIVE: 'trực tiếp', STALE: 'cập nhật chậm', OFFLINE: 'mất kết nối', PAUSED: 'tạm dừng chia sẻ', ENDED: 'đã kết thúc' }[l.position.state];
  }

  private load(id: string): void {
    const req = this.mode() === 'admin' ? this.api.adminVehicles(id) : this.api.customerVehicles(id);
    req.subscribe({ next: v => this.view.set(v), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  confirm(l: Leg): void {
    this.run(this.api.confirm(this.shipmentId(), l.id, this.codes[l.id]), `Đã xác nhận xe ${l.slotNo}.`, () => delete this.codes[l.id]);
  }

  resend(l: Leg): void { this.run(this.api.resend(this.shipmentId(), l.id), `Đã gửi lại mã cho xe ${l.slotNo}.`); }

  force(l: Leg): void {
    this.run(this.api.forceConfirm(this.shipmentId(), l.id, this.reasons[l.id].trim()), `Đã xác nhận thay cho xe ${l.slotNo}.`, () => delete this.reasons[l.id]);
  }

  private run(req: ReturnType<VehicleLegApi['confirm']>, message: string, after?: () => void): void {
    this.busy.set(true); this.error.set(null); this.saved.set(null);
    req.subscribe({
      next: v => {
        this.busy.set(false); this.view.set(v); this.saved.set(message); after?.();
        if (v.status !== this.status()) this.changed.emit();
      },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); this.load(this.shipmentId()); },
    });
  }
}
