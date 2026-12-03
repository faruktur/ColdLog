package com.fleetstream.rules;

import java.time.Instant;
import java.util.UUID;

/**
 * Kural değerlendirmesinin dışa verdiği tek sonuç tipi.
 *
 * <p>VIOLATION: Alert Sink'in H-01 mantığına girer (aralığı genişlet veya yeni Alert ac).
 * RESOLUTION: Alert'i Resolved yapar. Ayrı iki tip yazılmadı, çünkü sink ikisini de aynı
 * (asset, rule, period) adresiyle işliyor - ayrım tek alanla taşınıyor.
 *
 * <p>{@code eventTime} VIOLATION'da ihlal okumasının event-time'ıdır; aralık bu eksende
 * büyür (H-01). RESOLUTION'da period'a dokunulmaz - zaten son ihlal okumasına kadar
 * genişlemişti (H-02, hld.md 4.1).
 */
public record Signal(Kind kind, UUID ruleId, UUID tenantId, UUID assetId, Instant eventTime, int sourceLagSeconds) {

    public enum Kind { VIOLATION, RESOLUTION }

    static Signal violation(Rule rule, Reading reading) {
        return of(Kind.VIOLATION, rule, reading);
    }

    static Signal resolution(Rule rule, Reading reading) {
        return of(Kind.RESOLUTION, rule, reading);
    }

    private static Signal of(Kind kind, Rule rule, Reading reading) {
        return new Signal(kind, rule.id(), reading.tenantId(), reading.assetId(),
                reading.eventTime(), reading.sourceLagSeconds());
    }
}
