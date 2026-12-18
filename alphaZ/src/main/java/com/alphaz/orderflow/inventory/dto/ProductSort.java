package com.alphaz.orderflow.inventory.dto;

public enum ProductSort {
    NAME("name"), PRICE("price"), CREATED_AT("createdAt");

    private final String property;

    ProductSort(String property) { this.property = property; }

    public String property() { return property; }
}
