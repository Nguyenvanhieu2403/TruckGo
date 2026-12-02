package com.truckgo.payment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CommissionRuleRepository extends JpaRepository<CommissionRule, UUID> {
    List<CommissionRule> findByActiveTrue();
    List<CommissionRule> findAllByOrderByActiveDescVehicleTypeCodeAscProvinceKeyAsc();
}
