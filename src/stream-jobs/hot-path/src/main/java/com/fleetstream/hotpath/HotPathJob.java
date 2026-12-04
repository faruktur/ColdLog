package com.fleetstream.hotpath;

import com.fleetstream.rules.Reading;
import com.fleetstream.rules.Rule;
import com.fleetstream.rules.Signal;
import org.apache.flink.api.common.eventtime.WatermarkStrategy;
import org.apache.flink.api.common.serialization.SimpleStringSchema;
import org.apache.flink.connector.base.DeliveryGuarantee;
import org.apache.flink.connector.kafka.sink.KafkaRecordSerializationSchema;
import org.apache.flink.connector.kafka.sink.KafkaSink;
import org.apache.flink.connector.kafka.source.KafkaSource;
import org.apache.flink.connector.kafka.source.enumerator.initializer.OffsetsInitializer;
import org.apache.flink.core.execution.CheckpointingMode;
import org.apache.flink.streaming.api.datastream.BroadcastStream;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.datastream.SingleOutputStreamOperator;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;

/**
 * Hot path job (C4 §7, ADR-0003). Slice 1 / T1.3.6 kapsamı: Kafka source → parse →
 * keyed state → H-13 ayrımı → kural değerlendirmesi → sinyal; sıra dışı okuma side
 * output'tan Kafka'ya. Alert sink (T1.3.7) ve stale timer (T1.3.8) aynı processor'a
 * sırası gelince eklenecek.
 *
 * <p>Watermark YOK ve bu bilinçli: event-time pencere veya event-time timer kullanılmıyor
 * (H-03 reorder buffer'ı yasaklıyor, §5.2 stale timer'ı processing-time istiyor).
 * event_time yalnızca state içinde karşılaştırılıyor.
 */
public final class HotPathJob {

    private static final String READINGS_TOPIC = "telemetry.readings";
    private static final String OUT_OF_ORDER_TOPIC = "telemetry.readings.outoforder";
    private static final String GROUP_ID = "fleetstream-hot-path";

    private HotPathJob() {
    }

    public static void main(String[] args) throws Exception {
        String bootstrap = System.getenv().getOrDefault("KAFKA_BOOTSTRAP_SERVERS", "kafka:9092");

        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();
        // Varsayım: 10 sn. Gerekçe — checkpoint aralığı kesinti sonrası yeniden işlenecek
        // iş miktarını belirler; L-01 = 5 sn olan bir sistemde onlarca saniyelik yeniden
        // işleme recovery burst'ü büyütür (BOTE §2.8). Üretim değeri Adım 7'nin restore
        // ölçümüne bırakıldı (deploy/local/README.md sapma satırı).
        env.enableCheckpointing(10_000);
        // D-02 at-least-once'ı zaten kabul ediyor ve idempotency H-01'in exclusion
        // constraint'inde; exactly-once'ın hizalama gecikmesini L-01 bütçesinden ödemeye
        // gerek yok (ADR-0003, hld.md §3.3).
        env.getCheckpointConfig().setCheckpointingConsistencyMode(CheckpointingMode.AT_LEAST_ONCE);

        KafkaSource<String> source = KafkaSource.<String>builder()
                .setBootstrapServers(bootstrap)
                .setTopics(READINGS_TOPIC)
                .setGroupId(GROUP_ID)
                .setStartingOffsets(OffsetsInitializer.committedOffsets(
                        org.apache.kafka.clients.consumer.OffsetResetStrategy.EARLIEST))
                .setValueOnlyDeserializer(new SimpleStringSchema())
                .build();

        DataStream<String> raw = env
                .fromSource(source, WatermarkStrategy.noWatermarks(), "telemetry.readings")
                .uid("kafka-source");

        SingleOutputStreamOperator<Reading> readings = raw
                .process(new ParseFunction()).name("parse").uid("parse");

        // Tek source, paralellik 1: kurallar broadcast state olarak akar (C4-06 / H-14).
        BroadcastStream<Rule> rules = env
                .addSource(new RulePoller(), "rule-poller")
                .setParallelism(1)
                .uid("rule-poller")
                .broadcast(RulePoller.RULES);

        SingleOutputStreamOperator<Signal> signals = readings
                .keyBy(r -> r.tenantId() + ":" + r.assetId())   // B-04: Kafka key'inin aynısı
                .connect(rules)
                .process(new AssetStateProcessor()).name("asset-state").uid("asset-state");

        signals.getSideOutput(AssetStateProcessor.OUT_OF_ORDER)
                .sinkTo(outOfOrderSink(bootstrap)).name("outoforder-sink").uid("outoforder-sink");

        // shortcut: sinyalin tüketicisi henüz yok — Alert Sink T1.3.7'de bağlanacak; o ana
        // kadar sinyal TaskManager log'una yazılıyor. Sinyal okuma başına değil, nadir
        // (B-09: ~2.500/gün), yani "hot path'te okuma başına log yasak" ihlal edilmiyor.
        signals.print().name("signal-print").uid("signal-print");

        env.execute("fleetstream-hot-path");
    }

    /** Aux topic'te key yok: late path sırayla değil toplu okuyor (B-03, 4 partition). */
    private static KafkaSink<String> outOfOrderSink(String bootstrap) {
        return KafkaSink.<String>builder()
                .setBootstrapServers(bootstrap)
                .setDeliveryGuarantee(DeliveryGuarantee.AT_LEAST_ONCE)
                .setRecordSerializer(KafkaRecordSerializationSchema.builder()
                        .setTopic(OUT_OF_ORDER_TOPIC)
                        .setValueSerializationSchema(new SimpleStringSchema())
                        .build())
                .build();
    }
}
