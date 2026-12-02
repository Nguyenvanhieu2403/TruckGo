package com.truckgo.catalog;

import com.fasterxml.jackson.core.type.TypeReference;
import com.truckgo.catalog.dto.CatalogDtos.BodyTypeDto;
import com.truckgo.catalog.dto.CatalogDtos.ItemCategoryDto;
import com.truckgo.catalog.dto.CatalogDtos.ServiceDefinitionDto;
import com.truckgo.catalog.dto.CatalogDtos.VehicleTypeDto;
import com.truckgo.common.exception.ResourceNotFoundException;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Single source of truth for order catalogs: served to the SPA and used by the backend to validate orders. */
@Service
public class CatalogService {
    public enum Catalog { ITEM_CATEGORIES, VEHICLE_TYPES, VEHICLE_BODY_TYPES, SHIPMENT_SERVICES }

    private final ItemCategoryRepository categories;
    private final CatalogVehicleTypeRepository vehicleTypes;
    private final VehicleBodyTypeRepository bodyTypes;
    private final ServiceDefinitionRepository services;
    private final CatalogCache cache;

    public CatalogService(ItemCategoryRepository categories, CatalogVehicleTypeRepository vehicleTypes, VehicleBodyTypeRepository bodyTypes,
                          ServiceDefinitionRepository services, CatalogCache cache) {
        this.categories = categories;
        this.vehicleTypes = vehicleTypes;
        this.bodyTypes = bodyTypes;
        this.services = services;
        this.cache = cache;
    }

    @Transactional(readOnly = true)
    public List<ItemCategoryDto> itemCategories() {
        return cache.get("item-categories", new TypeReference<>() { },
                () -> categories.findByActiveTrueOrderBySortOrder().stream().map(ItemCategoryDto::from).toList());
    }

    @Transactional(readOnly = true)
    public List<VehicleTypeDto> vehicleTypes() {
        return cache.get("vehicle-types", new TypeReference<>() { },
                () -> vehicleTypes.findByActiveTrueOrderBySortOrder().stream().map(VehicleTypeDto::from).toList());
    }

    @Transactional(readOnly = true)
    public List<BodyTypeDto> bodyTypes() {
        return cache.get("vehicle-body-types", new TypeReference<>() { },
                () -> bodyTypes.findByActiveTrueOrderBySortOrder().stream().map(BodyTypeDto::from).toList());
    }

    @Transactional(readOnly = true)
    public List<ServiceDefinitionDto> shipmentServices() {
        return cache.get("shipment-services", new TypeReference<>() { },
                () -> services.findByActiveTrueOrderBySortOrder().stream().map(ServiceDefinitionDto::from).toList());
    }

    public Optional<ItemCategoryDto> itemCategory(String code) { return itemCategories().stream().filter(c -> c.code().equals(code)).findFirst(); }
    public Optional<VehicleTypeDto> vehicleType(String code) { return vehicleTypes().stream().filter(v -> v.code().equals(code)).findFirst(); }
    public Optional<BodyTypeDto> bodyType(String code) { return bodyTypes().stream().filter(b -> b.code().equals(code)).findFirst(); }
    public Optional<ServiceDefinitionDto> shipmentService(String code) { return shipmentServices().stream().filter(s -> s.code().equals(code)).findFirst(); }

    /** Activates/deactivates an entry and drops the cache once the change is committed. */
    @Transactional
    public void setActive(Catalog catalog, String code, boolean active) {
        CatalogEntry entry = repository(catalog).findById(code.toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy mục danh mục"));
        entry.setActive(active);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { cache.evictAll(); }
            });
        } else {
            cache.evictAll();
        }
    }

    public void evictCache() { cache.evictAll(); }

    public record AdminServiceView(String code, String name, String group, String valueType, boolean active, String appliesTo, String stopTypes, int sortOrder) { }

    /** Every service definition, active or not, for the admin catalog screen. */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<AdminServiceView> adminServices() {
        return services.findAll().stream().sorted(java.util.Comparator.comparingInt(ServiceDefinition::getSortOrder))
                .map(d -> new AdminServiceView(d.getCode(), d.getName(), d.getGroupCode(), d.getValueType().name(), d.isActive(), d.getAppliesTo(), d.getStopTypes(), d.getSortOrder()))
                .toList();
    }

    @org.springframework.transaction.annotation.Transactional
    public void changeServiceScope(String code, String appliesTo, String stopTypes) {
        if (!List.of("ORDER", "STOP", "BOTH").contains(appliesTo))
            throw com.truckgo.common.exception.FieldErrorException.invalid("appliesTo", "Phạm vi phải là ORDER, STOP hoặc BOTH");
        if (!"ORDER".equals(appliesTo) && (stopTypes == null || !List.of("PICKUP", "DELIVERY", "ANY").contains(stopTypes)))
            throw com.truckgo.common.exception.FieldErrorException.invalid("stopTypes", "Chọn điểm áp dụng: PICKUP, DELIVERY hoặc ANY");
        ServiceDefinition d = services.findById(code.toUpperCase(Locale.ROOT)).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy dịch vụ"));
        d.changeScope(appliesTo, stopTypes);
        services.flush();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { cache.evictAll(); }
            });
        } else {
            cache.evictAll();
        }
    }

    private JpaRepository<? extends CatalogEntry, String> repository(Catalog catalog) {
        return switch (catalog) {
            case ITEM_CATEGORIES -> categories;
            case VEHICLE_TYPES -> vehicleTypes;
            case VEHICLE_BODY_TYPES -> bodyTypes;
            case SHIPMENT_SERVICES -> services;
        };
    }
}
