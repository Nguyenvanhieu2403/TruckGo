import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API_BASE, ApiResponse } from '../api.service';
import { User } from '../auth/auth.models';

export type DriverDocumentType = 'LICENSE_FRONT' | 'LICENSE_BACK' | 'ID_CARD_FRONT' | 'ID_CARD_BACK';
export type VehicleDocumentType = 'VEHICLE_REGISTRATION' | 'VEHICLE_INSPECTION' | 'VEHICLE_INSURANCE' | 'VEHICLE_PHOTO';
export type DocumentType = DriverDocumentType | VehicleDocumentType;

export interface DriverDocument {
  id: string; type: DocumentType; label: string; vehicleId: string | null; fileName: string; contentType: string; fileSize: number; uploadedAt: string;
}

export interface DocumentSlot { type: DocumentType; label: string; required: boolean; }

export const DRIVER_SLOTS: DocumentSlot[] = [
  { type: 'LICENSE_FRONT', label: 'GPLX mặt trước', required: true },
  { type: 'LICENSE_BACK', label: 'GPLX mặt sau', required: true },
  { type: 'ID_CARD_FRONT', label: 'CCCD mặt trước', required: true },
  { type: 'ID_CARD_BACK', label: 'CCCD mặt sau', required: false },
];

export const VEHICLE_SLOTS: DocumentSlot[] = [
  { type: 'VEHICLE_REGISTRATION', label: 'Giấy đăng ký xe', required: true },
  { type: 'VEHICLE_INSPECTION', label: 'Giấy chứng nhận đăng kiểm', required: true },
  { type: 'VEHICLE_INSURANCE', label: 'Bảo hiểm xe', required: false },
  { type: 'VEHICLE_PHOTO', label: 'Ảnh xe', required: false },
];

/** Where a document panel reads from: the driver's own documents, one of their vehicles, or (admin) a profile/vehicle under review. */
export type DocumentScope =
  | { kind: 'driver' } | { kind: 'vehicle'; vehicleId: string }
  | { kind: 'admin-driver'; profileId: string } | { kind: 'admin-vehicle'; vehicleId: string };

@Injectable({ providedIn: 'root' })
export class DocumentApi {
  private readonly http = inject(HttpClient);

  list(scope: DocumentScope): Observable<DriverDocument[]> {
    return this.http.get<ApiResponse<DriverDocument[]>>(this.base(scope)).pipe(map(r => r.data));
  }
  upload(scope: DocumentScope, type: DocumentType, file: File): Observable<DriverDocument> {
    const form = new FormData();
    form.append('file', file);
    return this.http.put<ApiResponse<DriverDocument>>(`${this.base(scope)}/${type}`, form).pipe(map(r => r.data));
  }
  remove(scope: DocumentScope, type: DocumentType): Observable<void> {
    return this.http.delete<ApiResponse<null>>(`${this.base(scope)}/${type}`).pipe(map(() => undefined));
  }
  contentUrl(scope: DocumentScope, doc: DriverDocument): string {
    return scope.kind === 'admin-driver' || scope.kind === 'admin-vehicle'
      ? `${API_BASE}/admin/documents/${doc.id}/content` : `${API_BASE}/drivers/me/documents/files/${doc.id}`;
  }

  uploadAvatar(file: File): Observable<User> {
    const form = new FormData();
    form.append('file', file);
    return this.http.put<ApiResponse<User>>(`${API_BASE}/users/me/avatar`, form).pipe(map(r => r.data));
  }
  removeAvatar(): Observable<User> { return this.http.delete<ApiResponse<User>>(`${API_BASE}/users/me/avatar`).pipe(map(r => r.data)); }

  private base(scope: DocumentScope): string {
    switch (scope.kind) {
      case 'driver': return `${API_BASE}/drivers/me/documents`;
      case 'vehicle': return `${API_BASE}/vehicles/${encodeURIComponent(scope.vehicleId)}/documents`;
      case 'admin-driver': return `${API_BASE}/admin/drivers/${encodeURIComponent(scope.profileId)}/documents`;
      case 'admin-vehicle': return `${API_BASE}/admin/vehicles/${encodeURIComponent(scope.vehicleId)}/documents`;
    }
  }
}
