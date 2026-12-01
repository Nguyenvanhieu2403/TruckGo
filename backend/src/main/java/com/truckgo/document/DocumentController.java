package com.truckgo.document;

import com.truckgo.common.response.ApiResponse;
import com.truckgo.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@RestController
@SecurityRequirement(name = "bearerAuth")
@Tag(name = "Driver documents", description = "Ảnh giấy tờ tài xế và phương tiện để quản trị viên duyệt")
public class DocumentController {
    private final DocumentService documents;

    public DocumentController(DocumentService documents) { this.documents = documents; }

    @GetMapping("/api/v1/drivers/me/documents")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Giấy tờ của tài xế")
    public ApiResponse<List<DocumentResponse>> mine(@AuthenticationPrincipal AuthenticatedUser me, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", documents.listDriver(me.id()), request.getRequestURI());
    }

    @PutMapping(value = "/api/v1/drivers/me/documents/{type}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Tải/thay ảnh giấy tờ tài xế", description = "LICENSE_FRONT, LICENSE_BACK, ID_CARD_FRONT, ID_CARD_BACK. JPEG/PNG/WebP ≤ 5 MB.")
    public ApiResponse<DocumentResponse> uploadDriver(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable DocumentType type,
                                                      @RequestParam("file") MultipartFile file, HttpServletRequest request) {
        return ApiResponse.success("Document uploaded", documents.uploadDriver(me.id(), type, file), request.getRequestURI());
    }

    @DeleteMapping("/api/v1/drivers/me/documents/{type}")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Xóa ảnh giấy tờ tài xế", description = "Chỉ khi hồ sơ chưa gửi duyệt hoặc bị từ chối.")
    public ApiResponse<Void> deleteDriver(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable DocumentType type, HttpServletRequest request) {
        documents.deleteDriver(me.id(), type);
        return ApiResponse.success("Document deleted", null, request.getRequestURI());
    }

    @GetMapping("/api/v1/drivers/me/documents/files/{documentId}")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Nội dung ảnh giấy tờ của mình")
    public ResponseEntity<InputStreamResource> ownContent(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID documentId) {
        return stream(documents.openOwn(me.id(), documentId));
    }

    @GetMapping("/api/v1/vehicles/{vehicleId}/documents")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Giấy tờ của phương tiện")
    public ApiResponse<List<DocumentResponse>> vehicleDocuments(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID vehicleId, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", documents.listVehicle(me.id(), vehicleId), request.getRequestURI());
    }

    @PutMapping(value = "/api/v1/vehicles/{vehicleId}/documents/{type}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Tải/thay ảnh giấy tờ phương tiện", description = "VEHICLE_REGISTRATION, VEHICLE_INSPECTION, VEHICLE_INSURANCE, VEHICLE_PHOTO.")
    public ApiResponse<DocumentResponse> uploadVehicle(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID vehicleId, @PathVariable DocumentType type,
                                                       @RequestParam("file") MultipartFile file, HttpServletRequest request) {
        return ApiResponse.success("Document uploaded", documents.uploadVehicle(me.id(), vehicleId, type, file), request.getRequestURI());
    }

    @DeleteMapping("/api/v1/vehicles/{vehicleId}/documents/{type}")
    @PreAuthorize("hasRole('DRIVER')")
    @Operation(summary = "Xóa ảnh giấy tờ phương tiện")
    public ApiResponse<Void> deleteVehicle(@AuthenticationPrincipal AuthenticatedUser me, @PathVariable UUID vehicleId, @PathVariable DocumentType type, HttpServletRequest request) {
        documents.deleteVehicle(me.id(), vehicleId, type);
        return ApiResponse.success("Document deleted", null, request.getRequestURI());
    }

    @GetMapping("/api/v1/admin/drivers/{driverProfileId}/documents")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Giấy tờ của hồ sơ tài xế (duyệt)")
    public ApiResponse<List<DocumentResponse>> adminDriver(@PathVariable UUID driverProfileId, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", documents.adminListDriver(driverProfileId), request.getRequestURI());
    }

    @GetMapping("/api/v1/admin/vehicles/{vehicleId}/documents")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Giấy tờ của phương tiện (duyệt)")
    public ApiResponse<List<DocumentResponse>> adminVehicle(@PathVariable UUID vehicleId, HttpServletRequest request) {
        return ApiResponse.success("Request completed successfully", documents.adminListVehicle(vehicleId), request.getRequestURI());
    }

    @GetMapping("/api/v1/admin/documents/{documentId}/content")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Nội dung ảnh giấy tờ (duyệt)")
    public ResponseEntity<InputStreamResource> adminContent(@PathVariable UUID documentId) {
        return stream(documents.adminOpen(documentId));
    }

    static ResponseEntity<InputStreamResource> stream(DocumentService.Content content) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .contentLength(content.size())
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(content.fileName(), StandardCharsets.UTF_8).build().toString())
                .body(new InputStreamResource(content.stream()));
    }
}
