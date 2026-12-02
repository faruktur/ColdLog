# Devir Notu

Oturumlar arası tek hatırlatıcı. Kısa tutulur — ayrıntı dokümanlarda, burada sadece kaldığımız yer. Her oturum sonunda üzerine yazılır, geçmiş tutulmaz.

**Tarih:** 2026-12-02

**Nerede kaldık:** Adım 6 / Slice 1 — T1.1 bitti ve **commitlendi** (`a73c9eb`, `origin/master` ile senkron). **T1.3 planı yazıldı ve dört maddesi onaylandı; iki onay bekliyor** (aşağıda). Kod yazılmadı.

## PC değişikliği notu (2026-12-02)

- **Git ile taşınan:** tüm repo — `docs/`, `src/`, `deploy/`, ve `.claude/` (rules, stack.md, devir.md, hooks/guard.js, settings.json). Proje bağlamının tamamı burada.
- **Git dışında kalan, elle taşınacak:** `~/.claude/CLAUDE.md`, `~/.claude/skills/` (graphify, degerlendirme, oturum-kapat), `~/.claude/agents/mimar.md`, `~/.claude/plugins/` (ponytail), `~/.claude/settings.json`, `ponytail-statusline.ps1` + `ponytail-modes/`, ve oturum transcript'leri: `~/.claude/projects/C--Users-faruk-OneDrive-Desktop-ColdLog/`.
- **Transcript klasörünün adı yoldan türetiliyor** — yeni PC'de proje aynı yolda (`C:\Users\faruk\OneDrive\Desktop\ColdLog`) durmazsa klasör adı da değişir; `--resume` ancak ad eşleşirse geçmiş oturumları görür.
- **Yeni PC'de kurulacak:** .NET 10 SDK, Docker Desktop, **JDK 17 + Maven** (T1.3.0 — eski PC'de de yoktu).

## Ayakta olanlar

- **Lokal ortam** ([`deploy/local/`](../deploy/local/)) — 8 servis compose'da, image tag'leri teyitli ([`.env`](../deploy/local/.env)); üretimden sapmalar [`README.md`](../deploy/local/README.md)'de. `telemetry.readings` 48 partition. `alert` tablosunun EXCLUDE kısıtı çakışan `period`'u gerçekten reddetti — H-01 çalışan bir kısıt.
- **T1.1 Ingest API** — `src/FleetStream.slnx` + `ingest-api` + `ingest-api.tests`. .NET 10 Minimal API, OpenTelemetry (`/metrics`), Confluent.Kafka (`acks=all`).
  - Ölçülen davranış: geçerli Reading → `202` + `telemetry.readings` (key `tenantId:assetId`); geçersiz → `400` + `telemetry.readings.invalid` (ham payload + `reason`); `range` · `schema` · `too_old` · `future_event_time` kovalarının dördü de doldu; eksik ölçüm **reddedilmedi**, sayıldı. Validator testleri **24/24**.
  - Prometheus'ta `fleetstream` hedefi **DOWN** ve bu beklenen: servis host'ta çalışıyor, container ağında `ingest-api` adı yok. T1.6'da kapanır.

## Sıradaki adım — T1.3 hot path

| Task | İş |
|---|---|
| T1.3.0 | JDK 17 + Maven kurulumu → [`.claude/stack.md`](stack.md) |
| T1.3.1 | Tutarsızlık temizliği (A–E, aşağıda) + metrik adı notu + kontrat §1 gevşemesi |
| T1.3.2 | **Stale kararı** (şema + seed + `hld.md` §5.2) — *onay bekliyor* |
| T1.3.3 | C4 Level 3 — hot path component diyagramı |
| T1.3.4 | Maven iskeleti + `rules-core` saf fonksiyon + JUnit testleri (Flink bağımlılığı yok) |
| T1.3.5 | Kafka source → DTO parse → keyed state → H-13 duplicate/sıra dışı → side output · `duplicate_total`, `outoforder_total{reason}` · borç #1 testi |
| T1.3.6 | Kural değerlendirmesi + streak state + FR-09 10 sn poll · `rule_version`, `rule_state_bytes` |
| T1.3.7 | Alert sink: H-01 aralık mantığı + **FR-15 auto-resolve** *(onay bekliyor)* + `RETURNING created_at` · `alert_latency_seconds`, `alerts_created_total{rule_id}` |
| T1.3.8 | Stale timer + H-04 lag bastırma · `stale_assets`, `stale_suppressed_total` |
| T1.3.9 | `late-path`: tüket, kaydet + say · `latedata_lag_seconds` |
| T1.3.10 | Job submit yolu (compose'a JAR mount + checkpoint dizini) + uçtan uca doğrulama |

**Kapanış ölçütü:** 8 °C üstü sıcaklıkla 2 dk süren bir `ReeferContainer` akışı PG'de tek `alert` satırı üretir; aynı akış tekrar oynatıldığında ikinci satır **üretmez**; sıcaklık 2 dk eşiğin altına dönünce satır `Resolved` olur; akış kesilince stale Alert'i düşer.

T1.3'e başlarken okunacaklar: [`hld.md`](../docs/04-design/hld.md) §2-§5, [`reading-contract.md`](../docs/04-design/reading-contract.md), ADR-0003, [`code.md`](rules/code.md) (hot path disiplini + `rules-core` Flink'e bağımlı olamaz).

## T1.3'te onaylanan dört madde

| # | Karar | Nereye yazılacak (T1.3.1) |
|---|---|---|
| 1 | Metrik adı = **gövde**; prefix/suffix enstrümantasyon katmanının işi, konu kapandı | `metrik-envanteri.md` §1 — T1.1'in OTel notunun yanına |
| 2 | Kontrat §1 gevşer: "ISO-8601, UTC, **ms veya daha ince**; parse eden taraf toleranslı". .NET'e converter yazılmaz | `reading-contract.md` §1 + JVM parse testi → **borç #1 kapanır** |
| 3 | Checkpoint aralığı: gerekçeli varsayım; üretim değeri Adım 7'nin restore ölçümüne bırakılır | job'da gerekçe yorumu + `deploy/local/README.md` sapma satırı |
| 4 | Late path T1.3 içinde yazılır | T1.3.9 |

## Taranan tutarsızlıklar — T1.3.1'in içeriği

| # | Ne | Düzeltme |
|---|---|---|
| A | C4 Level 1 diyagramı back-pressure için *"429 + Retry-After"* diyor, kod 503 dönüyor | **Kod doğru:** throttle sunucunun yetişemediği durumdur, SLI-02'ye sayılmalı (SLI-02 4xx'i hariç tutuyor; 429 seçilse kesintimizi error budget'tan gizlerdik). Diyagram etiketi 503'e çekilir |
| B | `functional.md` FR-15 hâlâ *"Karar Adım 3'te"* diyor; karar verildi (H-02, `hld.md` §4.1) | Hücre ✅ + H-02 atfı |
| C | **FR-15'in sahibi yok**: C4 §2'de hiçbir container taşımıyor (Hot Path FR-06/07/10/11/12/13, Operator API FR-16/17/08/09/14) | Hot Path satırına FR-15 eklenir |
| D | Aktör tanımı *"stale asset taraması"* diyor; tarama `hld.md` §5.2 ile kaldırıldı, yerine key başına timer geldi | "taraması" → "timer'ı" |
| E | `alert_latency_seconds` **histogram** yazılı, ama Flink reporter histogram'ı bucket değil **quantile** serisi olarak yayınlar | SLI-01'in p99'u job içinde hesaplanır, `histogram_quantile()` ile değil; `metrik-envanteri.md` §4'e satır |

Ayrıca karara bağlandı: SLI-01 `alert.created_at`'i istiyor ama hot path PG'nin `now()`'ını bilmiyor → alert sink `INSERT ... RETURNING created_at` ile yazar ve gecikmeyi o değerden ölçer (iki ayrı saat kullanmamanın tek ucuz yolu).

## Onay bekleyen iki şey

**1. Stale Asset'in Alert'i yazılamıyor (T1.3.2).** FR-11 Violation, FR-12 Alert istiyor; şema stale'i kabul etmiyor ve eşiğinin sayısı hiçbir dosyada yok:

```
alert.rule_id NOT NULL REFERENCES rule(id)                   → stale'in kuralı yok
rule.measurement CHECK IN (temperatureC|humidityPct|speed)   → presence yok
alert.period tstzrange (event-time)                          → stale processing-time olgusu
alert.source_lag_sn NOT NULL                                 → stale için tanımsız
stale eşiği                                                  → hiçbir dosyada sayı yok
```

Önerilen çözüm: `rule.measurement` CHECK'i **bir değer** genişler (`presence`), `duration_seconds` stale eşiğidir (kolon zaten iki iş yapıyor, bu üçüncüsü değil aynısı); stale Alert'in `period`'u **son görülen okumanın event_time'ı** `[last_event_time, last_event_time]` — kolon event-time kalır, `source_lag_sn` o okumadan bilinir, aynı sessizlik episodunda ikinci timer ateşlemesi aralığa düşüp yutulur; eşik **300 sn** = S-02 (1 okuma / 5 sn) × 60 kaçırılmış okuma, türetme seed yorumunda; `hld.md` §5.2'ye iki satır.

**Bu bir şema değişikliği** — [`01-schema.sql`](../deploy/local/initdb/01-schema.sql) *"yeni bir ölçüm türü eklemek kontrat değişikliğidir"* diyor — ve init dosyaları yalnızca boş veri dizininde çalıştığı için `docker compose down -v` gerektirir (lokal PG verisi sıfırlanır).

Alternatif: Slice 1'de stale yalnızca gauge olarak ölçülür, Alert yazılmaz → FR-11 + FR-12 kesit içinde kapanmaz, bilinçli boşluk olarak yazılır.

**2. FR-15 auto-resolve T1.3.7'ye giriyor mu?** State zaten orada (streak + `fired`), resolve ters streak'tir — ~20 satır. Hayır ise kesit FR-15 için yazılı boşlukla kapanır.

## T1.1'de verilen kararlar — hepsi dokümanda

| Karar | Nerede yazılı |
|---|---|
| Asset Type → beklenen sensör tablosu (`missing_measurement`'ın dayanağı) | [`reading-contract.md`](../docs/04-design/reading-contract.md) §2.2 |
| C4 **Level 3 yazılmıyor** (Ingest API için) — T1.3.3'te hot path için açılıyor | [`c4-model.md`](../docs/06-c4/c4-model.md) başındaki blok |
| Batch / gRPC-MQTT / edge-broker **Faz 2** | [`out-of-scope.md`](../docs/02-requirements/out-of-scope.md) |
| Enstrümantasyon OpenTelemetry; ad gövdesi söz, suffix exporter'ın işi | [`metrik-envanteri.md`](../docs/07-observability/metrik-envanteri.md) §1 |
| Kod sade kalıyor; **DDD / vertical slice + CQRS refactor'u kesit kapanışında değerlendirilecek** | [`code.md`](rules/code.md) — "Kod yapısı"; kodda `Program.cs` başındaki `shortcut:` |

## T1.1'den kalan borçlar

1. ~~`eventTime` / `ingestTime` mikrosaniye ve offset sapması~~ → **onaylanan madde 2 ile kapanıyor** (T1.3.1'in kontrat satırı + T1.3.5'in parse testi).
2. Back-pressure yolu (503 + `Retry-After` + `throttled_total`) kodda var, **tetiklenip görülmedi**: lokal tek broker'da producer kuyruğu dolmuyor. Gerçek sinyali Adım 7.
3. `fleetstream_ingest_duration_seconds` histogram kovaları OTel varsayılanı (0–10.000, milisaniye için tasarlanmış) — birim saniye olduğu için tüm gözlemler `le="5"`'e düşüyor. T2.2'de açık kova listesi yazılacak; kodda `shortcut:` olarak duruyor. SLI-02 etkilenmiyor (onu `requests_total{outcome}` ölçüyor).
4. `OpenTelemetry.Exporter.Prometheus.AspNetCore` **1.21.0-beta.1** — prerelease, OTel bu paketi hâlâ stable yapmadı.

## Açık konular

- **Kodlama tarafının skill/agent/hook yapısı henüz konuşulmadı** — dört oturumdur açık (ör. `guard.js`'in Bash/sed açığı, test/build hook'u).
- `/ponytail-audit` başlatıldı ama **yarıda kesildi** — hiç çıktı üretmedi. İstenirse yeniden çalıştırılır.
- Broker disk planı SAP-01 yüzünden ~%37 eksik (B-04: ~7 TB → ~9,9 TB). Adım 7'de ölçümle karşılaştırılacak.
- `duration_seconds` iki iş yapıyor (kural süresi + H-01 komşuluk toleransı); stale kararı onaylanırsa **üç**. İleride ayrılması gerekebilir.
- T3.4'ün lag eşiği (H-04 bastırma) ölçümle belirlenecek, tahminle yazılmayacak.
- Flink reporter'ın tam metrik adları T2.2'de netleşecek.
- `assumptions.md` hiç yazılmadı; ona verilen tek atıf kaldırıldı. Yazılacak mı, karar yok.
- B-10 (Analytics Database) bilinçli `TBD`, FR-19 netleşmesini bekliyor.
- Kural dosyaları eksik/çelişki açısından taranmadı — kullanıldıkça düzeltilecek.
- `deploy/k8s/` dikey kesit kapandıktan sonra; `code.md`'nin "kesit deployment manifest'i ile kapanır" kuralından bilinçli sapma, kesit kapanışında not düşülecek.
