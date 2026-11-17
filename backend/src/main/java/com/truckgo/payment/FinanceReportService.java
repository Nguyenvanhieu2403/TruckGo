package com.truckgo.payment;

import com.truckgo.common.response.PageResponse;
import com.truckgo.payment.dto.PaymentDtos.DriverBalance;
import com.truckgo.payment.dto.PaymentDtos.FinanceSummary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reconciliation for admins: what was paid and how in a period, what the ledger booked in that period, and what is
 * outstanding right now (unpaid orders, balances owed in each direction, open payout requests). All figures come from
 * the database in one read-only transaction so they are consistent with each other.
 */
@Service
public class FinanceReportService {
    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    private final JdbcTemplate jdbc;

    public FinanceReportService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public FinanceSummary summary(Instant from, Instant to) {
        Timestamp f = Timestamp.from(from);
        Timestamp t = Timestamp.from(to);
        Map<String, Object> paid = jdbc.queryForMap("""
                SELECT count(*) AS n, coalesce(sum(amount), 0) AS amount, coalesce(sum(commission_amount), 0) AS commission,
                       coalesce(sum(amount) FILTER (WHERE method = 'CASH'), 0) AS cash,
                       coalesce(sum(amount) FILTER (WHERE method = 'BANK_TRANSFER'), 0) AS transfer
                  FROM shipment_payments WHERE status = 'PAID' AND paid_at >= ? AND paid_at < ?""", f, t);
        Map<String, Object> unpaid = jdbc.queryForMap("""
                SELECT count(*) AS n, coalesce(sum(amount), 0) AS amount, count(*) FILTER (WHERE status = 'AWAITING_CONFIRMATION') AS awaiting
                  FROM shipment_payments WHERE status <> 'PAID'""");
        Map<String, Object> booked = jdbc.queryForMap("""
                SELECT coalesce(sum(amount) FILTER (WHERE entry_type = 'EARNING'), 0) AS earnings,
                       coalesce(sum(amount) FILTER (WHERE entry_type = 'CASH_COLLECTED'), 0) AS cash,
                       coalesce(sum(amount) FILTER (WHERE entry_type = 'PAYOUT'), 0) AS payouts,
                       coalesce(sum(amount) FILTER (WHERE entry_type = 'DEPOSIT'), 0) AS deposits,
                       coalesce(sum(amount) FILTER (WHERE entry_type = 'ADJUSTMENT'), 0) AS adjustments
                  FROM wallet_entries WHERE created_at >= ? AND created_at < ?""", f, t);
        Map<String, Object> balances = jdbc.queryForMap("""
                SELECT coalesce(sum(b) FILTER (WHERE b > 0), 0) AS owed_to, coalesce(sum(-b) FILTER (WHERE b < 0), 0) AS owed_by
                  FROM (SELECT sum(amount) AS b FROM wallet_entries GROUP BY driver_id) x""");
        Map<String, Object> open = jdbc.queryForMap("SELECT count(*) AS n, coalesce(sum(amount), 0) AS amount FROM driver_payouts WHERE status = 'REQUESTED'");
        return new FinanceSummary(from, to,
                count(paid.get("n")), money(paid.get("amount")), money(paid.get("commission")), money(paid.get("cash")), money(paid.get("transfer")),
                count(unpaid.get("n")), money(unpaid.get("amount")), count(unpaid.get("awaiting")),
                money(booked.get("earnings")), money(booked.get("cash")).negate(), money(booked.get("payouts")).negate(), money(booked.get("deposits")),
                money(booked.get("adjustments")),
                money(balances.get("owed_to")), money(balances.get("owed_by")), count(open.get("n")), money(open.get("amount")));
    }

    /** Drivers with a ledger, largest absolute balance first. owing: true = drivers who owe the platform, false = owed by it. */
    @Transactional(readOnly = true)
    public PageResponse<DriverBalance> balances(Boolean owing, int page, int size) {
        int p = Math.max(page, 0);
        int s = Math.min(Math.max(size, 1), 100);
        String having = owing == null ? "" : owing ? "HAVING sum(e.amount) < 0" : "HAVING sum(e.amount) > 0";
        String base = "FROM wallet_entries e JOIN driver_profiles d ON d.id = e.driver_id JOIN users u ON u.id = d.user_id "
                + "GROUP BY e.driver_id, u.full_name, u.phone " + having;
        Long total = jdbc.queryForObject("SELECT count(*) FROM (SELECT e.driver_id " + base + ") x", Long.class);
        List<DriverBalance> items = jdbc.query("SELECT e.driver_id, u.full_name, u.phone, sum(e.amount) AS balance, max(e.created_at) AS last_at " + base
                + " ORDER BY abs(sum(e.amount)) DESC, e.driver_id LIMIT ? OFFSET ?", this::balance, s, (long) p * s);
        long n = total == null ? 0 : total;
        return new PageResponse<>(items, p, s, n, (int) ((n + s - 1) / s));
    }

    /** Every ledger line in the period as CSV (UTF-8 with BOM so spreadsheet apps read Vietnamese correctly). */
    @Transactional(readOnly = true)
    public String ledgerCsv(Instant from, Instant to) {
        StringBuilder csv = new StringBuilder("﻿");
        csv.append("Thời điểm,Tài xế,Điện thoại,Loại,Số tiền,Mã đơn,Ghi chú\n");
        jdbc.query("""
                SELECT e.created_at, u.full_name, u.phone, e.entry_type, e.amount, s.shipment_code, e.note
                  FROM wallet_entries e JOIN driver_profiles d ON d.id = e.driver_id JOIN users u ON u.id = d.user_id
                  LEFT JOIN shipments s ON s.id = e.shipment_id
                 WHERE e.created_at >= ? AND e.created_at < ? ORDER BY e.created_at, e.id""", rs -> {
            csv.append(CSV_TIME.format(rs.getTimestamp("created_at").toInstant())).append(',')
                    .append(cell(rs.getString("full_name"))).append(',')
                    .append(cell(rs.getString("phone"))).append(',')
                    .append(rs.getString("entry_type")).append(',')
                    .append(rs.getBigDecimal("amount").toPlainString()).append(',')
                    .append(cell(rs.getString("shipment_code"))).append(',')
                    .append(cell(rs.getString("note"))).append('\n');
        }, Timestamp.from(from), Timestamp.from(to));
        return csv.toString();
    }

    /** Quotes a CSV cell and neutralises formula injection (=, +, -, @ at the start). */
    static String cell(String value) {
        if (value == null) return "";
        String v = value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) v = "'" + v;
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    private DriverBalance balance(ResultSet rs, int row) throws SQLException {
        Timestamp last = rs.getTimestamp("last_at");
        return new DriverBalance(rs.getObject("driver_id", UUID.class), rs.getString("full_name"), rs.getString("phone"), rs.getBigDecimal("balance"),
                last == null ? null : last.toInstant());
    }

    private static long count(Object value) { return value == null ? 0 : ((Number) value).longValue(); }

    private static BigDecimal money(Object value) {
        if (value == null) return BigDecimal.ZERO;
        return value instanceof BigDecimal b ? b : new BigDecimal(value.toString());
    }
}
