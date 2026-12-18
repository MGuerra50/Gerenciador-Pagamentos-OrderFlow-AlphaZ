package com.alphaz.orderflow.order.repository;

import java.util.Optional;
import java.util.UUID;
import java.sql.SQLException;

import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PurchaseRequestRepository {

    private final JdbcTemplate jdbc;

    public PurchaseRequestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void limitLockWait() {
        jdbc.execute("SET LOCAL lock_timeout = '5s'");
    }

    public Optional<StoredPurchase> find(UUID customerId, UUID key) {
        return jdbc.query("""
                SELECT request_payload, order_id, response_body FROM purchase_requests
                WHERE customer_id = ? AND idempotency_key = ?
                """, (result, row) -> new StoredPurchase(result.getString("request_payload"),
                        result.getObject("order_id", UUID.class), result.getString("response_body")), customerId, key)
                .stream().findFirst();
    }

    public boolean claim(UUID customerId, UUID key, String requestPayload) {
        try {
            return jdbc.update("""
                    INSERT INTO purchase_requests (customer_id, idempotency_key, request_payload)
                    VALUES (?, ?, ?) ON CONFLICT (customer_id, idempotency_key) DO NOTHING
                    """, customerId, key, requestPayload) == 1;
        } catch (DataAccessException exception) {
            if (isLockFailure(exception)) {
                throw new CannotAcquireLockException("Não foi possível reservar a chave da compra agora.", exception);
            }
            throw exception;
        }
    }

    private boolean isLockFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql
                    && ("55P03".equals(sql.getSQLState()) || "40P01".equals(sql.getSQLState()))) {
                return true;
            }
        }
        return false;
    }

    public void complete(UUID customerId, UUID key, UUID orderId, String responseBody) {
        int changed = jdbc.update("""
                UPDATE purchase_requests SET order_id = ?, response_body = ?
                WHERE customer_id = ? AND idempotency_key = ? AND order_id IS NULL AND response_body IS NULL
                """, orderId, responseBody, customerId, key);
        if (changed != 1) {
            throw new IllegalStateException("Não foi possível concluir o registro da compra.");
        }
    }
}
