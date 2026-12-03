package com.fleetstream.rules;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Tek bir Reading - 04-design/reading-contract.md 1'in kod karşılığı.
 *
 * <p>{@code assetType} bilinçli olarak String: Asset Type sistemin kaydı değil cihazın
 * beyanıdır (H-11, kontrat 3). Bilinmeyen bir type enum parse hatası üretmez, yalnızca
 * hiçbir kurala eşleşmez - hot path'in bir cihaz beyanı yüzünden durması daha pahalı.
 *
 * <p>{@code temperatureC} / {@code humidityPct} null olabilir: eksik ölçüm red sebebi
 * değildir (kontrat 2.2), yalnızca o kural değerlendirilemez.
 */
public record Reading(
        UUID eventId,
        UUID tenantId,
        UUID assetId,
        String assetType,
        Instant eventTime,
        Instant ingestTime,
        double lat,
        double lon,
        double speed,
        Double temperatureC,
        Double humidityPct) {

    /** Kuralin baktığı ölçümün değeri; eksikse null. */
    public Double value(Measurement measurement) {
        return switch (measurement) {
            case TEMPERATURE_C -> temperatureC;
            case HUMIDITY_PCT -> humidityPct;
            case SPEED -> speed;
            case PRESENCE -> null;
        };
    }

    /** alert.source_lag_sn (hld.md 3.5) - SLI-01'in filtresi buna bakar. */
    public int sourceLagSeconds() {
        return (int) Duration.between(eventTime, ingestTime).toSeconds();
    }
}
