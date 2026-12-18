package com.example.hisabx.model;

/** A customer or supplier (or both). */
public record Party(long id, String name, String type, String phone, String email,
                    String address, boolean active) {

    public static final String CUSTOMER = "CUSTOMER";
    public static final String SUPPLIER = "SUPPLIER";
    public static final String BOTH = "BOTH";

    public String typeLabel() {
        return switch (type) {
            case CUSTOMER -> "Customer";
            case SUPPLIER -> "Supplier";
            case BOTH -> "Customer & Supplier";
            default -> type;
        };
    }

    @Override
    public String toString() {
        return name;
    }
}
