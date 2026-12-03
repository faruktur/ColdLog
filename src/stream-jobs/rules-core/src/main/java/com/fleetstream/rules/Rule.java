package com.fleetstream.rules;

import java.util.UUID;

/**
 * Kural tanımı (FR-08). Şemadaki rule satırının kod karşılığı.
 *
 * <p>{@code comparison} ve {@code threshold} yalnızca PRESENCE kuralında null'dur -
 * şemadaki {@code rule_presence_shape} kısıtının aynısı. Kurallar dışarıdan (PostgreSQL)
 * geldiği için aynı değişmez burada da zorlanır: bozuk bir satır kural motorunun ortasında
 * NullPointerException olarak değil, okunduğu yerde hata olarak görünür.
 */
public record Rule(
        UUID id,
        String assetType,
        Measurement measurement,
        Comparison comparison,
        Double threshold,
        int durationSeconds,
        boolean enabled,
        long version) {

    public Rule {
        if (durationSeconds <= 0) {
            throw new IllegalArgumentException("durationSeconds > 0 olmali: " + durationSeconds);
        }
        boolean presence = measurement == Measurement.PRESENCE;
        if (presence != (comparison == null && threshold == null)) {
            throw new IllegalArgumentException(
                    "presence kuralinin esigi olamaz, olcumlu kuralin esigi zorunlu: " + measurement);
        }
    }
}
