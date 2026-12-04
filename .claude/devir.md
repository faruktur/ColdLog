# Devir Notu

Oturumlar arası tek hatırlatıcı. Kısa tutulur — ayrıntı dokümanlarda, burada sadece kaldığımız yer. Her oturum sonunda üzerine yazılır, geçmiş tutulmaz.

**Tarih:** 2026-12-04

**Nerede kaldık:** Adım 6 / Slice 1 — **T1.3.0 … T1.3.6 bitti.** T1.3.5'e kadarı commitli (`d7eec68`); **T1.3.6 commit edilmedi** (`core.md` kural 11 — commit kullanıcının denetiminde). Sırada **T1.3.7** (Alert sink). Açık onay yok.

## Bu oturumda kapananlar

| Task | Sonuç | Nerede yazılı |
|---|---|---|
| T1.3.0 | Lokal zincir ölçüldü: .NET 11.0.100 · JDK 17.0.17 · Maven 3.10.2 · Docker 29.6.2 (+ Cp1254 → `sourceEncoding=UTF-8` zorunlu) | [`stack.md`](stack.md) |
| T1.3.1 | A–E tutarsızlıkları + iki onaylı madde: ack 503, FR-15'in sahibi Hot Path, System aktörü "timer", kontrat **§1.1** (ms veya daha ince), metrik ad kuralı genel, SLI-01 p99'u **job içinde** | `c4-model.md`, `functional.md`, `reading-contract.md`, `metrik-envanteri.md` |
| T1.3.2 | Stale = **kural türü** (`presence`), eşik 300 sn (türetilmiş), `period` tek noktalık; `rule_presence_shape` kısıtı. **PG'de altı davranış ölçüldü** — dedup EXCLUDE'dan bedava | `hld.md` §5.2, `01-schema.sql`, `02-seed.sql`, H-04 satırı |
| T1.3.3 | C4 **Level 3** (hot path, 9 component) + C4-06 broadcast state (**H-14**), C4-07 SLI-01'i sink yayınlar, C4-08 lag proxy'si | `c4-model.md` §7 |
| T1.3.4 | `src/stream-jobs/` + `rules-core` (Flink bağımlılığı yok, saf fonksiyon) — **18 test** | kod + `code.md` |
| T1.3.5 | `hot-path`: source → parse → keyed state → H-13 → side output — **17 test**, shaded JAR çalışıyor. **Borç #1 kapandı** | kod |
| T1.3.6 | Kural değerlendirmesi job'a bağlandı: `KeyedBroadcastProcessFunction` + `RulePoller` (10 sn, paralellik 1, H-14) + per-rule streak `MapState` + `rule_version` / `rule_state_bytes`. **mikrosaniye borcu kapandı** (state epoch-nanos). **43 test** | kod · SAP-03 · B-02 satırı · metrik-envanteri §4 |

**Ek olarak:** [`deploy/local/RUNBOOK.md`](../deploy/local/RUNBOOK.md) yazıldı — log/metrik/uçtan uca akış/debug tarifleri. ⚠️ işaretli satırlar (job submit, Kafka'ya elle üretim, metrik grep, IDE debug) **henüz çalıştırılmadı**, ilk denemede düzeltilecek.

## Ayakta olanlar

- **Lokal ortam** — `down -v` sonrası sıfırdan kalktı, **şema v2** yüklü (presence + `rule_presence_shape`), seed'de 3 presence + 1 sıcaklık kuralı. Flink'in Prometheus reporter'ı compose'da zaten açık (`:9249`).
- **Ingest API (T1.1)** — değişmedi; Prometheus'ta `fleetstream` hedefi hâlâ DOWN (host'ta çalışıyor, T1.6'da kapanır).
- **stream-jobs** — `mvn test` **43/43** (18 rules-core + 25 hot-path), `mvn package` hot-path JAR üretiyor (Main-Class doğru, flink-dist sızmıyor, PG sürücüsü içinde). Yeni bağımlılıklar: `postgresql` 42.7.5 (JAR'a girer), `slf4j-api` 1.7.36 (provided), test tarafında `flink-runtime` test-jar + `flink-test-utils-junit` (operator harness).

## Sıradaki adım — T1.3.7 → T1.3.10

| Task | İş |
|---|---|
| T1.3.7 | Alert sink: H-01 genişlet-veya-ekle + EXCLUDE retry + `RETURNING created_at` + **FR-15 auto-resolve** · `alert_latency_seconds`, `alerts_created_total{rule_id}` |
| T1.3.8 | Stale timer + H-04 lag bastırma (C4-08'in `now − ingest_time` proxy'si) · `stale_assets`, `stale_suppressed_total` |
| T1.3.9 | `late-path` modülü: tüket, kaydet + say · `latedata_lag_seconds` |
| T1.3.10 | Compose'a JAR mount + **checkpoint dizini** + uçtan uca doğrulama |

**Kapanış ölçütü (değişmedi):** 8 °C üstünde 2 dk süren bir `ReeferContainer` akışı PG'de tek `alert` satırı üretir; aynı akış tekrar oynatıldığında ikinci satır **üretmez**; sıcaklık 2 dk eşiğin altına dönünce satır `Resolved` olur; akış kesilince stale Alert'i düşer.

T1.3.7'ye başlarken okunacaklar: [`hld.md`](../docs/04-design/hld.md) §3 (H-01 aralık mantığı, §3.4 EXCLUDE, §3.5 `source_lag_sn`) ve §4 (Alert yaşam döngüsü, FR-15), [`c4-model.md`](../docs/06-c4/c4-model.md) §7 + **§7.2 (SLI-01'i sink yayınlar)**, `01-schema.sql` alert tablosu, [`code.md`](rules/code.md).

**T1.3.7'nin hazır girdisi:** processor'ın ana çıkışı artık `Signal` akışı (`VIOLATION` / `RESOLUTION`, içinde `ruleId`, `tenantId`, `assetId`, `eventTime`, `sourceLagSeconds`) ve bugün yalnızca `print()`'e bağlı — Alert sink o `print()`'in yerine geçecek (`HotPathJob` içinde `shortcut:` satırı).

## Observability — karar verildi, şimdi yapılmıyor

Merkezi log (Loki + collector), `trace_id` korelasyonu ve Grafana dashboard'ları **bu kesitte yapılmayacak**; konu **ilk dikey kesit sonrası genel review'ın** gündem maddesi. Bugünkü durum: Prometheus platform metriklerini topluyor, Grafana'da panel yok (T2.2), dağıtık trace yok — korelasyon anahtarı `eventId` ve `tenantId:assetId` (`RUNBOOK.md` §5). Kurulumun ucuz ve pahalı katmanlarının ayrımı o oturumda tekrar konuşulacak; tek kalıcı not: **hot path'te okuma başına log yasak** (20.000 okuma/sn × ~200 B ≈ 4 MB/sn), kayıt başına bilgi metriğe yazılır.

## Kalan borçlar

1. ~~`eventTime` mikrosaniye/offset sapması~~ → **kapandı** (kontrat §1.1 + JVM parse testleri).
2. Back-pressure yolu (503 + `Retry-After` + `throttled_total`) kodda var, **tetiklenip görülmedi** — lokal tek broker'da producer kuyruğu dolmuyor. Gerçek sinyali Adım 7.
3. `fleetstream_ingest_duration_seconds` kovaları OTel varsayılanı (tüm gözlemler `le="5"`) — T2.2'de açık kova listesi; kodda `shortcut:`. SLI-02 etkilenmiyor.
4. `OpenTelemetry.Exporter.Prometheus.AspNetCore` **1.21.0-beta.1** — prerelease.
5. `Reading` record'u keyBy shuffle'ında **Kryo**'ya düşüyor (`ParseFunction`'da `shortcut:`) — bedeli Adım 7'de ölçülecek. *(2026-12-04: bu bir **performans** sorusu, doğruluk sorusu değil — Kryo'nun `Instant`'ın mikrosaniyesini koruduğu ölçüldü: `EventTimeNanosTest`. `RuleState` ise Kryo'ya değil `PojoSerializer`'a düşüyor — SAP-03.)*
6. `RulePoller` **legacy `SourceFunction` API'si** kullanıyor (Flink 2.3'te `functions.source.legacy`, deprecated ama çalışıyor) — `shortcut:` kodda. Yeni Source API'ye geçiş, API kaldırıldığında veya poll'un state tutması gerektiğinde.
7. `fleetstream_rule_state_bytes` entry sayacı incremental: **restore'dan hemen sonra eksik okur**, yakınsar (metrik-envanteri §4'te yazılı).
8. Keyed state'te **TTL yok**: asset id'leri sabit değilse (ör. rastgele UUID üreten bir simülatör) state sınırsız büyür. Adım 7'nin simülatör tasarımında karara bağlanacak.

## Açık konular

- Hot path job **hiç submit edilmedi** — metrik adlarının reporter çıktısındaki tam hâli, state restore ve side output sink'i gerçek çalışmada görülmedi (T1.3.10). **T1.3.6 ile birlikte listeye eklenenler:** Rule Poller gerçek PG'ye hiç bağlanmadı, broadcast'in yayılması ve `compose.yaml`'a eklenen `PG_URL`/`PG_USER`/`PG_PASSWORD` (TaskManager) doğrulanmadı — bu oturumda **Docker daemon kapalıydı**, `compose config` dışında hiçbir şey çalıştırılamadı.
- Checkpoint açık ama **checkpoint dizini yapılandırılmadı** → state restart'ta kalıcı değil (T1.3.10).
- Kodlama tarafının skill/agent/hook yapısı hâlâ konuşulmadı (ör. `guard.js`'in Bash/sed açığı, test/build hook'u).
- Kod yapısı: DDD / vertical slice + CQRS refactor'u **kesit kapanışının gündem maddesi** (`code.md` — "Kod yapısı").
- `code.md` "üç modül" diyor, bugün iki modül var — `late-path` T1.3.9'da doğacak (gerekçe parent `pom.xml`'de).
- Broker disk planı SAP-01 yüzünden ~%37 eksik (B-04: ~7 TB → ~9,9 TB); Adım 7'de ölçümle karşılaştırılacak.
- `duration_seconds` üç iş yapıyor (kural süresi + H-01 toleransı + stale eşiği) — ileride ayrılması gerekebilir.
- T3.4'ün lag eşiği ve Flink reporter'ın tam metrik adları ölçümle/T2.2'de netleşecek.
- `assumptions.md` hiç yazılmadı; yazılıp yazılmayacağına karar verilmedi. B-10 (Analytics DB) bilinçli `TBD`.
- `deploy/k8s/` kesit kapandıktan sonra; `code.md`'nin "kesit deployment manifest'i ile kapanır" kuralından bilinçli sapma, kesit kapanışında not düşülecek.
