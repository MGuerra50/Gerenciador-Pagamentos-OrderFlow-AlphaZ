package com.alphaz.orderflow.inventory.api;

import java.math.BigDecimal;
import java.util.UUID;

public record ReservedProduct(UUID productId, String name, BigDecimal unitPrice, int quantity) {
}
