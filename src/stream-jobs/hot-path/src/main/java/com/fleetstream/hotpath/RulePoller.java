package com.fleetstream.hotpath;

import com.fleetstream.rules.Comparison;
import com.fleetstream.rules.Measurement;
import com.fleetstream.rules.Rule;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.apache.flink.api.common.functions.OpenContext;
import org.apache.flink.api.common.state.MapStateDescriptor;
import org.apache.flink.api.common.typeinfo.TypeInformation;
import org.apache.flink.api.common.typeinfo.Types;
import org.apache.flink.streaming.api.functions.source.legacy.RichSourceFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Rule Poller (C4 §7, H-14): <b>tek</b> source, paralellik 1, PostgreSQL'i 10 saniyede bir
 * yoklar ve kuralları broadcast stream'e basar.
 *
 * <p>Neden her paralel instance kendi poll'unu yapmıyor: 48 subtask × 10 sn PG'ye 48 ayrı
 * sorgu demekti ve subtask'lar <b>farklı kural sürümleriyle</b> çalışabilirdi —
 * {@code fleetstream_rule_version} o hâlde tek bir şey söylemez (C4 §7.1'in tablosu).
 *
 * <p>Sürüm değişmediyse <b>hiçbir şey yayılmaz</b> (H-05'in "version kolonu değişmediyse
 * cache korunur" sözü). Değiştiyse kuralların <b>tamamı</b> yayılır: aynı id'ye yazmak
 * idempotent, kısmi güncelleme diye bir hâl doğmuyor.
 *
 * <p>{@code enabled = false} kurallar da yayılır. Kural silinmediği, yalnızca kapatıldığı
 * için (şema yorumu) kapatılmış kuralı yaymamak broadcast state'te <b>açık</b> kopyasını
 * sonsuza kadar bırakırdı; filtreyi {@code Rules.evaluate} yapıyor.
 *
 * <p>shortcut: legacy {@code SourceFunction} API'si (Flink 2.3'te
 * {@code functions.source.legacy} altında, deprecated ama çalışıyor) — yeni Source API'ye
 * geçiş, API kaldırıldığında veya poll'un state tutması gerektiğinde yapılır; 10 saniyede
 * bir sorgu için SplitEnumerator/SourceReader yazmak bugün kazancı olmayan karmaşıklık.
 */
final class RulePoller extends RichSourceFunction<Rule> {

    /** Broadcast state'in adresi: kural id'si → kural. Boyutu ~KB (H-14). */
    static final MapStateDescriptor<String, Rule> RULES =
            new MapStateDescriptor<>("rules", Types.STRING, TypeInformation.of(Rule.class));

    /** FR-09'un "canlı" tanımı: yayılma gecikmesi 10 sn (hld.md §6, H-05). */
    private static final Duration INTERVAL = Duration.ofSeconds(10);

    private static final String SQL = """
            SELECT id, asset_type, measurement, comparison, threshold, duration_seconds, enabled, version
            FROM rule""";

    private static final Logger LOG = LoggerFactory.getLogger(RulePoller.class);

    private volatile boolean running = true;
    /** Reporter thread'i okuyor: volatile. */
    private volatile long publishedVersion = -1;
    private transient Connection connection;

    @Override
    public void open(OpenContext openContext) {
        getRuntimeContext().getMetricGroup().gauge("fleetstream_rule_version", () -> publishedVersion);
    }

    @Override
    public void run(SourceContext<Rule> ctx) throws InterruptedException {
        while (running) {
            poll(ctx);
            Thread.sleep(INTERVAL.toMillis());
        }
    }

    /**
     * Tek bir yoklama. Hatası <b>yutulur</b>: PG'nin bir anlık kesintisi hot path'i
     * düşürmemeli — broadcast state checkpoint'in parçası, yani eski kurallarla çalışmaya
     * devam etmek mümkün (C4 §7.1) ve H-08'in "PG kesintisi = gecikme, kayıp değil" sözüyle
     * aynı yönde. Bozuk bir satır da aynı yere düşer: o yoklama <b>bütün olarak</b> atlanır,
     * çünkü yarım kural kümesiyle değerlendirme yapmak bir sonraki poll'u beklemekten
     * tehlikelidir.
     */
    private void poll(SourceContext<Rule> ctx) {
        try {
            if (connection == null || connection.isClosed()) {
                connection = connect();
            }
            List<Rule> rules = new ArrayList<>();
            long maxVersion = -1;
            try (PreparedStatement statement = connection.prepareStatement(SQL);
                    ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    Rule rule = toRule(rows);
                    rules.add(rule);
                    maxVersion = Math.max(maxVersion, rule.version());
                }
            }
            if (maxVersion == publishedVersion) {
                return;
            }
            rules.forEach(ctx::collect);
            publishedVersion = maxVersion;
            LOG.info("kural sürümü {} yayıldı ({} kural)", maxVersion, rules.size());
        } catch (Exception e) {
            // Okuma başına değil, 10 saniyede bir: bu log hot path disiplinini ihlal etmiyor.
            LOG.warn("kural yoklaması başarısız, son bilinen kurallar korunuyor", e);
            closeQuietly();
        }
    }

    private static Connection connect() throws Exception {
        String url = System.getenv().getOrDefault("PG_URL", "jdbc:postgresql://postgres:5432/fleetstream");
        // Kimlik bilgisi kodda varsayılan değere sahip DEĞİL ve job graph'ında taşınmıyor:
        // env yalnızca TaskManager'da okunur (deploy/local/compose.yaml).
        String user = required("PG_USER");
        return DriverManager.getConnection(url, user, required("PG_PASSWORD"));
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " ortam değişkeni tanımlı değil");
        }
        return value;
    }

    /** Şemadaki rule satırı → {@link Rule}. Biçim kısıtını record'un kendisi zorluyor. */
    private static Rule toRule(ResultSet rows) throws Exception {
        String comparison = rows.getString("comparison");
        return new Rule(
                UUID.fromString(rows.getString("id")),
                rows.getString("asset_type"),
                Measurement.fromDb(rows.getString("measurement")),
                comparison == null ? null : Comparison.valueOf(comparison.toUpperCase(Locale.ROOT)),
                rows.getObject("threshold", Double.class),   // getDouble NULL'u 0.0 yapardı
                rows.getInt("duration_seconds"),
                rows.getBoolean("enabled"),
                rows.getLong("version"));
    }

    @Override
    public void cancel() {
        running = false;
    }

    @Override
    public void close() {
        closeQuietly();
    }

    private void closeQuietly() {
        try {
            if (connection != null) {
                connection.close();
            }
        } catch (Exception e) {
            LOG.warn("kural bağlantısı kapatılamadı", e);
        }
        connection = null;
    }
}
