package com.fleetstream.hotpath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fleetstream.rules.Comparison;
import com.fleetstream.rules.Measurement;
import com.fleetstream.rules.Reading;
import com.fleetstream.rules.Rule;
import com.fleetstream.rules.Signal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.flink.api.common.typeinfo.Types;
import org.apache.flink.streaming.util.KeyedBroadcastOperatorTestHarness;
import org.apache.flink.streaming.util.ProcessFunctionTestHarnesses;
import org.junit.jupiter.api.Test;

/**
 * Kural değerlendirmesinin <b>job içinde</b> davranışı: streak keyed state'te taşınıyor,
 * kural broadcast state'ten geliyor (C4-06 / H-14). Saf fonksiyonun kendisi
 * {@code RulesTest}'te sınandı; buradaki testler state ve broadcast birleştiğinde ortaya
 * çıkan davranışa bakıyor — implementasyon detayına değil (code.md).
 *
 * <p>Okuma damgaları bilinçli olarak <b>mikrosaniyeli</b>: state millis'e yuvarlasa bu
 * testlerin duplicate senaryosu sessizce kayardı (kontrat §1.1).
 */
class AssetStateProcessorTest {

    private static final UUID TENANT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ASSET = UUID.fromString("a55e7000-0000-4000-8000-000000000001");
    private static final Instant T0 = Instant.parse("2026-12-04T10:00:00.123456Z");

    /** 8 °C üstünde 60 sn süren ihlal (seed'deki kuralın kısaltılmış süresi). */
    private static final Rule TEMP_RULE = new Rule(
            UUID.fromString("c0ffee00-0000-4000-8000-000000000001"),
            "ReeferContainer", Measurement.TEMPERATURE_C, Comparison.GT, 8.0, 60, true, 7);

    private static Reading reading(Instant eventTime, double temperatureC) {
        return new Reading(UUID.randomUUID(), TENANT, ASSET, "ReeferContainer",
                eventTime, eventTime.plusSeconds(3), 41.0, 29.0, 0.0, temperatureC, 50.0);
    }

    private static KeyedBroadcastOperatorTestHarness<String, Reading, Rule, Signal> harness() throws Exception {
        KeyedBroadcastOperatorTestHarness<String, Reading, Rule, Signal> harness =
                ProcessFunctionTestHarnesses.forKeyedBroadcastProcessFunction(
                        new AssetStateProcessor(),
                        r -> r.tenantId() + ":" + r.assetId(),
                        Types.STRING,
                        RulePoller.RULES);
        harness.open();
        return harness;
    }

    @Test
    void ihlalSuresiDolmadan_sinyalYok() throws Exception {
        try (var harness = harness()) {
            harness.processBroadcastElement(TEMP_RULE, 0);
            harness.processElement(reading(T0, 9.0), 0);
            harness.processElement(reading(T0.plusSeconds(30), 9.5), 0);

            assertEquals(List.of(), harness.extractOutputValues());
        }
    }

    @Test
    void ihlalSuresiDolunca_violationSinyali() throws Exception {
        try (var harness = harness()) {
            harness.processBroadcastElement(TEMP_RULE, 0);
            harness.processElement(reading(T0, 9.0), 0);
            harness.processElement(reading(T0.plusSeconds(60), 9.0), 0);

            List<Signal> signals = harness.extractOutputValues();
            assertEquals(1, signals.size());
            assertEquals(Signal.Kind.VIOLATION, signals.get(0).kind());
            // Aralık son ihlal okumasına kadar genişler (H-01): sinyalin zamanı o okuma.
            assertEquals(T0.plusSeconds(60), signals.get(0).eventTime());
            assertEquals(TEMP_RULE.id(), signals.get(0).ruleId());
        }
    }

    @Test
    void esikAltiSureDolunca_resolutionSinyali() throws Exception {
        try (var harness = harness()) {
            harness.processBroadcastElement(TEMP_RULE, 0);
            harness.processElement(reading(T0, 9.0), 0);
            harness.processElement(reading(T0.plusSeconds(60), 9.0), 0);          // VIOLATION
            harness.processElement(reading(T0.plusSeconds(70), 5.0), 0);          // ok streak başlar
            harness.processElement(reading(T0.plusSeconds(130), 5.0), 0);         // 60 sn doldu

            List<Signal> signals = harness.extractOutputValues();
            assertEquals(2, signals.size());
            // FR-15: resolve yalnızca pozitif gözlemle (H-02).
            assertEquals(Signal.Kind.RESOLUTION, signals.get(1).kind());
        }
    }

    @Test
    void duplicateOkuma_streakIIlerletmez() throws Exception {
        try (var harness = harness()) {
            harness.processBroadcastElement(TEMP_RULE, 0);
            Reading first = reading(T0, 9.0);
            Reading last = reading(T0.plusSeconds(60), 9.0);

            harness.processElement(first, 0);
            harness.processElement(last, 0);
            // Cihaz retry'ı: aynı eventId + aynı (mikrosaniyeli) eventTime — H-13.
            harness.processElement(last, 0);

            // Üç okuma, iki sinyal değil bir sinyal: duplicate değerlendirilmedi.
            assertEquals(1, harness.extractOutputValues().size());
        }
    }

    @Test
    void kuralYoksa_sinyalYok() throws Exception {
        try (var harness = harness()) {
            // Broadcast state boş: kurallar gerçekten broadcast'ten geliyor, kodda gömülü değil.
            harness.processElement(reading(T0, 9.0), 0);
            harness.processElement(reading(T0.plusSeconds(60), 9.0), 0);

            assertEquals(List.of(), harness.extractOutputValues());
        }
    }

    /**
     * B-02 ile karşılaştırma için <b>ölçüm</b>: bir streak entry'sinin serialized boyutu.
     * BOTE §2.4 kural başına 16 B varsaymıştı; Flink'in MapState'inde entry anahtar
     * (kural id'si) + değer ({@code RuleState}) olarak serialize ediliyor. Test sayıyı
     * sabitlemiyor, <b>mertebesini</b> koruyor: 10× sapma bote-sapmalar.md'ye yazılır.
     */
    @Test
    void streakEntryBoyutu_olculdu() {
        long bytes = AssetStateProcessor.measureEntryBytes();
        System.out.println("streak entry serialized boyutu = " + bytes + " B");
        assertTrue(bytes > 16 && bytes < 320, "beklenmeyen entry boyutu: " + bytes);
    }
}
