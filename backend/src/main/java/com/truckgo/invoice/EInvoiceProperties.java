package com.truckgo.invoice;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/**
 * app.einvoice: provider "none" (no invoices), "simulated" (local numbering and a printable HTML invoice marked as
 * having no legal value, for development) or the code of a real adapter. The seller fields print on the invoice;
 * vatRate applies to transport services (order prices are VAT-inclusive); series is the invoice symbol (e.g. 1C26TTG).
 */
@ConfigurationProperties("app.einvoice")
public record EInvoiceProperties(String provider, String sellerName, String sellerTaxCode, String sellerAddress, String series, BigDecimal vatRate, String itemName) {
    public EInvoiceProperties {
        if (provider == null || provider.isBlank()) provider = "none";
        if (sellerName == null || sellerName.isBlank()) sellerName = "CÔNG TY TNHH TRUCKGO";
        if (series == null || series.isBlank()) series = "1C26TTG";
        if (vatRate == null) vatRate = new BigDecimal("0.08");
        if (vatRate.signum() < 0 || vatRate.compareTo(BigDecimal.ONE) >= 0) throw new IllegalArgumentException("app.einvoice.vat-rate must be in [0, 1)");
        if (itemName == null || itemName.isBlank()) itemName = "Cước vận chuyển hàng hóa đường bộ";
    }

    public boolean enabled() { return !"none".equalsIgnoreCase(provider.trim()); }
}
