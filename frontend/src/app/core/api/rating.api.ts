import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API_BASE, ApiResponse } from '../api.service';

export type RatingClosedReason = 'SHIPMENT_NOT_COMPLETED' | 'RATING_WINDOW_CLOSED';
export interface RatingView { id: string; driverId: string; stars: number; comment: string | null; createdAt: string; }
export interface RateableDriver { driverId: string; fullName: string | null; plateNumber: string | null; rating: RatingView | null; canRate: boolean; }
export interface ShipmentRatings { shipmentId: string; shipmentCode: string; rateUntil: string | null; closedReason: RatingClosedReason | null; drivers: RateableDriver[]; }
export interface ReceivedRating { id: string; shipmentCode: string | null; stars: number; comment: string | null; createdAt: string; }
export interface DriverRatings { count: number; average: number | null; items: ReceivedRating[]; page: number; size: number; totalElements: number; totalPages: number; }

@Injectable({ providedIn: 'root' })
export class RatingApi {
  private readonly http = inject(HttpClient);

  forShipment(shipmentId: string): Observable<ShipmentRatings> {
    return this.http.get<ApiResponse<ShipmentRatings>>(`${API_BASE}/customer/shipments/${shipmentId}/ratings`).pipe(map(r => r.data));
  }

  rate(shipmentId: string, body: { driverId: string; stars: number; comment?: string }): Observable<RatingView> {
    return this.http.post<ApiResponse<RatingView>>(`${API_BASE}/customer/shipments/${shipmentId}/ratings`, body).pipe(map(r => r.data));
  }

  mine(page = 0, size = 20): Observable<DriverRatings> {
    const params = new HttpParams().set('page', page).set('size', size);
    return this.http.get<ApiResponse<DriverRatings>>(`${API_BASE}/drivers/me/ratings`, { params }).pipe(map(r => r.data));
  }
}
