# Metrik Envanteri

**Girdiler:** [`05-adr/karar-haritasi.md`](../05-adr/karar-haritasi.md) (Metrik kolonu), [`02-requirements/nfr-slo.md`](../02-requirements/nfr-slo.md) §7 (SLI tanımları), [`04-design/reading-contract.md`](../04-design/reading-contract.md), [`04-design/hld.md`](../04-design/hld.md), ADR-0002..0005
**Kapsam:** Slice 1'de yayınlanacak her metriğin adı, tipi, label'ı ve **hangi deployable'ın** yayınladığı.

Bu dosya yeni metrik icat etmez; `karar-haritasi.md`'de **söz verilmiş** adları kodun yayınlayacağı yere bağlar. [`.claude/rules/code.md`](../../.claude/rules/code.md): *"Metrik adı serbest seçim değil, dokümanda verilmiş bir sözdür; değişecekse önce doküman değişir."*

## Kardinalite kuralı — pazarlık konusu değil

> **`asset_id` hiçbir metriğe label olarak girmez.** 100.000 Asset (S-01) × metrik = Prometheus'u yıkacak kardinalite. Asset bazlı sorgu Operator API'nin işi (FR-16), metriklerin değil. İzin verilen label'lar düşük kardinalitelidir: `reason` (4-5 değer), `outcome` (4), `asset_type` (3), `measurement` (3), `rule_id` (5-10 — C-01), `endpoint` (sabit liste).

---

## 1. Kendi kodumuzun yayınladığı metrikler

| Metrik | Tip | Label | Yayınlayan | Dayanak | Slice 1 |
|---|---|---|---|---|:---:|
| `fleetstream_ingest_requests_total` | counter | `outcome` | Ingest API | **SLI-02**, B-06 | ✅ |
| `fleetstream_ingest_duration_seconds` | histogram | — | Ingest API | ADR-0005 (erken uyarı) | ✅ |
| `fleetstream_ingest_bytes_total` | counter | — | Ingest API | B-05, SAP-01 | ✅ |
| `fleetstream_ingest_throttled_total` | counter | — | Ingest API | B-07 | ✅ |
| `fleetstream_ingest_rejected_total` | counter | `reason` | Ingest API | H-12, FR-04/FR-05, kontrat §2.4 | ✅ |
| `fleetstream_ingest_missing_measurement_total` | counter | `measurement`, `asset_type` | Ingest API | kontrat §2.2 — *aşağıdaki nota bak* | ✅ |
| `fleetstream_parse_failures_total` | counter | — | Hot Path (parser) | kontrat §1/§1.1, C4 §7 — *kontrat sapmasının erken uyarısı* | ✅ |
| `fleetstream_alert_latency_seconds` | **gauge** — `_p99` *(job içinde hesaplanıyor; 2026-12-04, T1.3.7 — §4)* | — | Hot Path (Alert Sink) | **SLI-01**, B-01, L-01 | ✅ |
| `fleetstream_alerts_created_total` | counter | `rule_id` | Hot Path | B-09, H-01 | ✅ |
| `fleetstream_outoforder_total` | counter | `reason` | Hot Path | H-03, H-13 | ✅ |
| `fleetstream_duplicate_total` | counter | — | Hot Path | H-13 | ✅ |
| `fleetstream_stale_assets` | gauge | — | Hot Path | H-04, FR-11 | ✅ |
| `fleetstream_stale_suppressed_total` | counter | — | Hot Path | H-04 (yanlış stale fırtınası) | ✅ |
| `fleetstream_rule_version` | gauge | — | Hot Path | H-05, FR-09 | ✅ |
| `fleetstream_rule_state_bytes` | gauge | — | Hot Path | B-02, H-06 | ✅ |
| `fleetstream_projection_lag_seconds` | gauge | — | Hot Path (Redis sink) | H-07 | ✅ |
| `fleetstream_projection_write_failures_total` | counter | — | Hot Path (Redis sink) | H-07 | ✅ |
| `fleetstream_latedata_lag_seconds` | gauge | — | Late Path | B-03 | ✅ |
| `fleetstream_alert_ack_seconds` | histogram | — | Operator API | H-02 (MTTA) | ✅ |
| `fleetstream_query_duration_seconds` | histogram | `endpoint` | Operator API | **SLI-03**, L-02 | ✅ |
| `fleetstream_canary_alert_age_seconds` | gauge | — | **Canary** | **SLI-04**, H-10, A-03 | ✅ |
| `insert_duration_seconds` | histogram | — | *(Faz 2 — TSDB yazıcısı)* | ADR-0002 | ❌ |

### Label değerleri

| Label | Değerler | Nerede tanımlı |
|---|---|---|
| `outcome` | `ok` (2xx, < 1 sn) · `slow` (2xx, ≥ 1 sn) · `rejected` (4xx — **SLI-02'den hariç**) · `error` (5xx) | **Burada tanımlandı** — nfr-slo SLI-02 *"1 sn içinde 2xx dönen istek oranı, 4xx hariç"* diyor; o oranın hesaplanabilmesi için bu dört kova gerekiyor |
| `reason` (rejected) | `schema` · `range` · `too_old` (FR-05) · `future_event_time` (H-12) | kontrat §2.4 |
| `reason` (outoforder) | `older_event_time` · `same_time_different_id` | `hld.md` §2.3 |
| `endpoint` | `asset-state` · `asset-list` · `alerts` | SLI-03 `asset-state`'i isimle istiyor (nfr-slo §7) |
| `measurement` | `temperatureC` · `humidityPct` · `speed` | kontrat §1, şema CHECK *(şema CHECK'i 2026-12-03'te `presence` ile genişledi — T1.3.2, HLD §5.2; bu label yalnızca ingest'in eksik ölçüm sayımında kullanılıyor, `presence` oraya hiç düşmez)* |
| `asset_type` | `Truck` · `AirCargo` · `ReeferContainer` | glossary, şema CHECK |

### Enstrümantasyon kütüphanesi ve ad sapması (2026-12-01, T1.1)

.NET tarafında enstrümantasyon **OpenTelemetry** (`System.Diagnostics.Metrics` + Prometheus exporter). Bedeli bu dosyanın verdiği sözde: exporter adlara kendi kuralını uygular (counter'a `_total` ekler, unit verilmişse birim suffix'i ekler), yani Prometheus'ta görünen ad bu tablodaki addan **suffix seviyesinde** farklı olabilir. Bu sapma bilinçli kabul edildi; karşılığı tek bir ekosistemde (trace + metrik + log) kalmak.

> Kural değişmedi, kapsamı daraldı: **ad gövdesi** (`fleetstream_ingest_requests`) dokümanda verilmiş sözdür ve kodda serbest seçim değil; **suffix** exporter'ın işidir. *(2026-12-03, T1.3.1: bu .NET/OTel'e özel bir istisna değil **genel kuraldır** — Flink reporter'ı da (T2.2) aynı kuralla okunur. Prefix ve suffix enstrümantasyon katmanının işi, gövde dokümanın sözü; bir metriğin tam biçimi her zaman `/metrics` çıktısından okunarak yazılır, tahmin edilmez. Konu kapandı.)* Tam biçimler aşağıda, `/metrics` çıktısından okunarak yazıldı — tahmin değil.

| Tabloda | `/metrics`'te (2026-12-01, Ingest API'nin çıktısından okundu) |
|---|---|
| `fleetstream_ingest_requests_total` | **aynen** — exporter `_total`'ı kendisi ekler, kodda instrument adı suffix'siz yazılır (`fleetstream_ingest_requests`) |
| `fleetstream_ingest_bytes_total` · `_throttled_total` · `_rejected_total` · `_missing_measurement_total` | **aynen** (aynı kural) |
| `fleetstream_ingest_duration_seconds` | `_bucket` / `_sum` / `_count` — Prometheus histogram'ının standart üç serisi; ad gövdesi aynen |

**Beklenmeyen tek şey ad değil label oldu:** exporter her seriye `otel_scope_name="FleetStream.IngestApi"` ekliyor. Sabit değer, kardinalite etkisi yok; kaldırmak için view gerekir, gerekmedi.

> Counter'ın adı yalnızca ilk artıştan sonra `/metrics`'te görünür. T1.1 doğrulamasında `fleetstream_ingest_throttled_total` bu yüzden çıktıda yoktu (back-pressure tetiklenmedi) — eksiklik değil.

### Üç dürüst not

**`fleetstream_ingest_missing_measurement_total`'ın `karar-haritasi.md`'de satırı yok** ve bu bilinçli: o tablo *kararların* sinyallerini tutuyor, bu metrik ise bir **boşluğun** ölçümü (kontrat §6: beklenen sensörün eksik olması alarm üretmiyor ve FR-11 bunu yakalamıyor). Karar doğduğunda tabloya satırı da doğar.

**Yutulan geç ihlalin sayacı yok** *(2026-12-04, T1.3.7)*. `event_time`'ı **kapanmış** (Resolved) bir Alert aralığının içine düşen geç ihlal (FR-13), EXCLUDE kısıtına çarpıp yutuluyor: o excursion zaten kayıtlı (FR-12). Bu yolun adı envanterde yok ve metrik adı icat edilmiyor (`code.md`) — **bilinçli boşluk**. Slice 1'de yol yalnızca eşzamanlı yazarda veya geç veride çalışıyor, ikisi de Adım 7'nin konusu; orada sayılması gerekirse adı önce bu dosyaya girer. Davranışın testi var: `AlertSinkTest.kapanmisAraliginIcineDusenGecIhlal_yutulur`.

**`insert_duration_seconds` prefix'siz** — ADR-0002'de böyle yazılı. ADR *Öneri* durumunda ve bileşen Faz 2'de olduğu için düzeltilmedi; Faz 2'de yazılırken `fleetstream_` prefix'i ile uyumlanacak. Bugün yayınlanan hiçbir metrik etkilenmiyor.

---

## 2. Platform ve exporter metrikleri — bizim kodumuz yayınlamaz

| Metrik | Kaynak | Dayanak | Slice 1 |
|---|---|---|:---:|
| `kafka_consumergroup_lag` | kafka-exporter | B-04, H-08, ADR-0003/0004 | ✅ |
| `kafka_under_replicated_partitions` | kafka-exporter | ADR-0004 | ⚠️ *lokalde anlamsız — RF 1* |
| broker disk kullanımı, partition skew | kafka-exporter / node | ADR-0004, SAP-01 | ✅ |
| `flink_checkpoint_duration` | Flink Prometheus reporter | ADR-0003 | ✅ |
| `flink_backPressuredTimeMsPerSecond` | Flink reporter | ADR-0003, H-08 | ✅ |
| `flink_state_size` | Flink reporter | H-06 | ✅ |
| `flink_numRestarts`, `flink_jobmanager_*` | Flink reporter | H-09 | ✅ |
| PostgreSQL uptime | postgres-exporter | H-08 | ✅ |
| pod CPU kullanımı | cAdvisor / kubelet | B-08, ADR-0005 | ⚠️ *k8s sonrası; lokalde `docker stats`* |

> **Flink metrik adları kısaltmadır.** `karar-haritasi.md`'de `flink_checkpoint_duration` yazan şeyin Prometheus'taki tam adı reporter'ın ürettiği uzun biçimdir (`flink_jobmanager_job_lastCheckpointDuration` mertebesinde). Tam adlar T2.2'de reporter konfigürasyonu yazılırken bu dosyaya işlenecek — **kendi kodumuzun metrik adları için verilen söz, platform metriklerinin adları için verilemez.**

---

## 3. Hangi deployable neyi yayınlıyor — tek bakışta

| Deployable | Metrik sayısı | Taşıdığı SLI |
|---|:---:|---|
| Ingest API | 6 | SLI-02 |
| Hot Path Job | 10 | SLI-01, SLI-04 (dolaylı) |
| Late Path Job | 1 | *(SLO yok — bilinçli boşluk, B-03/H-03)* |
| Operator API | 2 | SLI-03 |
| Canary | 1 | **SLI-04** |

**Dört SLI'ın dördü de dört farklı deployable'dan geliyor.** Bu tesadüf değil, C4 §4.2'nin (ayrı container) ve §4.5'in (canary'nin ayrı olması) doğal sonucu: tek bir bileşen çökse bile diğer SLI'lar ölçülmeye devam eder.

---

## 4. Açık kalan

| Konu | Durum |
|---|---|
| Histogram bucket'ları | **Tanımlanmadı.** `fleetstream_alert_latency_seconds` L-01'in p99 ≤ 5 sn'sini ölçecek, yani bucket'lar 5 sn çevresinde yoğunlaşmalı; `fleetstream_query_duration_seconds` L-02'nin 200 ms'ini. Bucket seçimi T2.2'de, panellerle birlikte. **2026-12-01 (T1.1) ölçümü bunu aciliyete çevirdi:** OpenTelemetry'nin varsayılan kovaları 0–10.000 aralığında (milisaniye için tasarlanmış), bizim birim ise saniye — `fleetstream_ingest_duration_seconds`'ın tüm gözlemleri `le="5"` kovasına düşüyor, yani histogram bugün hiçbir şey ayırt etmiyor. SLI-02 bundan etkilenmiyor (onu `requests_total{outcome}`'ın dört kovası ölçüyor — ayrımın sebebi tam olarak bu), etkilenen ADR-0005'in erken uyarı sinyali. T2.2'de her üç histogram için açık kova listesi (`AddView`) yazılacak. |
| SLI-01'in p99'u **nerede hesaplanıyor** | **Karara bağlandı (2026-12-03, T1.3.1), uygulandı (2026-12-04, T1.3.7):** yayınlanan seri `fleetstream_alert_latency_seconds_p99`, tipi **gauge** ve birimi **saniye** (`double`). Histogram kaydedilmedi, çünkü Flink'in histogram'ı yalnızca `long` alıyor ve beklenen değer boru hattı gecikmesi (yüz milisaniyeler — `lower(period)` streak'in başı değil, *tetikleyen* okumanın zamanı); saniye tamsayısı ölçümlerin çoğunu `0` yapar, yani `ingest_duration_seconds`'ın bugünkü hâlini tekrarlardı. Sink içeride `DescriptiveStatisticsHistogram`'a **milisaniye** besliyor, gauge saniyeye çeviriyor. Pencere **1000 örnek** *(varsayım: Flink'in histogram'ı zaman değil örnek penceresi alıyor; 1000 örnek B-09'un ~2.500 Alert/gün hızında ~9 saat, Adım 7'nin yük testinde dakikalar mertebesi)*. **SLI-01'in `< 60 sn` source-lag filtresi kodda** (`AlertSink`): filtresiz bir p99, recovery burst'ünde SLI-01 olmayan bir sayı yayınlardı. Örnek yokken gauge **NaN** döner — *"veri yok"*, *"gecikme sıfır"* değil. Serinin reporter çıktısındaki tam adı T1.3.10'da `/metrics`'ten okunacak. **T1.3.1'in yazdığı gerekçe (korundu):** yukarıdaki satır bucket seçimini T2.2'ye bırakıyor, ama `fleetstream_alert_latency_seconds` için bucket **hiç doğmayacak:** Flink'in Prometheus reporter'ı histogram'ı `_bucket` serisi olarak değil **quantile serisi** olarak yayınlar, yani Prometheus tarafında `histogram_quantile()` ile p99 hesaplanamaz. **SLI-01'in p99'u job içinde hesaplanır** ve o değer yayınlanır. Reporter'ın ürettiği tam seri adları T2.2'de `/metrics` çıktısından okunarak yazılacak (yukarıdaki ad kuralı). |
| Scrape aralığı | T0.5'te Prometheus config'inde; SLI pencereleri 5 dk'lık kovalar (nfr-slo §7) olduğu için 15 sn mertebesi yeterli. |
| `fleetstream_rule_state_bytes` **nasıl üretiliyor** | **Yazıldı (2026-12-04, T1.3.6).** Flink per-state boyut vermiyor; gauge **türetilmiş**: `canlı streak entry sayısı × 54 B`, burada 54 B *ölçülmüş* bir sayıdır (state'in kendi serializer'ıyla; `03-capacity/bote-sapmalar.md` SAP-03). İki sınırı yazılı: (1) değer **subtask başına** yayınlanır, job-wide toplam için Prometheus tarafında `sum()` gerekir — `fleetstream_stale_assets` ile aynı durum; (2) entry sayacı keyed state taranamadığı için incremental tutuluyor, yani **restore'dan hemen sonra eksik okur** ve her Asset'in ilk okumasıyla yakınsar (S-02 altında saniyeler mertebesi). Bu bilinçli bir boşluktur, gizlenmiş değil. |
| `fleetstream_stale_assets`'in hesaplanma yeri | Gauge'ı hot path yayınlıyor ama değer **job-wide** (tüm key'lerin toplamı); paralel TaskManager'larda her instance kendi payını yayınlar ve Prometheus tarafında `sum()` gerekir. T3.4'te doğrulanacak. |
