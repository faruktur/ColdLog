package com.fleetstream.hotpath;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fleetstream.hotpath.ReadingClassifier.Verdict;
import com.fleetstream.rules.Reading;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** H-13 (hld.md §2.3): duplicate ↔ sıra dışı ayrımı. Davranış testi. */
class ReadingClassifierTest {

    private static final Instant T0 = Instant.parse("2026-12-03T10:00:00Z");
    private static final UUID EVENT = UUID.fromString("4e1b8f9a-0000-4000-8000-000000000001");

    private static Reading reading(UUID eventId, Instant eventTime) {
        return new Reading(eventId, UUID.randomUUID(), UUID.randomUUID(), "ReeferContainer",
                eventTime, eventTime.plusSeconds(3), 41.0, 29.0, 60.0, 9.0, 50.0);
    }

    @Test
    void ilkOkuma_normalAkis() {
        assertEquals(Verdict.NORMAL, ReadingClassifier.classify(null, null, reading(EVENT, T0)));
    }

    @Test
    void ilerlemisEventTime_normalAkis() {
        assertEquals(Verdict.NORMAL,
                ReadingClassifier.classify(T0, EVENT.toString(), reading(UUID.randomUUID(), T0.plusSeconds(5))));
    }

    @Test
    void ayniEventTimeVeAyniEventId_duplicate() {
        // Cihaz retry'ı (D-02): anomali değil, beklenen sonuç — outoforder'a yazılmaz.
        assertEquals(Verdict.DUPLICATE, ReadingClassifier.classify(T0, EVENT.toString(), reading(EVENT, T0)));
    }

    @Test
    void ayniEventTimeFarkliEventId_siraDisi() {
        assertEquals(Verdict.OUT_OF_ORDER_SAME_TIME,
                ReadingClassifier.classify(T0, EVENT.toString(), reading(UUID.randomUUID(), T0)));
    }

    @Test
    void gecmisEventTime_siraDisi() {
        assertEquals(Verdict.OUT_OF_ORDER_OLDER,
                ReadingClassifier.classify(T0, EVENT.toString(), reading(UUID.randomUUID(), T0.minusSeconds(1))));
    }

    @Test
    void gecAmaSirali_okumaNormalAkistir() {
        // 24 saat öncesine ait bir okuma, o Asset için daha yenisi işlenmediyse geçerlidir
        // (hld.md §2.1 — "geç ama sıralı"nın maliyeti sıfır).
        assertEquals(Verdict.NORMAL,
                ReadingClassifier.classify(null, null, reading(EVENT, T0.minusSeconds(86_400))));
    }

    @Test
    void reasonDegerleri_metrikEnvanteriyleAyni() {
        assertEquals("older_event_time", Verdict.OUT_OF_ORDER_OLDER.reason);
        assertEquals("same_time_different_id", Verdict.OUT_OF_ORDER_SAME_TIME.reason);
    }
}
