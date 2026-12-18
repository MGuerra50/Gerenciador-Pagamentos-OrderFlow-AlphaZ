CREATE TABLE orders (
    id UUID PRIMARY KEY,
    customer_id UUID NOT NULL REFERENCES users(id),
    status VARCHAR(16) NOT NULL,
    total NUMERIC(24, 2) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    confirmed_at TIMESTAMP WITH TIME ZONE,
    canceled_at TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_orders_total CHECK (total BETWEEN 0.01 AND 9999999999999999999999.99),
    CONSTRAINT ck_orders_status_dates CHECK (
        (status = 'PENDING' AND confirmed_at IS NULL AND canceled_at IS NULL)
        OR (status = 'CONFIRMED' AND confirmed_at IS NOT NULL AND canceled_at IS NULL)
        OR (status = 'CANCELED' AND canceled_at IS NOT NULL)
    ),
    CONSTRAINT ck_orders_chronology CHECK (
        updated_at >= created_at
        AND (confirmed_at IS NULL OR confirmed_at BETWEEN created_at AND updated_at)
        AND (canceled_at IS NULL OR canceled_at BETWEEN created_at AND updated_at)
        AND (confirmed_at IS NULL OR canceled_at IS NULL OR canceled_at >= confirmed_at)
    )
);

CREATE INDEX ix_orders_customer_created ON orders (customer_id, created_at DESC, id DESC);
CREATE INDEX ix_orders_created ON orders (created_at DESC, id DESC);

CREATE TABLE order_items (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders(id),
    position INTEGER NOT NULL,
    product_id UUID NOT NULL REFERENCES products(id),
    product_name VARCHAR(160) NOT NULL,
    unit_price NUMERIC(12, 2) NOT NULL,
    quantity INTEGER NOT NULL,
    CONSTRAINT uk_order_items_position UNIQUE (order_id, position),
    CONSTRAINT uk_order_items_product UNIQUE (order_id, product_id),
    CONSTRAINT ck_order_items_position CHECK (position BETWEEN 0 AND 99),
    CONSTRAINT ck_order_items_product_name CHECK (length(btrim(product_name)) > 0),
    CONSTRAINT ck_order_items_price CHECK (unit_price BETWEEN 0.01 AND 9999999999.99),
    CONSTRAINT ck_order_items_quantity CHECK (quantity > 0)
);
