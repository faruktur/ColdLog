package com.fleetstream.hotpath;

import com.fleetstream.rules.Signal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import org.apache.flink.api.common.functions.OpenContext;
import org.apache.flink.metrics.Counter;
import org.apache.flink.metrics.MetricGroup;
import org.apache.flink.runtime.metrics.DescriptiveStatisticsHistogram;
import org.apache.flink.streaming.api.functions.sink.legacy.RichSinkFunction;

/**
 * Alert Sink (C4 §7, §7.2): {@link Signal} → PostgreSQL. H-01'in aralık mantığının ve
 * FR-15'in yazıldığı yer.
 *
 * <p><b>Üç davranış, tek kural</b> (hld.md §3.2): ihlalin {@code event_time}'ı mevcut bir
 * aralığın içine düşüyorsa yutulur, komşusuysa aralık genişler, hiçbirine değmiyorsa yeni
 * Alert açılır. İlk ikisi tek {@code UPDATE} cümlesidir — özel durum yazılmadı, çünkü
 * HLD'de de yok.
 *
 * <p><b>Komşuluk toleransı kuralın {@code duration_seconds}'ıdır</b> (hld.md §3.2) ve
 * {@link Signal} onu taşımıyor: tolerans aynı sorgunun içinde {@code rule} tablosundan
 * okunuyor. Sink zaten PG'de; toleransı sinyale eklemek saf {@code rules-core} modülünü
 * değiştirmek olurdu.
 *
 * <p><b>Idempotent:</b> aynı sinyal ikinci kez işlenirse aralık {@code event_time}'ı zaten
 * kapsıyor, {@code state} zaten {@code Resolved} — D-02'nin at-least-once'ı bedelsiz
 * (hld.md §3.3). Doğruluğun asıl bekçisi uygulama değil, şemadaki EXCLUDE kısıtı (§3.4).
 *
 * <p><b>PG kesintisi yutulmaz.</b> H-08: kesinti gecikme üretir, kayıp değil — ve Alert
 * yazımı için ara tampon kurulmuyor. Yazılamayan Alert'i yutmak kayıp olurdu, bu yüzden
 * hata (kopmuş bağlantı için bir kez yeniden deneme dışında) fırlatılır: job restart eder,
 * okuma Kafka'dan yeniden akar. Kural poll'unun tersi — orada eski kurallarla devam etmek
 * mümkündü.
 */
final class AlertSink extends RichSinkFunction<Signal> {

    /** PostgreSQL {@code exclusion_violation}. */
    private static final String EXCLUSION_VIOLATION = "23P01";

    /**
     * SLI-01 yalnızca {@code (ingest_time − event_time) < 60 sn} olan okumalardan doğan
     * Alert'leri sayar (nfr-slo SLI-01, hld.md §3.5). p99 kodda hesaplandığı için filtre de
     * kodda: filtresiz bir p99, recovery burst'ünde SLI-01 olmayan bir sayı yayınlardı.
     */
    private static final int SLI01_MAX_SOURCE_LAG_SECONDS = 60;

    /** Histogram pencere boyutu — örnek sayısı, zaman değil (Flink'in histogram'ı böyle). */
    private static final int LATENCY_WINDOW = 1000;

    /** İçine düşen VE komşu dalları: aralığı event_time'ı kapsayacak şekilde genişletir. */
    private static final String EXTEND = """
            UPDATE alert a
               SET period = tstzrange(least(lower(a.period), ?), greatest(upper(a.period), ?), '[]')
              FROM rule r
             WHERE r.id = a.rule_id
               AND a.tenant_id = ? AND a.asset_id = ? AND a.rule_id = ?
               AND a.state <> 'Resolved'
               AND a.period && tstzrange(?::timestamptz - make_interval(secs => r.duration_seconds),
                                         ?::timestamptz + make_interval(secs => r.duration_seconds), '()')""";

    /**
     * Yeni Alert; {@code period} tek noktalık (hld.md §3.2). Gecikme PG'nin <b>kendi</b>
     * saatiyle hesaplanıyor (C4 §7.2): {@code created_at} ile {@code lower(period)} aynı
     * yerden geliyor, iki saat karşılaştırılmıyor.
     */
    private static final String INSERT = """
            INSERT INTO alert (tenant_id, asset_id, rule_id, period, state, source_lag_sn)
            VALUES (?, ?, ?, tstzrange(?, ?, '[]'), 'Raised', ?)
            RETURNING extract(epoch from (created_at - lower(period)))""";

    /**
     * FR-15 / H-02: pozitif gözlem Alert'i kapatır. {@code period}'a <b>dokunulmaz</b> —
     * aralık son ihlal okumasına kadar zaten genişlemişti (hld.md §4.1).
     *
     * <p>Kapatılan satır, o (asset, kural) için açık olanların {@code upper(period)}'u en
     * büyüğü: geç veri (FR-13) aynı anda daha eski bir Alert'i açık bırakabilir ve resolve
     * sinyali onu değil, güncel excursion'ı kapatır.
     */
    private static final String RESOLVE = """
            UPDATE alert SET state = 'Resolved'
             WHERE id = (SELECT id FROM alert
                          WHERE tenant_id = ? AND asset_id = ? AND rule_id = ? AND state <> 'Resolved'
                          ORDER BY upper(period) DESC
                          LIMIT 1)""";

    private transient Connection connection;
    private transient DescriptiveStatisticsHistogram latency;
    AlertSink() {
    }

    /**
     * Yalnızca test için: bağlantıyı dışarıdan alır, böylece davranış testleri lokal
     * compose'daki PostgreSQL'e (localhost) bağlanabilir — {@link Pg} ise job'un çalıştığı
     * ortamın env'ini okur.
     */
    AlertSink(Connection connection) {
        this.connection = connection;
    }

    private transient Map<String, Counter> createdByRule;
    private transient MetricGroup metrics;

    @Override
    public void open(OpenContext openContext) throws SQLException {
        if (connection == null) {
            connection = Pg.connect();
        }
        createdByRule = new HashMap<>();
        metrics = getRuntimeContext().getMetricGroup();
        latency = new DescriptiveStatisticsHistogram(LATENCY_WINDOW);
        // SLI-01'in p99'u job içinde hesaplanır ve o değer yayınlanır (T1.3.1 kararı):
        // reporter histogram'ı quantile serisi olarak yayınlıyor, Prometheus tarafında
        // histogram_quantile() ile hesaplanamaz. Birim saniye — Flink'in histogram'ı
        // long aldığı için milisaniye beslenip burada saniyeye çevriliyor.
        // Örnek yoksa NaN döner: "veri yok", "gecikme sıfır" değil.
        metrics.gauge("fleetstream_alert_latency_seconds_p99",
                () -> latency.getStatistics().getQuantile(0.99) / 1000.0);
    }

    @Override
    public void invoke(Signal signal, Context context) throws SQLException {
        try {
            write(signal);
        } catch (SQLException first) {
            // Kopmuş bağlantı (PG restart) için tek deneme: job restart'ından ucuz.
            // İkincisi de düşerse hata yukarı gider — H-08.
            try {
                close();
                connection = Pg.connect();
                write(signal);
            } catch (RuntimeException | SQLException second) {
                // İlk hata asıl sebep: yeniden deneme onu gizlemesin.
                second.addSuppressed(first);
                throw second;
            }
        }
    }

    private void write(Signal signal) throws SQLException {
        if (signal.kind() == Signal.Kind.RESOLUTION) {
            resolve(signal);
            return;
        }
        if (extend(signal) > 0) {
            return;
        }
        try {
            insert(signal);
        } catch (SQLException e) {
            if (!EXCLUSION_VIOLATION.equals(e.getSQLState())) {
                throw e;
            }
            // Araya başka bir yazar girdi, ya da event_time kapanmış (Resolved) bir
            // aralığın içine düşüyor (geç veri — FR-13). İlki genişletmeyle çözülür;
            // ikincisinde okuma yutulur: o excursion zaten kayıtlı (FR-12).
            // Yutulanın sayacı yok — bilinçli boşluk, metrik-envanteri.md §4.
            extend(signal);
        }
    }

    private int extend(Signal signal) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(EXTEND)) {
            statement.setObject(1, utc(signal.eventTime()));
            statement.setObject(2, utc(signal.eventTime()));
            statement.setObject(3, signal.tenantId());
            statement.setObject(4, signal.assetId());
            statement.setObject(5, signal.ruleId());
            statement.setObject(6, utc(signal.eventTime()));
            statement.setObject(7, utc(signal.eventTime()));
            return statement.executeUpdate();
        }
    }

    private void insert(Signal signal) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(INSERT)) {
            statement.setObject(1, signal.tenantId());
            statement.setObject(2, signal.assetId());
            statement.setObject(3, signal.ruleId());
            statement.setObject(4, utc(signal.eventTime()));
            statement.setObject(5, utc(signal.eventTime()));
            statement.setInt(6, signal.sourceLagSeconds());
            try (ResultSet row = statement.executeQuery()) {
                row.next();
                if (signal.sourceLagSeconds() < SLI01_MAX_SOURCE_LAG_SECONDS) {
                    latency.update(Math.round(row.getDouble(1) * 1000));
                }
            }
        }
        counter(signal.ruleId().toString()).inc();
    }

    private void resolve(Signal signal) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(RESOLVE)) {
            statement.setObject(1, signal.tenantId());
            statement.setObject(2, signal.assetId());
            statement.setObject(3, signal.ruleId());
            statement.executeUpdate();
        }
    }

    /** {@code rule_id} label'ı: kural sayısı 5-10 (C-01), kardinalite kuralına uygun. */
    private Counter counter(String ruleId) {
        return createdByRule.computeIfAbsent(ruleId,
                id -> metrics.addGroup("rule_id", id).counter("fleetstream_alerts_created_total"));
    }

    /** {@code timestamptz} kolonuna açık offset ile yazılır: JVM saat dilimi karışmasın. */
    private static java.time.OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    @Override
    public void close() {
        try {
            if (connection != null) {
                connection.close();
            }
        } catch (SQLException e) {
            // Kapanışta yapılacak bir şey yok; bağlantı zaten bırakılıyor.
        }
        connection = null;
    }
}
