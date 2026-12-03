package com.fleetstream.rules;

/** Eşik karşılaştırması. B-02 / C-01: kural modeli eşik + sürekli süre ile sınırlı. */
public enum Comparison {
    GT("gt"),
    LT("lt");

    private final String dbValue;

    Comparison(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static Comparison fromDb(String value) {
        for (Comparison c : values()) {
            if (c.dbValue.equals(value)) {
                return c;
            }
        }
        throw new IllegalArgumentException("bilinmeyen comparison: " + value);
    }
}
