package com.truckgo.payment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Commission rate for orders of a vehicle type and/or a pickup province; null = any. */
@Entity
@Table(name = "commission_rules")
public class CommissionRule {
    @Id private UUID id;
    @Column(name = "vehicle_type_code") private String vehicleTypeCode;
    @Column private String province;
    @Column(name = "province_key") private String provinceKey;
    @Column(nullable = false) private BigDecimal rate;
    @Column(nullable = false) private boolean active;
    @Column private String note;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    protected CommissionRule() { }

    public CommissionRule(String vehicleTypeCode, String province, BigDecimal rate, String note, Instant now) {
        this.id = UUID.randomUUID();
        this.createdAt = now;
        update(vehicleTypeCode, province, rate, note, true, now);
    }

    public void update(String vehicleTypeCode, String province, BigDecimal rate, String note, boolean active, Instant now) {
        this.vehicleTypeCode = vehicleTypeCode;
        this.province = province;
        this.provinceKey = ProvinceKey.of(province);
        this.rate = rate;
        this.note = note;
        this.active = active;
        this.updatedAt = now;
    }

    /** 3 = type and province, 2 = province only, 1 = type only, 0 = catch-all. Province beats type: local markets differ more. */
    int specificity() { return (provinceKey != null ? 2 : 0) + (vehicleTypeCode != null ? 1 : 0); }

    boolean matches(String vehicleType, String pickupProvinceKey) {
        return active && (vehicleTypeCode == null || vehicleTypeCode.equals(vehicleType))
                && (provinceKey == null || provinceKey.equals(pickupProvinceKey));
    }

    public UUID getId() { return id; }
    public String getVehicleTypeCode() { return vehicleTypeCode; }
    public String getProvince() { return province; }
    public String getProvinceKey() { return provinceKey; }
    public BigDecimal getRate() { return rate; }
    public boolean isActive() { return active; }
    public String getNote() { return note; }
    public Instant getUpdatedAt() { return updatedAt; }
}
