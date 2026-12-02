import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API_BASE, ApiResponse, PageResponse } from '../api.service';
import { ShipmentStatus } from './shipment.api';
import { EtaView, LocationAck, LocationPayload, MilestonePayload, Photo, PhotoPurpose, Tracking, TrackingPolicy, TripVehicle } from './trip.api';

export type LegStatus = 'ASSIGNED' | 'ARRIVED' | 'PICKED_UP' | 'IN_TRANSIT' | 'DELIVERED' | 'CONFIRMED';
export type LegStep = 'arrived' | 'pickup' | 'start' | 'deliver' | 'tracking-pause' | 'tracking-resume';

export interface LegPosition { state: 'NOT_STARTED' | 'LIVE' | 'STALE' | 'OFFLINE' | 'PAUSED' | 'ENDED'; latitude: number | null; longitude: number | null; accuracy: number | null; recordedAt: string | null; ageSeconds: number | null; }
export interface Leg {
  id: string; slotNo: number; status: LegStatus; driverName: string | null; driverPhone: string | null; vehicle: TripVehicle | null;
  arrivedAt: string | null; pickedUpAt: string | null; startedAt: string | null; deliveredAt: string | null; confirmedAt: string | null;
  position: LegPosition; codePending: boolean; codeExpiresAt: string | null; attemptsLeft: number; codeLocked: boolean; resendAvailableAt: string | null; photos: Photo[]; eta: EtaView | null;
}
export interface LeadVehicle { driverName: string | null; driverPhone: string | null; vehicle: TripVehicle | null; status: ShipmentStatus; confirmed: boolean; tracking: Tracking; }
export interface VehiclesView { shipmentId: string; shipmentCode: string; status: ShipmentStatus; vehicleCount: number; lead: LeadVehicle; legs: Leg[]; waitingVehicles: number; }
export interface StopBrief { sequenceNo: number; type: 'PICKUP' | 'DELIVERY'; address: string; contactName: string | null; contactPhone: string | null; latitude: number | null; longitude: number | null; }
export interface DriverLeg {
  shipmentId: string; shipmentCode: string; orderStatus: ShipmentStatus; pickupTime: string; deliveryDeadline: string | null;
  customerName: string | null; customerPhone: string | null; leadDriverName: string | null; leadDriverPhone: string | null; stops: StopBrief[];
  leg: Leg; nextAction: 'ARRIVE' | 'PICKUP' | 'START' | 'DELIVER' | 'AWAIT_CONFIRMATION' | 'DONE'; requireDeliveryPhoto: boolean; policy: TrackingPolicy;
}
export interface DriverLegSummary { shipmentId: string; shipmentCode: string; status: LegStatus; orderStatus: ShipmentStatus; pickupTime: string; pickupAddress: string | null; deliveryAddress: string | null; plateNumber: string | null; }

export const LEG_STATUS_LABELS: Record<LegStatus, string> = {
  ASSIGNED: 'Chờ đến điểm lấy', ARRIVED: 'Đã đến điểm lấy', PICKED_UP: 'Đã nhận hàng', IN_TRANSIT: 'Đang vận chuyển', DELIVERED: 'Đã giao, chờ xác nhận', CONFIRMED: 'Đã xác nhận',
};

const enc = encodeURIComponent;

@Injectable({ providedIn: 'root' })
export class VehicleLegApi {
  private readonly http = inject(HttpClient);
  private readonly driver = `${API_BASE}/driver/legs`;

  mine(active: boolean): Observable<PageResponse<DriverLegSummary>> {
    return this.http.get<ApiResponse<PageResponse<DriverLegSummary>>>(this.driver, { params: { active, size: 20 } }).pipe(map(r => r.data));
  }
  detail(shipmentId: string): Observable<DriverLeg> { return this.http.get<ApiResponse<DriverLeg>>(`${this.driver}/${enc(shipmentId)}`).pipe(map(r => r.data)); }
  act(shipmentId: string, step: LegStep, body: MilestonePayload = {}): Observable<DriverLeg> {
    return this.http.post<ApiResponse<DriverLeg>>(`${this.driver}/${enc(shipmentId)}/${step}`, body).pipe(map(r => r.data));
  }
  location(shipmentId: string, body: LocationPayload): Observable<LocationAck> {
    return this.http.post<ApiResponse<LocationAck>>(`${this.driver}/${enc(shipmentId)}/location`, body).pipe(map(r => r.data));
  }
  upload(shipmentId: string, purpose: PhotoPurpose, file: File): Observable<Photo> {
    const form = new FormData();
    form.append('file', file);
    return this.http.post<ApiResponse<Photo>>(`${this.driver}/${enc(shipmentId)}/photos`, form, { params: { purpose } }).pipe(map(r => r.data));
  }

  customerVehicles(shipmentId: string): Observable<VehiclesView> {
    return this.http.get<ApiResponse<VehiclesView>>(`${API_BASE}/customer/shipments/${enc(shipmentId)}/vehicles`).pipe(map(r => r.data));
  }
  confirm(shipmentId: string, legId: string, otp: string, note?: string): Observable<VehiclesView> {
    return this.http.post<ApiResponse<VehiclesView>>(`${API_BASE}/customer/shipments/${enc(shipmentId)}/vehicles/${enc(legId)}/confirm`, { otp, note: note || null }).pipe(map(r => r.data));
  }
  resend(shipmentId: string, legId: string): Observable<VehiclesView> {
    return this.http.post<ApiResponse<VehiclesView>>(`${API_BASE}/customer/shipments/${enc(shipmentId)}/vehicles/${enc(legId)}/otp/resend`, null).pipe(map(r => r.data));
  }
  adminVehicles(shipmentId: string): Observable<VehiclesView> {
    return this.http.get<ApiResponse<VehiclesView>>(`${API_BASE}/admin/trips/${enc(shipmentId)}/vehicles`).pipe(map(r => r.data));
  }
  forceConfirm(shipmentId: string, legId: string, reason: string): Observable<VehiclesView> {
    return this.http.post<ApiResponse<VehiclesView>>(`${API_BASE}/admin/trips/${enc(shipmentId)}/vehicles/${enc(legId)}/force-confirm`, { reason }).pipe(map(r => r.data));
  }
}
