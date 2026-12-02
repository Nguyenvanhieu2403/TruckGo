-- Sprint 9: refunds can go back through the online gateway the order was paid with (VNPay, MoMo, ZaloPay).
ALTER TABLE payment_refunds DROP CONSTRAINT chk_refunds_method;
ALTER TABLE payment_refunds ADD CONSTRAINT chk_refunds_method CHECK (method IN ('CASH', 'BANK_TRANSFER', 'ONLINE'));
ALTER TABLE payment_refunds ADD COLUMN gateway VARCHAR(20);
ALTER TABLE payment_refunds ADD COLUMN gateway_refund_id VARCHAR(64);
ALTER TABLE payment_refunds ADD COLUMN gateway_status VARCHAR(30);
