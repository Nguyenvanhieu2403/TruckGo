package com.truckgo.invoice;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Development stand-in for a real e-invoice service: numbers come from a database sequence, the lookup code is
 * random, and the document is a printable HTML page clearly marked as a simulation without legal value.
 */
@Component
@ConditionalOnProperty(value = "app.einvoice.provider", havingValue = "simulated")
class SimulatedEInvoiceProvider implements EInvoiceProvider {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("'Ngày' dd 'tháng' MM 'năm' yyyy").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    SimulatedEInvoiceProvider(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override public String code() { return "simulated"; }

    @Override
    public Issued issue(EInvoice invoice, EInvoiceProperties seller) {
        Long next = jdbc.queryForObject("SELECT nextval('einvoice_number_seq')", Long.class);
        StringBuilder lookup = new StringBuilder("SIM");
        for (int i = 0; i < 9; i++) lookup.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        return new Issued(seller.series(), String.format("%08d", next), lookup.toString(), "SIM-" + invoice.getId());
    }

    @Override public void cancel(EInvoice invoice, String reason) { }

    @Override
    public Document document(EInvoice i, EInvoiceProperties seller) {
        String buyer = i.getBuyerType() == InvoiceProfile.BuyerType.COMPANY
                ? row("Tên đơn vị", i.getCompanyName()) + row("Mã số thuế", i.getTaxCode()) + row("Người mua hàng", i.getBuyerName())
                : row("Người mua hàng", i.getBuyerName());
        String html = """
                <!DOCTYPE html><html lang="vi"><head><meta charset="utf-8"><title>Hóa đơn %s</title>
                <style>body{font-family:Arial,sans-serif;max-width:780px;margin:24px auto;color:#111}h1{text-align:center;margin:4px 0}
                .warn{border:2px solid #b91c1c;color:#b91c1c;padding:8px;text-align:center;font-weight:bold;margin-bottom:12px}
                table{width:100%%;border-collapse:collapse;margin-top:12px}td,th{border:1px solid #999;padding:6px;text-align:left}.num{text-align:right}
                .meta{display:flex;justify-content:space-between}.k{color:#555;width:160px}.info td{border:none;padding:2px 0}@media print{.noprint{display:none}}</style></head>
                <body><div class="warn">HÓA ĐƠN GIẢ LẬP – KHÔNG CÓ GIÁ TRỊ PHÁP LÝ</div>
                <h1>HÓA ĐƠN GIÁ TRỊ GIA TĂNG</h1><p style="text-align:center">%s</p>
                <div class="meta"><span>Ký hiệu: <b>%s</b></span><span>Số: <b>%s</b></span><span>Mã tra cứu: <b>%s</b></span></div>
                <table class="info">%s%s%s</table><hr>
                <table class="info">%s%s%s%s</table>
                <table><thead><tr><th>STT</th><th>Tên hàng hóa, dịch vụ</th><th class="num">Thành tiền</th></tr></thead>
                <tbody><tr><td>1</td><td>%s</td><td class="num">%s</td></tr></tbody>
                <tfoot><tr><td colspan="2">Cộng tiền hàng</td><td class="num">%s</td></tr>
                <tr><td colspan="2">Thuế suất GTGT %s – Tiền thuế GTGT</td><td class="num">%s</td></tr>
                <tr><th colspan="2">Tổng tiền thanh toán</th><th class="num">%s</th></tr></tfoot></table>
                <p class="noprint" style="margin-top:20px"><button onclick="window.print()">In / Lưu PDF</button></p></body></html>
                """.formatted(e(i.getInvoiceNo()), i.getIssuedAt() == null ? "" : DATE.format(i.getIssuedAt()), e(i.getSeries()), e(i.getInvoiceNo()), e(i.getLookupCode()),
                row("Đơn vị bán", seller.sellerName()), row("Mã số thuế", seller.sellerTaxCode()), row("Địa chỉ", seller.sellerAddress()),
                buyer, row("Địa chỉ", i.getAddress()), row("Email", i.getEmail()), row("Hình thức thanh toán", "TM/CK"),
                e(i.getItemName()), vnd(i.getAmountBeforeTax()), vnd(i.getAmountBeforeTax()), percent(i.getVatRate()), vnd(i.getVatAmount()), vnd(i.getTotalAmount()));
        return new Document("text/html;charset=UTF-8", "hoa-don-" + i.getInvoiceNo() + ".html", html.getBytes(StandardCharsets.UTF_8));
    }

    private static String row(String k, String v) { return v == null || v.isBlank() ? "" : "<tr><td class=\"k\">" + k + ":</td><td>" + e(v) + "</td></tr>"; }

    private static String e(String v) { return v == null ? "" : HtmlUtils.htmlEscape(v, "UTF-8"); }

    private static String vnd(BigDecimal v) { return NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(v); }

    private static String percent(BigDecimal rate) { return rate.movePointRight(2).stripTrailingZeros().toPlainString() + "%"; }
}
