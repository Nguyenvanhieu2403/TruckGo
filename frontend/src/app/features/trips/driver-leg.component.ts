import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { toApiError } from '../../core/api.service';
import { Photo, PhotoPurpose } from '../../core/api/trip.api';
import { DriverLeg, LEG_STATUS_LABELS, LegStep, VehicleLegApi } from '../../core/api/vehicle-leg.api';
import { LocationSharingService } from '../../core/geo/location-sharing.service';
import { PhotoStripComponent } from '../../shared/photo-strip.component';
import { ShipmentStatusBadgeComponent } from '../shipments/shipment-status-badge.component';

const ACTIONS: Record<string, { step: LegStep; label: string; photo?: PhotoPurpose }> = {
  ARRIVE: { step: 'arrived', label: 'Đã đến điểm lấy hàng' },
  PICKUP: { step: 'pickup', label: 'Đã nhận hàng lên xe', photo: 'PICKUP_PHOTO' },
  START: { step: 'start', label: 'Bắt đầu vận chuyển' },
  DELIVER: { step: 'deliver', label: 'Đã giao hàng', photo: 'DELIVERY_PHOTO' },
};

/** Trip of an extra vehicle of a multi-vehicle order: own milestones, proof photos, GPS and delivery code. */
@Component({
  selector: 'app-driver-leg',
  standalone: true,
  imports: [DatePipe, FormsModule, RouterLink, PhotoStripComponent, ShipmentStatusBadgeComponent],
  template: `
  <main class="container">
    <a routerLink="/driver/trips" class="muted">← Chuyến của tôi</a>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (leg(); as d) {
      <div class="page-head"><div><div class="kicker">Xe số {{ d.leg.slotNo }} · {{ d.leg.vehicle?.plateNumber }}</div><h1>Đơn {{ d.shipmentCode }}</h1></div>
        <div class="actions-row"><span class="badge">{{ statusLabels[d.leg.status] }}</span> <app-shipment-status [status]="d.orderStatus" /></div></div>

      <section class="card">
        <h2>Việc tiếp theo</h2>
        @if (action(); as a) {
          @if (a.photo) {
            <div class="field"><label for="leg-photo">Ảnh {{ a.photo === 'PICKUP_PHOTO' ? 'nhận hàng' : 'giao hàng' }}{{ a.photo === 'DELIVERY_PHOTO' && d.requireDeliveryPhoto ? ' (bắt buộc)' : '' }}</label>
              <input id="leg-photo" type="file" accept="image/jpeg,image/png,image/webp" (change)="upload($event, a.photo)" [disabled]="busy()" /></div>
            @if (pending().length) { <app-photo-strip [photos]="pending()" /> }
          }
          <div class="field"><label for="leg-note">Ghi chú</label><input id="leg-note" name="note" [(ngModel)]="note" maxlength="500" /></div>
          <button class="btn btn-primary btn-block" type="button" (click)="act(a.step)" [disabled]="busy() || needsPhoto()">{{ a.label }}</button>
          @if (needsPhoto()) { <p class="error small">Cần tải ít nhất một ảnh giao hàng.</p> }
        } @else if (d.nextAction === 'AWAIT_CONFIRMATION') {
          <p>Đã gửi mã xác nhận riêng cho xe này tới khách hàng. Người nhận nhập mã trong ứng dụng hoặc đọc mã để khách xác nhận.</p>
        } @else { <p>Chuyến của xe đã hoàn tất. Cảm ơn bạn!</p> }
      </section>

      @if (d.leg.status === 'IN_TRANSIT') {
        <section class="card">
          <h2>Chia sẻ vị trí</h2>
          <p class="muted small">Vị trí chỉ được gửi khi trang đang mở. Khách hàng thấy vị trí của từng xe riêng.</p>
          @if (sharing.isSharing(d.shipmentId)) {
            <p>Đang chia sẻ @if (sharing.lastSentAt(); as at) { · lần gửi gần nhất {{ at | date: 'HH:mm:ss' }} }</p>
            <button class="btn btn-ghost" type="button" (click)="stopSharing()">Dừng chia sẻ</button>
          } @else {
            <button class="btn btn-primary" type="button" (click)="startSharing()">Bật chia sẻ vị trí</button>
          }
          @if (sharing.message()) { <p class="error small">{{ sharing.message() }}</p> }
        </section>
      }

      <section class="card">
        <h2>Lộ trình</h2>
        <ol class="stops">
          @for (s of d.stops; track s.sequenceNo) {
            <li><strong>{{ s.type === 'PICKUP' ? 'Lấy hàng' : 'Giao hàng' }}</strong> – {{ s.address }}
              @if (s.contactName || s.contactPhone) { <div class="muted small">{{ s.contactName }} @if (s.contactPhone) { · <a [href]="'tel:' + s.contactPhone">{{ s.contactPhone }}</a> }</div> }</li>
          }
        </ol>
        <p class="muted small">Khách hàng: {{ d.customerName }} @if (d.customerPhone) { · <a [href]="'tel:' + d.customerPhone">{{ d.customerPhone }}</a> }<br>
          Tài xế xe chính: {{ d.leadDriverName }} @if (d.leadDriverPhone) { · <a [href]="'tel:' + d.leadDriverPhone">{{ d.leadDriverPhone }}</a> }</p>
      </section>

      @if (d.leg.photos.length) { <section class="card"><h2>Ảnh của xe</h2><app-photo-strip [photos]="d.leg.photos" /></section> }
    } @else if (!error()) { <div class="card" aria-busy="true"><div class="skeleton-row"></div></div> }
  </main>`,
  styles: [`.stops{padding-left:18px;display:grid;gap:8px}.small{font-size:12px}`],
})
export class DriverLegComponent implements OnInit, OnDestroy {
  private readonly api = inject(VehicleLegApi);
  private readonly route = inject(ActivatedRoute);
  protected readonly sharing = inject(LocationSharingService);
  protected readonly statusLabels = LEG_STATUS_LABELS;
  protected readonly leg = signal<DriverLeg | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly pending = signal<Photo[]>([]);
  protected note = '';
  protected readonly action = computed(() => { const d = this.leg(); return d ? ACTIONS[d.nextAction] ?? null : null; });
  protected readonly needsPhoto = computed(() => {
    const d = this.leg();
    return !!d && d.nextAction === 'DELIVER' && d.requireDeliveryPhoto && !this.pending().some(p => p.fileType === 'DELIVERY_PHOTO');
  });
  private id = '';

  ngOnInit(): void {
    this.id = this.route.snapshot.paramMap.get('shipmentId') ?? '';
    this.reload();
  }

  ngOnDestroy(): void { if (this.sharing.isSharing(this.id)) this.sharing.stop(); }

  reload(): void {
    this.api.detail(this.id).subscribe({ next: d => this.leg.set(d), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  upload(event: Event, purpose: PhotoPurpose): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;
    this.busy.set(true);
    this.api.upload(this.id, purpose, file).subscribe({
      next: p => { this.busy.set(false); this.pending.update(list => [...list, p]); input.value = ''; },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }

  act(step: LegStep): void {
    const a = this.action();
    const attachments = a?.photo ? this.pending().filter(p => p.fileType === a.photo).map(p => p.id) : [];
    this.busy.set(true);
    this.error.set(null);
    this.api.act(this.id, step, { note: this.note || null, attachments }).subscribe({
      next: d => {
        this.busy.set(false); this.leg.set(d); this.note = ''; this.pending.set([]);
        if (d.leg.status === 'IN_TRANSIT') this.startSharing();
        if (d.leg.status !== 'IN_TRANSIT' && this.sharing.isSharing(this.id)) this.sharing.stop();
      },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }

  startSharing(): void {
    const d = this.leg();
    if (d) this.sharing.start(d.shipmentId, d.policy, (id, body) => this.api.location(id, body));
  }

  stopSharing(): void { this.sharing.stop(); }
}
