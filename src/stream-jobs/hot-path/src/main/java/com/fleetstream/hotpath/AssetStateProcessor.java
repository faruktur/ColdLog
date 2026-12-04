package com.fleetstream.hotpath;

import com.fleetstream.hotpath.ReadingClassifier.Verdict;
import com.fleetstream.rules.Reading;
import com.fleetstream.rules.Rule;
import com.fleetstream.rules.RuleState;
import com.fleetstream.rules.Rules;
import com.fleetstream.rules.Signal;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.apache.flink.api.common.functions.OpenContext;
import org.apache.flink.api.common.serialization.SerializerConfigImpl;
import org.apache.flink.api.common.state.MapState;
import org.apache.flink.api.common.state.MapStateDescriptor;
import org.apache.flink.api.common.state.ValueState;
import org.apache.flink.api.common.state.ValueStateDescriptor;
import org.apache.flink.api.common.typeinfo.TypeInformation;
import org.apache.flink.api.common.typeinfo.Types;
import org.apache.flink.core.memory.DataOutputSerializer;
import org.apache.flink.metrics.Counter;
import org.apache.flink.streaming.api.functions.co.KeyedBroadcastProcessFunction;
import org.apache.flink.util.Collector;
import org.apache.flink.util.OutputTag;

/**
 * Asset son-durum state'i, H-13 ayrımı ve kural değerlendirmesi (C4 §7 — Asset State
 * Processor). İki state türü de burada durur, çünkü ikisi de {@code tenantId:assetId} ile
 * keyed ve ikisi de aynı event'in işlenmesi sırasında okunup yazılıyor (H-06, hld.md §5.1).
 *
 * <p>Tip {@code KeyedBroadcastProcessFunction}, çünkü kurallar tek bir Rule Poller'dan
 * broadcast state olarak akıyor (C4-06 / H-14) — her paralel instance kendi poll'unu
 * yapmıyor. Kararın bedeli bu sınıfın tipi: broadcast tarafı keyed state'e doğrudan
 * dokunamaz.
 *
 * <p>Stale timer (T1.3.8) ve projeksiyon (H-07) sırası gelince aynı operator'e eklenecek.
 */
class AssetStateProcessor extends KeyedBroadcastProcessFunction<String, Reading, Rule, Signal> {

    /** Sıra dışı okumalar .outoforder topic'ine bu etiketle ayrılır (H-03). */
    static final OutputTag<String> OUT_OF_ORDER = new OutputTag<String>("outoforder") {
    };

    /** Kural başına streak (B-02). Anahtar kural id'si: kural sayısı 5-10 (C-01). */
    private static final MapStateDescriptor<String, RuleState> STREAKS =
            new MapStateDescriptor<>("ruleStreaks", Types.STRING, TypeInformation.of(RuleState.class));

    private transient ValueState<Long> lastEventTimeNanos;
    private transient ValueState<String> lastEventId;
    private transient MapState<String, RuleState> streaks;
    private transient Counter duplicateTotal;
    private transient Counter outOfOrderOlder;
    private transient Counter outOfOrderSameTime;

    /**
     * Bu subtask'ta state'te duran streak entry sayısı. Reporter thread'i okuyor: volatile.
     *
     * <p>Sayaç incremental tutuluyor, çünkü keyed state key'ler arasında taranamaz. Restore
     * sonrası sıfırdan başlar ve her Asset'in ilk okumasıyla yeniden dolar — S-02 (1 okuma /
     * 5 sn) altında bu, bir reporter aralığı mertebesinde bir yakınsama demek. Gauge'un
     * restore'dan hemen sonra <b>eksik</b> okuduğu bilinçli ve yazılı bir sınırdır.
     */
    private volatile long streakEntries;

    @Override
    public void open(OpenContext openContext) {
        lastEventTimeNanos = getRuntimeContext().getState(new ValueStateDescriptor<>("lastEventTimeNanos", Long.class));
        lastEventId = getRuntimeContext().getState(new ValueStateDescriptor<>("lastEventId", String.class));
        streaks = getRuntimeContext().getMapState(STREAKS);
        // Ad gövdesi dokümanın sözü; prefix/suffix reporter'ın işi (metrik-envanteri.md §1).
        duplicateTotal = getRuntimeContext().getMetricGroup().counter("fleetstream_duplicate_total");
        outOfOrderOlder = reasonCounter(Verdict.OUT_OF_ORDER_OLDER);
        outOfOrderSameTime = reasonCounter(Verdict.OUT_OF_ORDER_SAME_TIME);

        // B-02'nin karşılığı: türetilmiş (canlı entry × ölçülmüş entry boyutu).
        long entryBytes = measureEntryBytes();
        getRuntimeContext().getMetricGroup()
                .gauge("fleetstream_rule_state_bytes", () -> streakEntries * entryBytes);
    }

    private Counter reasonCounter(Verdict verdict) {
        return getRuntimeContext().getMetricGroup()
                .addGroup("reason", verdict.reason)
                .counter("fleetstream_outoforder_total");
    }

    @Override
    public void processElement(Reading reading, ReadOnlyContext ctx, Collector<Signal> out) throws Exception {
        Long lastNanos = lastEventTimeNanos.value();
        Instant last = lastNanos == null ? null : fromNanos(lastNanos);
        Verdict verdict = ReadingClassifier.classify(last, lastEventId.value(), reading);

        switch (verdict) {
            case NORMAL -> {
                lastEventTimeNanos.update(toNanos(reading.eventTime()));
                lastEventId.update(reading.eventId().toString());
                evaluateRules(reading, ctx, out);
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

    /**
     * Okuma, o an geçerli kuralların tamamına karşı değerlendirilir. Eşleşme ve
     * {@code enabled} filtresi {@link Rules#evaluate} içinde: filtreyi iki yere yazmak
     * kuralın iki tanımı olması demekti.
     */
    private void evaluateRules(Reading reading, ReadOnlyContext ctx, Collector<Signal> out) throws Exception {
        for (Map.Entry<String, Rule> entry : ctx.getBroadcastState(RulePoller.RULES).immutableEntries()) {
            RuleState before = streaks.get(entry.getKey());
            Rules.Evaluation evaluation =
                    Rules.evaluate(before == null ? RuleState.IDLE : before, reading, entry.getValue());
            if (evaluation.signal() != null) {
                out.collect(evaluation.signal());
            }
            persist(entry.getKey(), before, evaluation.state());
        }
    }

    /**
     * IDLE state <b>yazılmaz, silinir</b>: streak'i olmayan (asset, kural) çiftini state'te
     * tutmanın bilgisi yok. Sonucu iki taraflı — B-02'nin 11 MB'ı böylece worst case olur
     * (her Asset her kuralda streak içinde) ve {@code rule_state_bytes} gerçekten
     * <b>canlı</b> streak'i sayar. H-14 ile çelişmiyor: IDLE'ın sıfırdan farkı yok, yani
     * silmek bir streak'i sıfırlamak değil.
     */
    private void persist(String ruleId, RuleState before, RuleState after) throws Exception {
        if (RuleState.IDLE.equals(after)) {
            if (before != null) {
                streaks.remove(ruleId);
                streakEntries--;
            }
            return;
        }
        if (!after.equals(before)) {
            streaks.put(ruleId, after);
            if (before == null) {
                streakEntries++;
            }
        }
    }

    /**
     * Kural değişimi mevcut streak'leri <b>sıfırlamaz</b> (H-14): yeni kural yeni streak'le
     * başlar, geçmişe dönük yeniden değerlendirme yapılmaz — geçmiş okumalar state'te yok.
     * Bu yüzden {@code applyToKeyedState} çağrılmıyor.
     */
    @Override
    public void processBroadcastElement(Rule rule, Context ctx, Collector<Signal> out) throws Exception {
        ctx.getBroadcastState(RulePoller.RULES).put(rule.id().toString(), rule);
    }

    /**
     * Bir streak entry'sinin state'te kapladığı <b>serialized</b> bayt: anahtar (kural id'si
     * String) + değer ({@link RuleState}). Ölçüm, state'in gerçekten kullandığı
     * serializer'la yapılır — tahmin değil.
     *
     * <p>Ölçtüğü şey veri baytı, backend'in (heap/RocksDB) kayıt başına ek yükü değil;
     * B-02'nin "16 B" tahmini de aynı eksende bir sayıydı, karşılaştırma bu yüzden anlamlı.
     */
    static long measureEntryBytes() {
        SerializerConfigImpl config = new SerializerConfigImpl();
        DataOutputSerializer buffer = new DataOutputSerializer(256);
        try {
            Types.STRING.createSerializer(config).serialize(UUID.randomUUID().toString(), buffer);
            TypeInformation.of(RuleState.class).createSerializer(config)
                    .serialize(new RuleState(Instant.now(), null, true), buffer);
        } catch (IOException e) {
            throw new IllegalStateException("streak entry boyutu ölçülemedi", e);
        }
        return buffer.length();
    }

    /**
     * State'in zaman çözünürlüğü <b>epoch-nanos</b>, millis değil.
     *
     * <p>Kontrat §1.1 "ms veya daha ince" diyor ve Ingest API .NET {@code DateTimeOffset} ile
     * <b>mikrosaniye</b> gönderiyor. State millis tutulduğunda kesilen hane H-13'ün eşitlik
     * testini bozuyordu: cihaz retry'ı DUPLICATE değil NORMAL görünüyor, yani
     * {@code fleetstream_duplicate_total} artmıyor ve okuma ikinci kez akıyordu. Doğruluk
     * H-01'in EXCLUDE kısıtında güvendeydi; bozulan şey <b>ölçüm</b> ve FR-02'nin görünürlüğü.
     *
     * <p>{@code long} nanos ±292 yılı taşır — Slice 1'in zaman ekseni için fazlasıyla yeterli.
     */
    static long toNanos(Instant instant) {
        return instant.getEpochSecond() * 1_000_000_000L + instant.getNano();
    }

    static Instant fromNanos(long nanos) {
        return Instant.ofEpochSecond(0, nanos);
    }
}
