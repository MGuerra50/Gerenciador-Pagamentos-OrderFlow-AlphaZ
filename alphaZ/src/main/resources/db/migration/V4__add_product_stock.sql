ALTER TABLE products
    ADD COLUMN available_quantity INTEGER NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_products_available_quantity CHECK (available_quantity >= 0);
