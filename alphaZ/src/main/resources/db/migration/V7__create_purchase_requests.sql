CREATE TABLE purchase_requests (
    customer_id UUID NOT NULL REFERENCES users(id),
    idempotency_key UUID NOT NULL,
    request_payload TEXT NOT NULL,
    order_id UUID REFERENCES orders(id),
    response_body TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_purchase_requests PRIMARY KEY (customer_id, idempotency_key),
    CONSTRAINT uk_purchase_requests_order UNIQUE (order_id),
    CONSTRAINT ck_purchase_requests_payload CHECK (length(request_payload) BETWEEN 1 AND 5000),
    CONSTRAINT ck_purchase_requests_result CHECK (
        (order_id IS NULL AND response_body IS NULL)
        OR (order_id IS NOT NULL AND response_body IS NOT NULL AND length(response_body) > 0)
    )
);
