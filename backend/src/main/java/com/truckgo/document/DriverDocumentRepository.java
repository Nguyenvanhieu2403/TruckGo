package com.truckgo.document;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DriverDocumentRepository extends JpaRepository<DriverDocument, UUID> {
    @Query("select d from DriverDocument d where d.driverProfileId = :profileId and d.vehicleId is null order by d.docType")
    List<DriverDocument> findDriverDocuments(@Param("profileId") UUID profileId);

    @Query("select d from DriverDocument d where d.vehicleId = :vehicleId order by d.docType")
    List<DriverDocument> findVehicleDocuments(@Param("vehicleId") UUID vehicleId);

    @Query("select d from DriverDocument d where d.driverProfileId = :profileId and d.vehicleId is null and d.docType = :type")
    Optional<DriverDocument> findDriverSlot(@Param("profileId") UUID profileId, @Param("type") DocumentType type);

    @Query("select d from DriverDocument d where d.vehicleId = :vehicleId and d.docType = :type")
    Optional<DriverDocument> findVehicleSlot(@Param("vehicleId") UUID vehicleId, @Param("type") DocumentType type);

    @Query("select d.docType from DriverDocument d where d.driverProfileId = :profileId and d.vehicleId is null")
    List<DocumentType> driverTypes(@Param("profileId") UUID profileId);

    @Query("select d.docType from DriverDocument d where d.vehicleId = :vehicleId")
    List<DocumentType> vehicleTypes(@Param("vehicleId") UUID vehicleId);

    @Query("select d.fileKey from DriverDocument d where d.fileKey in :keys")
    List<String> existingKeys(@Param("keys") Collection<String> keys);
}
