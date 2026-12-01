# Devir Notu

Oturumlar arası tek hatırlatıcı. Kısa tutulur — ayrıntı dokümanlarda, burada sadece kaldığımız yer. Her oturum sonunda üzerine yazılır, geçmiş tutulmaz.

**Tarih:** 2026-12-01

**Nerede kaldık:** Adım 6 / Slice 1 başladı. **Katman 0 (iskelet öncesi) 7/7 kapandı** ve lokal ortam gerçekten ayakta kalktı.

- Dizin düzeni (`src/`, `deploy/`, `docs/`) — [`code.md`](rules/code.md)
- **ADR-0005 .NET 10 · Kabul** (gerekçe: ekip dili). Flink işi JVM'de kalıyor (Yol A).
- [`reading-contract.md`](../docs/04-design/reading-contract.md) — 11 alan, geçerlilik aralıkları, H-11 (assetType payload'da), H-12 (gelecek tarihli `eventTime` reddi), H-13 (duplicate ↔ sıra dışı ayrımı)
- [`bote-sapmalar.md`](../docs/03-capacity/bote-sapmalar.md) — BOTE **sabit**; sapmalar ayrı defterde (SAP-01 payload +%37, SAP-02 state +%6,4)
- [`01-schema.sql`](../deploy/local/initdb/01-schema.sql) — `rule` + `alert`; Asset registry Slice 1'de **bilinçli olarak açılmadı** (onu okuyan bileşen yok)
- [`metrik-envanteri.md`](../docs/07-observability/metrik-envanteri.md) — 21 metrik, `asset_id` label yasağı, `outcome` değerleri burada tanımlandı
- [`deploy/local/`](../deploy/local/) — compose + Prometheus/Grafana; üretimden altı sapma [`README.md`](../deploy/local/README.md)'de yazılı

**Lokal ortam doğrulandı (2026-12-01):** 9/9 servis up; `telemetry.readings` 48 partition; Flink reporter'dan 105 `flink_*` metriği; Prometheus'ta `flink`+`kafka` up, `fleetstream` down (beklenen — servisler henüz yok); **`alert` tablosunun EXCLUDE kısıtı çakışan `period`'u reddetti** — H-01 artık yazılı bir varsayım değil, çalışan bir kısıt. Tüm image tag'leri çözüldü, "teyit edilmedi" notları kaldırıldı (**bu değişiklik commitlenmedi**). Stack henüz açık; `cd deploy/local && docker compose down` ile iner.

**Sıradaki adım:** Katman 1 — yürüyen iskelet. Sıra: **T1.1 Ingest API** (FR-01..05, `/metrics` + `fleetstream_ingest_*`) → T1.3 hot path iskeleti → T1.4 Redis sink → T1.5 Operator API iskeleti → T1.6 Dockerfile'lar compose'a. T1.2 (topic'ler) `kafka-init` ile zaten karşılandı. Her task tek tek işlenir, biten task sonrası commit kullanıcıda.

**Açık konular:**

- **Kodlama tarafının skill/agent/hook yapısı henüz konuşulmadı** — iki oturumdur açık. Katman 1 kodu başlamadan karara bağlanması iyi olur (örn. `guard.js`'in Bash/sed açığı, test/build hook'u).
- Broker disk planı SAP-01 yüzünden ~%37 eksik (B-04: ~7 TB → ~9,9 TB). Adım 7'de ölçümle karşılaştırılacak, şimdi açılmadı.
- `duration_seconds` iki iş yapıyor (kural süresi + H-01 komşuluk toleransı); ileride ayrılması gerekebilir.
- T3.4'ün lag eşiği (H-04 bastırma) ölçümle belirlenecek, tahminle yazılmayacak.
- Histogram kovaları ve Flink reporter'ın tam metrik adları T2.2'de netleşecek.
- `assumptions.md` hiç yazılmadı; ona verilen tek atıf kaldırıldı. Yazılacak mı, karar yok.
- B-10 (Analytics Database) bilinçli `TBD`, FR-19 netleşmesini bekliyor.
- Kural dosyaları eksik/çelişki açısından taranmadı — kullanıldıkça düzeltilecek.
- `deploy/k8s/` dikey kesit kapandıktan sonra; `code.md`'nin "kesit deployment manifest'i ile kapanır" kuralından bilinçli sapma, kesit kapanışında not düşülecek.
