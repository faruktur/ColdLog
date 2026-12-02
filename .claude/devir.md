# Devir Notu

Oturumlar arası tek hatırlatıcı. Kısa tutulur — ayrıntı dokümanlarda, burada sadece kaldığımız yer. Her oturum sonunda üzerine yazılır, geçmiş tutulmaz.

**Tarih:** 2026-12-02

**Nerede kaldık:** Adım 6 / Slice 1 — **Katman 0 kapalı, Katman 1'in ilk taskı (T1.1 Ingest API) bitti ve kullanıcı tarafından test edildi.**

## Ayakta olanlar

- **Lokal ortam** ([`deploy/local/`](../deploy/local/)) — 8 servis compose'da, image tag'leri teyitli ([`.env`](../deploy/local/.env)); üretimden sapmalar [`README.md`](../deploy/local/README.md)'de. `telemetry.readings` 48 partition. `alert` tablosunun EXCLUDE kısıtı çakışan `period`'u gerçekten reddetti — H-01 çalışan bir kısıt.
- **T1.1 Ingest API** — `src/FleetStream.slnx` + `ingest-api` + `ingest-api.tests`. .NET 10 Minimal API, OpenTelemetry (`/metrics`), Confluent.Kafka (`acks=all`). Üç bağımlılık: Confluent.Kafka, OpenTelemetry.Extensions.Hosting, OpenTelemetry.Exporter.Prometheus.AspNetCore.
  - Ölçülen davranış: geçerli Reading → `202` + `telemetry.readings` (key `tenantId:assetId`, `tenantId` ve `ingestTime` ingest tarafından eklenmiş); geçersiz → `400` + `telemetry.readings.invalid` (ham payload + `reason`); `range` · `schema` · `too_old` · `future_event_time` kovalarının dördü de doldu; eksik ölçüm **reddedilmedi**, sayıldı. Validator testleri **24/24**.
  - `/metrics`: 5 metrik **dokümandaki adla** çıktı (exporter `_total`'ı kendisi ekliyor). `throttled_total` yok çünkü back-pressure tetiklenmedi — counter ilk artıştan önce görünmez.
  - Prometheus'ta `fleetstream` hedefi hâlâ **DOWN** ve bu beklenen: servis host'ta çalışıyor, container ağında `ingest-api` adı yok. T1.6'da kapanır.

## T1.1'de verilen kararlar — hepsi dokümanda

| Karar | Nerede yazılı |
|---|---|
| Asset Type → beklenen sensör tablosu (`missing_measurement`'ın dayanağı) | [`reading-contract.md`](../docs/04-design/reading-contract.md) §2.2 |
| C4 **Level 3 yazılmıyor** — `code.md` kuralından bilinçli sapma | [`c4-model.md`](../docs/06-c4/c4-model.md) başındaki blok |
| Batch / gRPC-MQTT / edge-broker **Faz 2** | [`out-of-scope.md`](../docs/02-requirements/out-of-scope.md) |
| Enstrümantasyon OpenTelemetry; ad suffix'i exporter'ın işi, ad gövdesi söz | [`metrik-envanteri.md`](../docs/07-observability/metrik-envanteri.md) §1 |
| Kod sade kalıyor; **DDD / vertical slice + CQRS refactor'u kesit kapanışında değerlendirilecek** | [`code.md`](rules/code.md) — "Kod yapısı"; kodda `Program.cs` başındaki `shortcut:` |

## Sıradaki adım

**T1.3 hot path iskeleti** → T1.4 Redis sink → T1.5 Operator API iskeleti → T1.6 Dockerfile'lar compose'a. T1.2 (topic'ler) `kafka-init` ile zaten karşılandı. Her task tek tek işlenir; commit kullanıcıda.

T1.3'e başlarken okunacaklar: [`hld.md`](../docs/04-design/hld.md) §2-§5, [`reading-contract.md`](../docs/04-design/reading-contract.md), ADR-0003, [`code.md`](rules/code.md) (hot path disiplini + `rules-core` Flink'e bağımlı olamaz).

## T1.1'den kalan borçlar

1. `eventTime` / `ingestTime` JSON'da `+00:00` ve mikrosaniye çözünürlükte yazılıyor; kontrat §1 "UTC, ms" diyor. **T1.3'te JVM DTO'su yazılırken parse uyumu doğrulanmalı** — borcun kapanacağı yer orası.
2. Back-pressure yolu (503 + `Retry-After` + `throttled_total`) kodda var, **tetiklenip görülmedi**: lokal tek broker'da producer kuyruğu dolmuyor. Gerçek sinyali Adım 7.
3. `fleetstream_ingest_duration_seconds` histogram kovaları OTel varsayılanı (0–10.000, milisaniye için tasarlanmış) — birim saniye olduğu için tüm gözlemler `le="5"`'e düşüyor. T2.2'de açık kova listesi yazılacak; kodda `shortcut:` olarak duruyor. SLI-02 etkilenmiyor (onu `requests_total{outcome}` ölçüyor).
4. `OpenTelemetry.Exporter.Prometheus.AspNetCore` **1.21.0-beta.1** — prerelease, OTel bu paketi hâlâ stable yapmadı.

## Commit durumu

**Hiçbir şey commitlenmedi.** Çalışma ağacında duranlar: `src/` (yeni — 11 dosya; `bin/`, `obj/` `.gitignore`'a eklendi), `.gitignore`, `.claude/devir.md`, `.claude/rules/code.md`, `docs/README.md`, `docs/02-requirements/out-of-scope.md`, `docs/04-design/reading-contract.md`, `docs/06-c4/c4-model.md`, `docs/07-observability/metrik-envanteri.md`.

Mesaj taslağı:

```
TASK-1.1 ingest-api: Reading kabulü, doğrulama ve Kafka'ya yazma

FR-01..FR-05 ve reading-contract.md §1-2'yi uygular: acks=all ile broker
ack'inden sonra 202, reddedilen Reading ham payload + reason ile
telemetry.readings.invalid'e. Metrikler metrik-envanteri.md §1'den.

T1.1'de verilen kararlar aynı commit'te dokümanda: kontrat §2.2 beklenen
sensör tablosu, C4 Level 3 yazılmaması (code.md kuralından bilinçli sapma),
ingest optimizasyonlarının Faz 2'ye alınması, kod yapısı refactor'unun
kesit kapanışına bırakılması.
```

## Açık konular

- **Kodlama tarafının skill/agent/hook yapısı henüz konuşulmadı** — üç oturumdur açık (örn. `guard.js`'in Bash/sed açığı, test/build hook'u).
- `/ponytail-audit` başlatıldı ama **yarıda kesildi** — hiç çıktı üretmedi. İstenirse yeniden çalıştırılır.
- Broker disk planı SAP-01 yüzünden ~%37 eksik (B-04: ~7 TB → ~9,9 TB). Adım 7'de ölçümle karşılaştırılacak.
- `duration_seconds` iki iş yapıyor (kural süresi + H-01 komşuluk toleransı); ileride ayrılması gerekebilir.
- T3.4'ün lag eşiği (H-04 bastırma) ölçümle belirlenecek, tahminle yazılmayacak.
- Flink reporter'ın tam metrik adları T2.2'de netleşecek.
- `assumptions.md` hiç yazılmadı; ona verilen tek atıf kaldırıldı. Yazılacak mı, karar yok.
- B-10 (Analytics Database) bilinçli `TBD`, FR-19 netleşmesini bekliyor.
- Kural dosyaları eksik/çelişki açısından taranmadı — kullanıldıkça düzeltilecek.
- `deploy/k8s/` dikey kesit kapandıktan sonra; `code.md`'nin "kesit deployment manifest'i ile kapanır" kuralından bilinçli sapma, kesit kapanışında not düşülecek.
