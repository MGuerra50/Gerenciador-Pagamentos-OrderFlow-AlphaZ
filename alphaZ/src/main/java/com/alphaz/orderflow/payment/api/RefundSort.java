package com.alphaz.orderflow.payment.api;

public enum RefundSort {
    CREATED_AT("createdAt"), STATUS("status");

    private final String property;

    RefundSort(String property) { this.property = property; }

    public String property() { return property; }
}
