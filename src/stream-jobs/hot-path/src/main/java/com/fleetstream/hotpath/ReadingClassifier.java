package com.fleetstream.hotpath;

import com.fleetstream.rules.Reading;
import java.time.Instant;

/**
 * H-13: duplicate ile sıra dışı okumanın ayrımı (hld.md §2.3). Saf fonksiyon — state'i
 * processor tutar, kararı burası verir.
 *
 * <p>Tek {@code lastEventId} yeterli, çünkü yakalaması gereken yalnızca <b>ardışık</b>
 * duplicate: cihaz FIFO buffer'lı ve Asset ↔ Device 1:1 (C-03), consumer replay'inde ise
 * state ile offset birlikte geri sarılır (ADR-0003) ve okumalar yeniden normal akış olur.
 */
final class ReadingClassifier {

    enum Verdict {
        /** event_time ilerledi — geç gelmiş olsa bile normal akış. */
        NORMAL(null),
        /** Aynı event_time + aynı eventId: cihaz retry'ı (D-02'nin beklenen sonucu). */
        DUPLICATE(null),
        OUT_OF_ORDER_OLDER("older_event_time"),
        OUT_OF_ORDER_SAME_TIME("same_time_different_id");

        /** fleetstream_outoforder_total'ın reason label değeri (metrik-envanteri.md §1). */
        final String reason;

        Verdict(String reason) {
            this.reason = reason;
        }
    }

    private ReadingClassifier() {
    }

    static Verdict classify(Instant lastEventTime, String lastEventId, Reading reading) {
        if (lastEventTime == null) {
            return Verdict.NORMAL;
        }
        if (reading.eventTime().isAfter(lastEventTime)) {
            return Verdict.NORMAL;
        }
        if (reading.eventTime().equals(lastEventTime)) {
            return reading.eventId().toString().equals(lastEventId)
                    ? Verdict.DUPLICATE
                    : Verdict.OUT_OF_ORDER_SAME_TIME;
        }
        return Verdict.OUT_OF_ORDER_OLDER;
    }
}
