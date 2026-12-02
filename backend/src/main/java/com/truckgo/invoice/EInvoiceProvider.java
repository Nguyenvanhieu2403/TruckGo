package com.truckgo.invoice;

/**
 * Connects TruckGo to an e-invoice service (Viettel S-Invoice, VNPT Invoice, MISA meInvoice, BKAV eHoaDon…).
 * Implement it as a Spring bean active for {@code app.einvoice.provider=<code>} and map the {@link EInvoice} fields
 * (buyer, item, pre-tax amount, VAT rate and amount, total) to the provider's "create and sign" API. The provider's
 * series/number/lookup code come back in {@link Issued}. {@link #document} returns the official file (usually PDF).
 */
public interface EInvoiceProvider {
    record Issued(String series, String invoiceNo, String lookupCode, String providerRef) { }
    record Document(String contentType, String fileName, byte[] content) { }

    String code();

    /** Throws on failure; the invoice is then marked FAILED with the message and can be retried. */
    Issued issue(EInvoice invoice, EInvoiceProperties seller);

    void cancel(EInvoice invoice, String reason);

    Document document(EInvoice invoice, EInvoiceProperties seller);
}
