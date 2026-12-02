package com.truckgo.invoice;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface InvoiceProfileRepository extends JpaRepository<InvoiceProfile, UUID> { }
