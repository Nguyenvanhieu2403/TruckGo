package com.truckgo.payment;

import com.truckgo.admin.AdminAuditService;
import com.truckgo.common.exception.BusinessRuleException;
import com.truckgo.common.exception.ResourceNotFoundException;
import com.truckgo.shipment.Shipment;
import com.truckgo.shipment.ShipmentStop;
import com.truckgo.shipment.StopType;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Picks the commission rate of an order (Sprint 9): the most specific active rule for its vehicle type and pickup
 * province (type+province, then province, then type, then a catch-all rule), else app.finance.commission-rate.
 * The rate is snapshotted on the payment when it opens; later rule changes never touch existing payments.
 */
@Service
public class CommissionPolicy {
    public record Resolved(BigDecimal rate, UUID ruleId) { }
    public record RuleView(UUID id, String vehicleTypeCode, String province, BigDecimal rate, boolean active, String note) {
        static RuleView from(CommissionRule r) { return new RuleView(r.getId(), r.getVehicleTypeCode(), r.getProvince(), r.getRate(), r.isActive(), r.getNote()); }
    }
    public record RuleCommand(String vehicleTypeCode, String province, BigDecimal rate, String note, Boolean active) { }

    private final CommissionRuleRepository rules;
    private final FinanceProperties properties;
    private final AdminAuditService audit;
    private final Clock clock;

    public CommissionPolicy(CommissionRuleRepository rules, FinanceProperties properties, AdminAuditService audit, Clock clock) {
        this.rules = rules;
        this.properties = properties;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Resolved resolve(Shipment shipment) {
        String province = shipment.getStops().stream().filter(s -> s.getStopType() == StopType.PICKUP).findFirst().map(ShipmentStop::getProvince).orElse(null);
        return resolve(shipment.getVehicleTypeCode(), ProvinceKey.of(province));
    }

    Resolved resolve(String vehicleType, String provinceKey) {
        return rules.findByActiveTrue().stream().filter(r -> r.matches(vehicleType, provinceKey))
                .max(Comparator.comparingInt(CommissionRule::specificity))
                .map(r -> new Resolved(r.getRate(), r.getId()))
                .orElse(new Resolved(properties.commissionRate(), null));
    }

    @Transactional(readOnly = true)
    public List<RuleView> list() { return rules.findAllByOrderByActiveDescVehicleTypeCodeAscProvinceKeyAsc().stream().map(RuleView::from).toList(); }

    public BigDecimal defaultRate() { return properties.commissionRate(); }

    @Transactional
    public RuleView create(UUID adminId, RuleCommand c) {
        CommissionRule rule = new CommissionRule(blank(c.vehicleTypeCode()), blank(c.province()), rate(c.rate()), blank(c.note()), clock.instant());
        return save(adminId, rule, "COMMISSION_RULE_CREATED");
    }

    @Transactional
    public RuleView update(UUID adminId, UUID id, RuleCommand c) {
        CommissionRule rule = rules.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy quy tắc hoa hồng"));
        rule.update(blank(c.vehicleTypeCode()), blank(c.province()), rate(c.rate()), blank(c.note()), c.active() == null || c.active(), clock.instant());
        return save(adminId, rule, "COMMISSION_RULE_UPDATED");
    }

    private RuleView save(UUID adminId, CommissionRule rule, String action) {
        try {
            rules.saveAndFlush(rule);
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessRuleException(HttpStatus.CONFLICT, "COMMISSION_RULE_DUPLICATE", "Đã có quy tắc đang bật cho cùng loại xe và tỉnh");
        }
        audit.record(adminId, action, "COMMISSION_RULE", rule.getId(),
                (rule.getVehicleTypeCode() == null ? "*" : rule.getVehicleTypeCode()) + "/" + (rule.getProvince() == null ? "*" : rule.getProvince()) + " = " + rule.getRate());
        return RuleView.from(rule);
    }

    private static BigDecimal rate(BigDecimal r) {
        if (r == null || r.signum() < 0 || r.compareTo(BigDecimal.ONE) > 0)
            throw new BusinessRuleException(HttpStatus.UNPROCESSABLE_ENTITY, "COMMISSION_RATE_INVALID", "Tỉ lệ hoa hồng phải từ 0 đến 1 (ví dụ 0.12 = 12%)");
        return r.setScale(4, RoundingMode.HALF_UP);
    }

    private static String blank(String v) { return v == null || v.isBlank() ? null : v.trim(); }
}
