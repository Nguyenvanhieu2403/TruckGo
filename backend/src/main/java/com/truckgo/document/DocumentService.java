package com.truckgo.document;

import com.truckgo.common.domain.VerificationStatus;
import com.truckgo.common.exception.ConflictException;
import com.truckgo.common.exception.FieldErrorException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.driver.DriverProfile;
import com.truckgo.driver.DriverProfileRepository;
import com.truckgo.storage.ImageUpload;
import com.truckgo.storage.StorageDeletionQueue;
import com.truckgo.storage.StorageDeletionTask;
import com.truckgo.storage.StorageService;
import com.truckgo.vehicle.Vehicle;
import com.truckgo.vehicle.VehicleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Driver and vehicle documents (licence, ID card, registration, inspection…) uploaded for admin review.
 * <ul>
 *   <li>One file per slot; uploading again replaces it and the old object is queued for deletion after commit.</li>
 *   <li>Not editable while the profile/vehicle is waiting for review. Replacing a document of an approved profile or
 *   vehicle sends it back to review (same rule as editing the licence or the vehicle data).</li>
 *   <li>Files are private: streamed by the API to the owner or an admin only.</li>
 *   <li>Bytes go to storage outside any transaction; if the metadata insert fails the object is deleted again.</li>
 * </ul>
 */
@Service
public class DocumentService {
    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);

    public record Content(String fileName, String contentType, long size, InputStream stream) { }

    private final DriverDocumentRepository documents;
    private final DriverProfileRepository profiles;
    private final VehicleRepository vehicles;
    private final StorageService storage;
    private final StorageDeletionQueue deletions;
    private final DocumentProperties properties;
    private final TransactionTemplate tx;
    private final Clock clock;

    public DocumentService(DriverDocumentRepository documents, DriverProfileRepository profiles, VehicleRepository vehicles, StorageService storage,
                           StorageDeletionQueue deletions, DocumentProperties properties, PlatformTransactionManager transactions, Clock clock) {
        this.documents = documents;
        this.profiles = profiles;
        this.vehicles = vehicles;
        this.storage = storage;
        this.deletions = deletions;
        this.properties = properties;
        this.tx = new TransactionTemplate(transactions);
        this.clock = clock;
    }

    // ------------------------------------------------------------------ driver (owner)

    @Transactional(readOnly = true)
    public List<DocumentResponse> listDriver(UUID userId) {
        return documents.findDriverDocuments(profile(userId).getId()).stream().map(DocumentResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<DocumentResponse> listVehicle(UUID userId, UUID vehicleId) {
        return documents.findVehicleDocuments(ownedVehicle(profile(userId), vehicleId).getId()).stream().map(DocumentResponse::from).toList();
    }

    public DocumentResponse uploadDriver(UUID userId, DocumentType type, MultipartFile file) {
        if (type.isVehicleDocument()) throw FieldErrorException.invalid("type", "Loại giấy tờ này thuộc về phương tiện");
        UUID profileId = tx.execute(s -> editableProfile(profile(userId)).getId());
        ImageUpload.Stored stored = ImageUpload.store(storage, file, properties.maxSize(), properties.allowedTypes(),
                ext -> "drivers/" + profileId + "/documents/" + UUID.randomUUID() + "." + ext);
        return save(stored, () -> {
            DriverProfile profile = editableProfile(profiles.findById(profileId).orElseThrow());
            DriverDocument previous = documents.findDriverSlot(profileId, type).orElse(null);
            DriverDocument saved = replace(previous, new DriverDocument(UUID.randomUUID(), profileId, null, type, stored.key(), stored.fileName(), stored.contentType(), stored.size(), clock.instant()));
            if (profile.getVerificationStatus() == VerificationStatus.APPROVED) profile.markSubmitted();
            return saved;
        });
    }

    public DocumentResponse uploadVehicle(UUID userId, UUID vehicleId, DocumentType type, MultipartFile file) {
        if (!type.isVehicleDocument()) throw FieldErrorException.invalid("type", "Loại giấy tờ này thuộc về tài xế");
        UUID profileId = tx.execute(s -> {
            DriverProfile profile = profile(userId);
            editableVehicle(ownedVehicle(profile, vehicleId));
            return profile.getId();
        });
        ImageUpload.Stored stored = ImageUpload.store(storage, file, properties.maxSize(), properties.allowedTypes(),
                ext -> "drivers/" + profileId + "/vehicles/" + vehicleId + "/" + UUID.randomUUID() + "." + ext);
        return save(stored, () -> {
            Vehicle vehicle = editableVehicle(vehicles.findByIdAndDriverId(vehicleId, profileId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phương tiện")));
            DriverDocument previous = documents.findVehicleSlot(vehicleId, type).orElse(null);
            DriverDocument saved = replace(previous, new DriverDocument(UUID.randomUUID(), profileId, vehicleId, type, stored.key(), stored.fileName(), stored.contentType(), stored.size(), clock.instant()));
            if (vehicle.getVerificationStatus() == VerificationStatus.APPROVED) vehicle.markSubmitted();
            return saved;
        });
    }

    @Transactional
    public void deleteDriver(UUID userId, DocumentType type) {
        DriverProfile profile = profile(userId);
        requireDraft(profile.getVerificationStatus());
        DriverDocument doc = documents.findDriverSlot(profile.getId(), type).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giấy tờ"));
        remove(doc);
    }

    @Transactional
    public void deleteVehicle(UUID userId, UUID vehicleId, DocumentType type) {
        Vehicle vehicle = ownedVehicle(profile(userId), vehicleId);
        requireDraft(vehicle.getVerificationStatus());
        DriverDocument doc = documents.findVehicleSlot(vehicleId, type).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giấy tờ"));
        remove(doc);
    }

    @Transactional(readOnly = true)
    public Content openOwn(UUID userId, UUID documentId) {
        DriverDocument doc = documents.findById(documentId).filter(d -> d.getDriverProfileId().equals(profile(userId).getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giấy tờ"));
        return content(doc);
    }

    // ------------------------------------------------------------------ admin

    @Transactional(readOnly = true)
    public List<DocumentResponse> adminListDriver(UUID driverProfileId) {
        if (!profiles.existsById(driverProfileId)) throw new ResourceNotFoundException("Không tìm thấy hồ sơ tài xế");
        return documents.findDriverDocuments(driverProfileId).stream().map(DocumentResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public List<DocumentResponse> adminListVehicle(UUID vehicleId) {
        if (!vehicles.existsById(vehicleId)) throw new ResourceNotFoundException("Không tìm thấy phương tiện");
        return documents.findVehicleDocuments(vehicleId).stream().map(DocumentResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public Content adminOpen(UUID documentId) {
        return content(documents.findById(documentId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy giấy tờ")));
    }

    // ------------------------------------------------------------------ internals

    private DocumentResponse save(ImageUpload.Stored stored, java.util.function.Supplier<DriverDocument> insert) {
        try {
            DriverDocument saved = tx.execute(s -> insert.get());
            log.info("Document uploaded documentId={} type={} size={}", saved.getId(), saved.getDocType(), saved.getFileSize());
            return DocumentResponse.from(saved);
        } catch (RuntimeException ex) {
            deletions.compensate(stored.key(), null);
            throw ex;
        }
    }

    private DriverDocument replace(DriverDocument previous, DriverDocument next) {
        if (previous != null) {
            documents.delete(previous);
            documents.flush();
            deletions.enqueue(List.of(previous.getFileKey()), StorageDeletionTask.Reason.DOCUMENT_REPLACED, null);
        }
        return documents.saveAndFlush(next);
    }

    private void remove(DriverDocument doc) {
        documents.delete(doc);
        deletions.enqueue(List.of(doc.getFileKey()), StorageDeletionTask.Reason.DOCUMENT_REPLACED, null);
    }

    private Content content(DriverDocument doc) {
        return new Content(doc.getFileName(), doc.getContentType(), doc.getFileSize(), storage.get(doc.getFileKey()));
    }

    private DriverProfile profile(UUID userId) {
        return profiles.findByUserId(userId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hồ sơ tài xế"));
    }

    private Vehicle ownedVehicle(DriverProfile profile, UUID vehicleId) {
        return vehicles.findByIdAndDriverId(vehicleId, profile.getId()).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy phương tiện"));
    }

    private static DriverProfile editableProfile(DriverProfile profile) {
        if (profile.getVerificationStatus() == VerificationStatus.PENDING_REVIEW) throw new ConflictException("Hồ sơ đang chờ duyệt, không thể thay đổi giấy tờ lúc này");
        return profile;
    }

    private static Vehicle editableVehicle(Vehicle vehicle) {
        if (vehicle.getVerificationStatus() == VerificationStatus.PENDING_REVIEW) throw new ConflictException("Phương tiện đang chờ duyệt, không thể thay đổi giấy tờ lúc này");
        return vehicle;
    }

    private static void requireDraft(VerificationStatus status) {
        if (status == VerificationStatus.PENDING_REVIEW || status == VerificationStatus.APPROVED)
            throw new ConflictException("Chỉ xóa được giấy tờ khi hồ sơ chưa gửi duyệt hoặc bị từ chối; hãy tải ảnh mới để thay thế");
    }
}
