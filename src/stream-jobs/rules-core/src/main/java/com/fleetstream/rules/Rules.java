package com.fleetstream.rules;

import java.time.Duration;
import java.time.Instant;

/**
 * ADR-0003'ün sözü: "kural mantığı akış motorundan habersiz saf bir fonksiyon".
 * {@code (state, reading, rule) -> violation?}
 *
 * <p>Bu sınıfın Flink'i, Kafka'yı, saati veya I/O'yu bilmesi yasak - modülün pom.xml'inde
 * Flink bağımlılığı yoktur ve kural bir kod review notu değil, derleyici kısıtı.
 *
 * <p>Duplicate / sıra dışı okuma ayrımı (H-13) burada DEĞİL processor'da yapılır: o karar
 * Asset son-durum state'ine bakar, kural state'ine değil.
 */
public final class Rules {

    private Rules() {
    }

    /** Değerlendirmenin sonucu: yeni state ve (varsa) tek sinyal. {@code signal} null olabilir. */
    public record Evaluation(RuleState state, Signal signal) {
    }

    public static Evaluation evaluate(RuleState state, Reading reading, Rule rule) {
        if (!rule.enabled() || !rule.assetType().equals(reading.assetType())) {
            return new Evaluation(state, null);
        }
        if (rule.measurement() == Measurement.PRESENCE) {
            return presence(state, reading, rule);
        }
        Double value = reading.value(rule.measurement());
        if (value == null) {
            // Eksik ölçüm: kural değerlendirilemez, state'e dokunulmaz (kontrat 2.2).
            // Sessiz kalmadığı yer ingest'teki missing_measurement sayacı.
            return new Evaluation(state, null);
        }
        return threshold(state, reading, rule, value);
    }

    /**
     * Stale kuralının VIOLATION'ını timer üretir (T1.3.8), bu yol yalnızca kapanışı taşır:
     * okumanın gelmesi presence için pozitif gözlemdir. Eşik içi süre beklenmez - sessizliğin
     * bittiğine dair kanıt tek okumayla tamamdır.
     */
    private static Evaluation presence(RuleState state, Reading reading, Rule rule) {
        Signal signal = state.fired() ? Signal.resolution(rule, reading) : null;
        return new Evaluation(RuleState.IDLE, signal);
    }

    private static Evaluation threshold(RuleState state, Reading reading, Rule rule, double value) {
        Duration window = Duration.ofSeconds(rule.durationSeconds());
        boolean breach = rule.comparison() == Comparison.GT
                ? value > rule.threshold()
                : value < rule.threshold();

        if (breach) {
            Instant start = state.violationStreakStart() == null ? reading.eventTime() : state.violationStreakStart();
            boolean fired = state.fired()
                    || Duration.between(start, reading.eventTime()).compareTo(window) >= 0;
            // fired iken her ihlal okuması sinyal üretir: Alert aralığı son ihlale kadar
            // böylece genişler (H-01) ve resolve sırasında upper(period) hazır olur (H-02).
            Signal signal = fired ? Signal.violation(rule, reading) : null;
            return new Evaluation(new RuleState(start, null, fired), signal);
        }

        if (!state.fired()) {
            return new Evaluation(RuleState.IDLE, null);
        }
        Instant okStart = state.okStreakStart() == null ? reading.eventTime() : state.okStreakStart();
        if (Duration.between(okStart, reading.eventTime()).compareTo(window) >= 0) {
            return new Evaluation(RuleState.IDLE, Signal.resolution(rule, reading));
        }
        return new Evaluation(new RuleState(null, okStart, true), null);
    }
}
