package com.fleetstream.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Testler davranışa bakar, implementasyona değil (.claude/rules/code.md - Test).
 * Referans senaryo: ReeferContainer sıcaklığı 2 dakika boyunca 8 C üzerinde
 * (deploy/local/initdb/02-seed.sql).
 */
class RulesTest {

    private static final UUID RULE_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TENANT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ASSET = UUID.fromString("aaaaaaaa-0000-0000-0000-00000000000a");
    private static final Instant T0 = Instant.parse("2026-12-03T10:00:00Z");

    private static final Rule TEMP_RULE =
            new Rule(RULE_ID, "ReeferContainer", Measurement.TEMPERATURE_C, Comparison.GT, 8.0, 120, true, 1);
    private static final Rule PRESENCE_RULE =
            new Rule(UUID.randomUUID(), "ReeferContainer", Measurement.PRESENCE, null, null, 300, true, 1);

    private static Reading reading(long second, Double temperatureC) {
        Instant eventTime = T0.plusSeconds(second);
        return new Reading(UUID.randomUUID(), TENANT, ASSET, "ReeferContainer",
                eventTime, eventTime.plusSeconds(3), 41.0, 29.0, 60.0, temperatureC, 50.0);
    }

    /** State'i okuma dizisi üzerinde ilerletir, son değerlendirmeyi döndürür. */
    private static Rules.Evaluation replay(Rule rule, Reading... readings) {
        Rules.Evaluation last = new Rules.Evaluation(RuleState.IDLE, null);
        for (Reading r : readings) {
            last = Rules.evaluate(last.state(), r, rule);
        }
        return last;
    }

    // ---------------------------------------------------------------- eşik mantığı

    @Test
    void esikAltindakiOkuma_sinyalUretmez() {
        Rules.Evaluation e = Rules.evaluate(RuleState.IDLE, reading(0, 4.0), TEMP_RULE);

        assertNull(e.signal());
        assertSame(RuleState.IDLE, e.state());
    }

    @Test
    void ihlalSuresiTamamlanmadan_sinyalUretmez() {
        Rules.Evaluation e = replay(TEMP_RULE, reading(0, 9.0), reading(60, 9.5), reading(119, 10.0));

        assertNull(e.signal());
        assertEquals(T0, e.state().violationStreakStart());
        assertTrue(!e.state().fired());
    }

    @Test
    void ihlalSuresiTamamlandiginda_violationUretir() {
        Rules.Evaluation e = replay(TEMP_RULE, reading(0, 9.0), reading(60, 9.5), reading(120, 10.0));

        assertNotNull(e.signal());
        assertEquals(Signal.Kind.VIOLATION, e.signal().kind());
        assertEquals(T0.plusSeconds(120), e.signal().eventTime());
        assertEquals(RULE_ID, e.signal().ruleId());
        assertEquals(3, e.signal().sourceLagSeconds());
        assertTrue(e.state().fired());
    }

    @Test
    void firedSonrasiHerIhlalOkumasi_violationUretir() {
        // H-01: Alert aralığı son ihlal okumasına kadar bu sinyallerle genişler.
        Rules.Evaluation e = replay(TEMP_RULE, reading(0, 9.0), reading(120, 9.0), reading(125, 9.0));

        assertEquals(Signal.Kind.VIOLATION, e.signal().kind());
        assertEquals(T0.plusSeconds(125), e.signal().eventTime());
    }

    @Test
    void ihlalArasindaEsigeDonus_streakiSifirlar() {
        // 0-119 ihlal, 119'da eşiğe dönüş, 120'de yeniden ihlal: süre baştan sayılır.
        Rules.Evaluation e = replay(TEMP_RULE, reading(0, 9.0), reading(119, 7.0), reading(120, 9.0));

        assertNull(e.signal());
        assertEquals(T0.plusSeconds(120), e.state().violationStreakStart());
    }

    @Test
    void ltKurali_esikAltindaKalmayiIhlalSayar() {
        Rule frozen = new Rule(RULE_ID, "ReeferContainer", Measurement.TEMPERATURE_C, Comparison.LT, -20.0, 120, true, 1);

        Rules.Evaluation e = replay(frozen, reading(0, -25.0), reading(120, -30.0));

        assertEquals(Signal.Kind.VIOLATION, e.signal().kind());
    }

    // ---------------------------------------------------------------- FR-15 auto-resolve

    @Test
    void esikIciSureTamamlanmadan_resolutionUretmez() {
        Rules.Evaluation e = replay(TEMP_RULE,
                reading(0, 9.0), reading(120, 9.0),      // Alert açıldı
                reading(130, 7.0), reading(200, 7.0));   // 70 sn eşik içi - yetmez

        assertNull(e.signal());
        assertTrue(e.state().fired());
        assertEquals(T0.plusSeconds(130), e.state().okStreakStart());
    }

    @Test
    void esikIciSureTamamlandiginda_resolutionUretir() {
        Rules.Evaluation e = replay(TEMP_RULE,
                reading(0, 9.0), reading(120, 9.0),      // Alert açıldı
                reading(130, 7.0), reading(250, 7.5));   // 120 sn eşik içi

        assertEquals(Signal.Kind.RESOLUTION, e.signal().kind());
        assertSame(RuleState.IDLE, e.state());
    }

    @Test
    void acilmamisAlertIcinResolution_uretilmez() {
        Rules.Evaluation e = replay(TEMP_RULE, reading(0, 7.0), reading(300, 7.0));

        assertNull(e.signal());
    }

    // ---------------------------------------------------------------- presence (FR-11)

    @Test
    void presence_stalealertAcikkenOkumaGelirse_aniResolution() {
        // Okumanın gelmesi presence için pozitif gözlemdir (H-02'nin karşılığı, hld.md 5.2).
        RuleState stale = new RuleState(null, null, true);

        Rules.Evaluation e = Rules.evaluate(stale, reading(0, 9.0), PRESENCE_RULE);

        assertEquals(Signal.Kind.RESOLUTION, e.signal().kind());
        assertSame(RuleState.IDLE, e.state());
    }

    @Test
    void presence_acikStaleAlertYokken_sinyalUretmez() {
        Rules.Evaluation e = Rules.evaluate(RuleState.IDLE, reading(0, 9.0), PRESENCE_RULE);

        assertNull(e.signal());
    }

    // ---------------------------------------------------------------- kapsam dışında kalanlar

    @Test
    void eksikOlcum_stateeDokunmaz() {
        // Kontrat 2.2: eksik ölçüm red sebebi değil, yalnızca o kural değerlendirilemez.
        RuleState ongoing = new RuleState(T0, null, false);

        Rules.Evaluation e = Rules.evaluate(ongoing, reading(60, null), TEMP_RULE);

        assertNull(e.signal());
        assertSame(ongoing, e.state());
    }

    @Test
    void kapaliKural_degerlendirilmez() {
        Rule disabled = new Rule(RULE_ID, "ReeferContainer", Measurement.TEMPERATURE_C, Comparison.GT, 8.0, 120, false, 2);

        Rules.Evaluation e = replay(disabled, reading(0, 9.0), reading(120, 9.0));

        assertNull(e.signal());
    }

    @Test
    void baskaAssetTypeininKurali_degerlendirilmez() {
        Rule truckRule = new Rule(RULE_ID, "Truck", Measurement.SPEED, Comparison.GT, 90.0, 120, true, 1);

        Rules.Evaluation e = replay(truckRule, reading(0, 9.0), reading(120, 9.0));

        assertNull(e.signal());
    }

    // ---------------------------------------------------------------- kural satırının şekli

    @Test
    void presenceKuralininEsigiOlamaz() {
        assertThrows(IllegalArgumentException.class, () ->
                new Rule(RULE_ID, "Truck", Measurement.PRESENCE, Comparison.LT, 0.0, 300, true, 1));
    }

    @Test
    void olcumluKuralinEsigiZorunlu() {
        assertThrows(IllegalArgumentException.class, () ->
                new Rule(RULE_ID, "Truck", Measurement.TEMPERATURE_C, null, null, 120, true, 1));
    }

    @Test
    void bilinmeyenMeasurement_sessizceYutulmaz() {
        assertThrows(IllegalArgumentException.class, () -> Measurement.fromDb("pressureBar"));
    }

    @Test
    void sourceLag_eventTimeIleIngestTimeArasi() {
        Reading r = reading(0, 9.0);

        assertEquals(Duration.between(r.eventTime(), r.ingestTime()).toSeconds(), r.sourceLagSeconds());
    }
}
