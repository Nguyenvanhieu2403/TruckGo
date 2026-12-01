package com.truckgo.document;

import java.util.EnumSet;
import java.util.Set;

/** Driver documents (no vehicle) and vehicle documents (VEHICLE_*). */
public enum DocumentType {
    LICENSE_FRONT("GPLX mặt trước"), LICENSE_BACK("GPLX mặt sau"), ID_CARD_FRONT("CCCD mặt trước"), ID_CARD_BACK("CCCD mặt sau"),
    VEHICLE_REGISTRATION("Giấy đăng ký xe"), VEHICLE_INSPECTION("Giấy chứng nhận đăng kiểm"), VEHICLE_INSURANCE("Bảo hiểm xe"), VEHICLE_PHOTO("Ảnh xe");

    /** Needed before a driver profile can be submitted for review. */
    public static final Set<DocumentType> REQUIRED_FOR_DRIVER = EnumSet.of(LICENSE_FRONT, LICENSE_BACK, ID_CARD_FRONT);
    /** Needed before a vehicle can be submitted for review. */
    public static final Set<DocumentType> REQUIRED_FOR_VEHICLE = EnumSet.of(VEHICLE_REGISTRATION, VEHICLE_INSPECTION);

    private final String label;

    DocumentType(String label) { this.label = label; }

    public String label() { return label; }
    public boolean isVehicleDocument() { return name().startsWith("VEHICLE_"); }
}
