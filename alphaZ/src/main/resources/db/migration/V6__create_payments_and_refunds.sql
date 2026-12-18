CREATE TABLE payments (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders(id),
    amount NUMERIC(24, 2) NOT NULL,
    status VARCHAR(16) NOT NULL,
    processor_reference VARCHAR(100),
    result_code VARCHAR(80),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uk_payments_order UNIQUE (order_id),
    CONSTRAINT ck_payments_amount CHECK (amount BETWEEN 0.01 AND 9999999999999999999999.99),
    CONSTRAINT ck_payments_result CHECK (
        (status = 'PENDING' AND processed_at IS NULL AND processor_reference IS NULL AND result_code IS NULL)
        OR (status IN ('APPROVED', 'DECLINED') AND processed_at IS NOT NULL
            AND processor_reference IS NOT NULL AND length(btrim(processor_reference)) > 0
            AND result_code IS NOT NULL AND length(btrim(result_code)) > 0)
    ),
    CONSTRAINT ck_payments_chronology CHECK (processed_at IS NULL OR processed_at >= created_at)
);

CREATE TABLE refunds (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES payments(id),
    amount NUMERIC(24, 2) NOT NULL,
    status VARCHAR(16) NOT NULL,
    processor_reference VARCHAR(100),
    result_code VARCHAR(80),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    processed_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_refunds_amount CHECK (amount BETWEEN 0.01 AND 9999999999999999999999.99),
    CONSTRAINT ck_refunds_result CHECK (
        (status = 'PENDING' AND processed_at IS NULL AND processor_reference IS NULL AND result_code IS NULL)
        OR (status IN ('APPROVED', 'DECLINED') AND processed_at IS NOT NULL
            AND processor_reference IS NOT NULL AND length(btrim(processor_reference)) > 0
            AND result_code IS NOT NULL AND length(btrim(result_code)) > 0)
    ),
    CONSTRAINT ck_refunds_chronology CHECK (processed_at IS NULL OR processed_at >= created_at)
);

CREATE UNIQUE INDEX uk_refunds_one_approved ON refunds (payment_id) WHERE status = 'APPROVED';
CREATE INDEX ix_refunds_payment_created ON refunds (payment_id, created_at, id);
