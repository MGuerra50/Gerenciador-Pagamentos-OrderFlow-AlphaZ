package com.alphaz.orderflow.order.dto;

public enum OrderSort {
    CREATED_AT("createdAt"), TOTAL("total");

    private final String property;

    OrderSort(String property) { this.property = property; }

    public String property() { return property; }
}
