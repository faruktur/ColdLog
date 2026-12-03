package com.fleetstream.rules;

/**
 * Kural tablosundaki ölçüm türleri. Değerler {@code rule.measurement} CHECK kısıtıyla
 * birebir aynı (deploy/local/initdb/01-schema.sql) - liste orada kapalı bir CHECK, çünkü
 * yeni bir ölçüm türü eklemek kontrat değişikliğidir.
 *
 * <p>PRESENCE ölçülen bir büyüklük değil, okumanın varlığıdır (Stale Asset - FR-11,
 * hld.md 5.2): eşiği yok, süresi var.
 */
public enum Measurement {
    TEMPERATURE_C("temperatureC"),
    HUMIDITY_PCT("humidityPct"),
    SPEED("speed"),
    PRESENCE("presence");

    private final String dbValue;

    Measurement(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    /** Bilinmeyen değer şema ile kod arasında sapma demektir; sessizce yutulmaz. */
    public static Measurement fromDb(String value) {
        for (Measurement m : values()) {
            if (m.dbValue.equals(value)) {
                return m;
            }
        }
        throw new IllegalArgumentException("bilinmeyen measurement: " + value);
    }
}
