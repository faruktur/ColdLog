package com.fleetstream.hotpath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fleetstream.rules.Signal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.flink.streaming.api.operators.StreamSink;
import org.apache.flink.streaming.util.OneInputStreamOperatorTestHarness;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * H-01'in aralık mantığı ve FR-15, <b>gerçek PostgreSQL'e karşı</b>. Saf fonksiyon testi
 * burada hiçbir şey sınamaz: mantığın tamamı SQL ve asıl bekçi şemadaki EXCLUDE kısıtı
 * (hld.md §3.4) — davranışını yalnızca PostgreSQL bilir. T1.3.2'de de aynı yol izlenmişti.
 *
 * <p>Bağlantı bilgisi [`deploy/local/.env`] dosyasından okunuyor: lokal, sır olmayan
 * değerlerin repodaki <b>tek</b> kopyası orada. Lokal ortam ayakta değilse testler
 * {@code assumeTrue} ile <b>atlanır</b> — CI'da zorunlu hâle gelmesi T4.2 (Testcontainers).
 *
 * <p>Her test kendi rastgele {@code assetId}'siyle çalışır ve satırlarını siler: aynı
 * veritabanında seed verisi ve başka testler var.
 */
class AlertSinkTest {

    private static final UUID TENANT = UUID.fromString("00000000-0000-0000-0000-000000000001");
    /** Seed'deki sıcaklık kuralı: > 8 °C, duration 120 sn — tolerans da 120 sn (hld.md §3.2). */
    private static final UUID RULE = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final Instant T0 = Instant.parse("2026-12-04T10:00:00.123456Z");

    private Connection connection;
    private UUID asset;
    /** Harness test başına bir kez açılır: kapanışı sink'i, sink de bağlantıyı kapatıyor. */
    private OneInputStreamOperatorTestHarness<Signal, Object> harness;

    @BeforeEach
    void connect() throws Exception {
        connection = openLocal();
        assumeTrue(connection != null, "lokal PostgreSQL yok — test atlandı");
        asset = UUID.randomUUID();
        harness = new OneInputStreamOperatorTestHarness<>(new StreamSink<>(new AlertSink(connection)));
        harness.open();
    }

    @AfterEach
    void cleanup() throws Exception {
        if (connection == null) {
            return;
        }
        harness.close();   // paylaşılan bağlantıyı da kapatır
        // Temizlik KENDİ bağlantısını açıyor: test gövdesi hata verdiğinde sink'in hata
        // yolu paylaşılan bağlantıyı kapatmış olabilir ve satırlar lokal veritabanında
        // birikir (bir kez yaşandı).
        try (Connection fresh = openLocal();
                PreparedStatement statement =
                        fresh.prepareStatement("DELETE FROM alert WHERE asset_id = ?")) {
            statement.setObject(1, asset);
            statement.executeUpdate();
        }
    }

    @Test
    void hicbirAraligaDegmeyenIhlal_yeniAlert() throws Exception {
        send(violation(T0));

        List<Row> rows = alerts();
        assertEquals(1, rows.size());
        // Tek noktalık aralık (hld.md §3.2) — mikrosaniye de korunuyor.
        assertEquals(T0, rows.get(0).lower());
        assertEquals(T0, rows.get(0).upper());
        assertEquals("Raised", rows.get(0).state());
    }

    @Test
    void komsuIhlal_araligiGenisletir() throws Exception {
        send(violation(T0));
        send(violation(T0.plusSeconds(60)));   // boşluk 60 sn < 120 sn tolerans

        List<Row> rows = alerts();
        assertEquals(1, rows.size(), "komşu ihlal yeni Alert açmamalı (FR-12)");
        assertEquals(T0, rows.get(0).lower());
        assertEquals(T0.plusSeconds(60), rows.get(0).upper());
    }

    @Test
    void araliginIcineDusenIhlal_yutulur() throws Exception {
        send(violation(T0));
        send(violation(T0.plusSeconds(60)));
        send(violation(T0.plusSeconds(30)));   // mevcut aralığın içi

        List<Row> rows = alerts();
        assertEquals(1, rows.size());
        assertEquals(T0, rows.get(0).lower());
        assertEquals(T0.plusSeconds(60), rows.get(0).upper(), "aralık içine düşen ihlal onu değiştirmemeli");
    }

    @Test
    void toleransDisindakiIhlal_ikinciAlert() throws Exception {
        send(violation(T0));
        send(violation(T0.plusSeconds(300)));  // boşluk 300 sn > 120 sn tolerans

        assertEquals(2, alerts().size(), "ayrı excursion ayrı Alert (FR-13)");
    }

    @Test
    void ayniSinyalIkinciKez_ikinciSatirUretmez() throws Exception {
        Signal repeated = violation(T0);
        send(repeated);
        send(repeated);   // D-02: at-least-once, aynı okuma yeniden işlendi

        assertEquals(1, alerts().size(), "replay duplicate Alert üretmemeli (hld.md §3.3)");
    }

    @Test
    void resolutionSinyali_alertiKapatirPeriodaDokunmaz() throws Exception {
        send(violation(T0));
        send(violation(T0.plusSeconds(60)));
        send(new Signal(Signal.Kind.RESOLUTION, RULE, TENANT, asset, T0.plusSeconds(180), 3));

        List<Row> rows = alerts();
        assertEquals(1, rows.size());
        assertEquals("Resolved", rows.get(0).state());
        // H-02: period son ihlal okumasına kadar genişlemişti, resolve onu kıpırdatmaz.
        assertEquals(T0.plusSeconds(60), rows.get(0).upper());
    }

    @Test
    void kapanmisAraliginIcineDusenGecIhlal_yutulur() throws Exception {
        send(violation(T0));
        send(new Signal(Signal.Kind.RESOLUTION, RULE, TENANT, asset, T0.plusSeconds(180), 3));
        // Geç gelen (FR-13) ve kapanmış aralığın içine düşen ihlal: genişletme Resolved
        // satıra dokunmaz, INSERT ise EXCLUDE'a çarpar (23P01) — sink'in o dalı yutuyor.
        send(violation(T0));

        List<Row> rows = alerts();
        assertEquals(1, rows.size(), "kapanmış excursion zaten kayıtlı, ikinci satır doğmamalı");
        assertEquals("Resolved", rows.get(0).state(), "yutulan ihlal Alert'i yeniden açmamalı");
    }

    // ----------------------------------------------------------------- yardımcılar

    private Signal violation(Instant eventTime) {
        return new Signal(Signal.Kind.VIOLATION, RULE, TENANT, asset, eventTime, 3);
    }

    /** Sink'i operator harness ile sürer: metrikleri {@code RuntimeContext}'ten alıyor. */
    private void send(Signal signal) throws Exception {
        harness.processElement(signal, 0L);
    }

    private record Row(Instant lower, Instant upper, String state) {
    }

    private List<Row> alerts() throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT lower(period), upper(period), state FROM alert WHERE asset_id = ? ORDER BY lower(period)")) {
            statement.setObject(1, asset);
            try (ResultSet rows = statement.executeQuery()) {
                List<Row> result = new java.util.ArrayList<>();
                while (rows.next()) {
                    result.add(new Row(
                            rows.getObject(1, OffsetDateTime.class).toInstant(),
                            rows.getObject(2, OffsetDateTime.class).toInstant(),
                            rows.getString(3)));
                }
                return result;
            }
        }
    }

    /**
     * Lokal compose'daki PostgreSQL'e bağlanır; bilgileri {@code deploy/local/.env}'den
     * okur (o dosya kendi başlığında "gerçek sır tutulmaz" diyor). Bağlanamazsa null —
     * test atlanır, kırmızı olmaz.
     */
    private static Connection openLocal() {
        try {
            Map<String, String> env = new HashMap<>();
            for (String line : Files.readAllLines(Path.of("../../../deploy/local/.env"))) {
                int eq = line.indexOf('=');
                if (!line.startsWith("#") && eq > 0) {
                    env.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
            return DriverManager.getConnection(
                    "jdbc:postgresql://localhost:5432/" + env.get("POSTGRES_DB"),
                    env.get("POSTGRES_USER"), env.get("POSTGRES_PASSWORD"));
        } catch (IOException | java.sql.SQLException | RuntimeException e) {
            return null;
        }
    }

    static {
        // Harness'in Instant karşılaştırmaları UTC'de okunsun.
        System.setProperty("user.timezone", ZoneOffset.UTC.getId());
    }
}
