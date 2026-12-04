package com.fleetstream.hotpath;

import com.fleetstream.hotpath.ReadingClassifier.Verdict;
import com.fleetstream.rules.Reading;
import java.time.Instant;
import org.apache.flink.api.common.functions.OpenContext;
import org.apache.flink.api.common.state.ValueState;
import org.apache.flink.api.common.state.ValueStateDescriptor;
import org.apache.flink.metrics.Counter;
import org.apache.flink.streaming.api.functions.KeyedProcessFunction;
import org.apache.flink.util.Collector;
import org.apache.flink.util.OutputTag;

/**
 * Asset son-durum state'i ve H-13 ayrımı (C4 §7 — Asset State Processor).
 *
 * <p>Slice 1'in bu adımında (T1.3.5) state yalnızca {@code last_event_time} ve
 * {@code last_event_id} tutuyor: sıra dışı tespitinin ihtiyacı bu ikisi (hld.md §2.3).
 * Kural streak'i (T1.3.6), stale timer (T1.3.8) ve projeksiyon alanları sırası gelince
 * aynı operator'e eklenecek — H-06 ikisinin de aynı keyed state'te durmasını istiyor.
 *
 * <p>İki ayrı {@code ValueState} (Long + String) tutuluyor, tek bir state nesnesi değil:
 * yerleşik serializer'lar yeterli, Kryo'ya düşen bir state tipi yok.
 */
class AssetStateProcessor extends KeyedProcessFunction<String, Reading, Reading> {

    /** Sıra dışı okumalar .outoforder topic'ine bu etiketle ayrılır (H-03). */
    static final OutputTag<String> OUT_OF_ORDER = new OutputTag<String>("outoforder") {
    };

    private transient ValueState<Long> lastEventTimeMs;
    private transient ValueState<String> lastEventId;
    private transient Counter duplicateTotal;
    private transient Counter outOfOrderOlder;
    private transient Counter outOfOrderSameTime;

    @Override
    public void open(OpenContext openContext) {
        lastEventTimeMs = getRuntimeContext().getState(new ValueStateDescriptor<>("lastEventTimeMs", Long.class));
        lastEventId = getRuntimeContext().getState(new ValueStateDescriptor<>("lastEventId", String.class));
        // Ad gövdesi dokümanın sözü; prefix/suffix reporter'ın işi (metrik-envanteri.md §1).
        duplicateTotal = getRuntimeContext().getMetricGroup().counter("fleetstream_duplicate_total");
        outOfOrderOlder = reasonCounter(Verdict.OUT_OF_ORDER_OLDER);
        outOfOrderSameTime = reasonCounter(Verdict.OUT_OF_ORDER_SAME_TIME);
    }

    private Counter reasonCounter(Verdict verdict) {
        return getRuntimeContext().getMetricGroup()
                .addGroup("reason", verdict.reason)
                .counter("fleetstream_outoforder_total");
    }

    @Override
    public void processElement(Reading reading, Context ctx, Collector<Reading> out) throws Exception {
        Long lastMs = lastEventTimeMs.value();
        Instant last = lastMs == null ? null : Instant.ofEpochMilli(lastMs);
        Verdict verdict = ReadingClassifier.classify(last, lastEventId.value(), reading);

        switch (verdict) {
            case NORMAL -> {
                lastEventTimeMs.update(reading.eventTime().toEpochMilli());
                lastEventId.update(reading.eventId().toString());
                out.collect(reading);
            }
            // Duplicate state'i güncellemez ve kuralı değerlendirmez, ama cihazın konuştuğunun
            // kanıtıdır: stale timer'ı yenileyen yol T1.3.8'de buraya eklenecek (hld.md §2.3).
            case DUPLICATE -> duplicateTotal.inc();
            case OUT_OF_ORDER_OLDER -> {
                outOfOrderOlder.inc();
                ctx.output(OUT_OF_ORDER, ReadingJson.toOutOfOrderJson(reading, verdict.reason));
            }
            case OUT_OF_ORDER_SAME_TIME -> {
                outOfOrderSameTime.inc();
                ctx.output(OUT_OF_ORDER, ReadingJson.toOutOfOrderJson(reading, verdict.reason));
            }
            default -> throw new IllegalStateException("bilinmeyen verdict: " + verdict);
        }
    }
}
