# Karar Haritası

Bu dosyanın tek işi, her kararı **dayanağından ölçümüne kadar** tek satırda izlenebilir kılmak:

```
kurgusal senaryo → SLO → BOTE satırı → karar (ADR) → SLI → metrik → ölçülen değer
```

Son iki kolon **Adım 7'de (load test)** dolacak. O an bu dosya şu cümleyi üretebilir hâle gelir: *"Bu kararı şu sayıya dayanarak aldım, tahminim şuydu, gerçek şu çıktı."* Projenin asıl çıktısı bu tablodur; kod onun kanıtı.

**Kural:** Yeni bir ADR yazıldığında aynı mesajda bu tabloya satırı eklenir. Satırı olmayan ADR, eksik ADR'dir.

**Metrik kolonunun karşılığı:** her metriğin hangi deployable tarafından, hangi tip ve label'larla yayınlandığı [`07-observability/metrik-envanteri.md`](../07-observability/metrik-envanteri.md) içindedir.

**Revize edilen satır silinmez, üstü çizilmez** — neyin değiştiği ve hangi dokümana dayandığı satırın içine yazılır. (Bkz. H-04: ADR-0003, tarama tabanlı stale tespitini geçersiz kıldı.)

## Kararlar

| # | Karar | Dayandığı SLO/NFR | BOTE satırı | İlgili SLI | Metrik | Tahmin | Ölçülen |
|---|---|---|---|---|---|---|---|
| B-01 | L-01 = p99 ≤ 5 sn | Referans senaryo §0 (15 dk domain bütçesi) | §1.1–1.2 | SLI-01 | `fleetstream_alert_latency_seconds` *(2026-12-04, T1.3.7: yayınlanan seri **`_p99` gauge**, birim saniye, p99 job içinde hesaplanıyor; `< 60 sn` source-lag filtresi kodda — `07-observability/metrik-envanteri.md` §4)* | p99 ≤ 5 sn | — |
| B-02 | Kural modeli: eşik + sürekli süre *(2026-12-04, T1.3.6: kural state'inin **entry boyutu ölçüldü** — 16 B varsayımı yerine 54 B (anahtar 37 B + değer 17 B, `PojoSerializer`); kural modeli değişmedi, sapma kaydı `03-capacity/bote-sapmalar.md` **SAP-03**. IDLE streak state'e yazılmıyor, siliniyor — 37,8 MB bir worst case'dir)* | C-01 | §2.4 | — | `fleetstream_rule_state_bytes` | ~25 MB *(kural state kalemi 11,2 MB; worst case 37,8 MB — SAP-03)* | — |
| B-03 | Late data ayrı consumer | D-03, D-04, FR-13 | §2.5 | *(SLO yok — bilinçli boşluk)* | `fleetstream_latedata_lag_seconds` | — | — |
| B-04 | Kafka 48 partition, RF 3, 7 gün | S-03, D-01, D-03 | §2.3 | SLI-01 (dolaylı) | `kafka_consumergroup_lag` | partition başına ~420 event/sn | — |
| B-05 | Serialization: JSON *(2026-11-30: payload ~200 B → ~275 B — `eventId` ve `assetType` eklendi, `04-design/reading-contract.md` §4. **BOTE sabit bırakıldı**; sapma kaydı: `03-capacity/bote-sapmalar.md` SAP-01)* | — (darboğaz değil) | §2.1–2.2 | — | `fleetstream_ingest_bytes_total` | ~4 MB/sn → ~5,5 MB/sn | — |
| B-06 | Tepe faktörü ×2 | A-01, D-03 | §2.8 | SLI-02 | `fleetstream_ingest_requests_total` | tepe 40.000 req/sn | — |
| B-07 | Back-pressure + `Retry-After` | A-01, S-05 | §2.7 | SLI-02 | `fleetstream_ingest_throttled_total` | kesinti sonrası > 0 | — |
| B-08 | Headroom: tepe × 2, N+1 | A-01, A-03 | §3 | — | pod CPU kullanımı | < %50 | — |
| B-09 | Alert deposu: PostgreSQL *(ADR yazılmadı)* | — | §2.11 | — | `fleetstream_alerts_created_total` | ~2.500/gün | — |
| B-10 | Analytics DB: **TBD** | L-04, FR-19 | §3 | — | — | karar verecek sayı yok | — |
| H-01 | Alert = event-time aralığı; dedup aralık çakışmasıyla *(2026-12-04, T1.3.7: kodu yazıldı ve **gerçek PostgreSQL'e karşı** test edildi — içine düşen / komşu / tolerans dışı üç dal, replay'de ikinci satır yok, FR-15 resolve `period`'a dokunmuyor. Komşuluk toleransı sinyalde taşınmıyor, `rule.duration_seconds`'tan aynı sorguda okunuyor. Kapanmış aralığın içine düşen geç ihlal EXCLUDE'a çarpıp yutuluyor — sayacı yok, bilinçli boşluk)* | FR-12, FR-13, D-02, D-05 | §2.5 | SLI-01 | `fleetstream_alerts_created_total` | ~2.500/gün, replay'de artış yok | — |
| H-02 | Auto-resolve yalnızca pozitif gözlemle | FR-14, FR-15 | — | — | `fleetstream_alert_ack_seconds` (MTTA) | ~3 dk (senaryo) | — |
| H-03 | Reorder buffer yok; sıra dışı okuma hot path'te işlenmez *(2026-11-30 revize: duplicate bu metrikten ayrıldı — H-13, `hld.md` §2.3; önceki hâlinde cihaz retry'ı da bu kovaya düşüyordu)* | L-01 | §2.4 | *(SLO yok — ölçülen boşluk)* | `fleetstream_outoforder_total{reason}` | ? — Slice 1'in ilk bilinmeyeni; duplicate ayrıldıktan sonra yalnızca gerçek sıra dışı | — |
| H-04 | Stale tespiti `ingest_time`'a bakar; **key başına processing-time timer** *(2026-11-27 revize: 30 sn tarama ve ayrı Stale Sweeper bileşeni kaldırıldı — `hld.md` §5.2)* *(2026-12-03, T1.3.2: Violation'ın Alert'e dönüşü karara bağlandı — stale bir **kural türüdür** (`rule.measurement = 'presence'`), eşiği `duration_seconds` = **300 sn** (türetilmiş: S-02 × 60 kaçırılmış okuma), `period` tek noktalık event-time aralığı, dedup EXCLUDE kısıtından gelir; şema değişti — `hld.md` §5.2, `deploy/local/initdb/01-schema.sql`)* *(2026-12-03, T1.3.3: bastırma sinyali **`now − ingest_time` proxy'si** ile okunur, `kafka_consumergroup_lag` processor'ın içinden okunmaz — H-06'yı ihlal ederdi; C4 §7.3. Eşik hâlâ T3.4'ün ölçümünde)* | FR-11, A-03 | §2.9 | SLI-04 | `fleetstream_stale_assets`, `fleetstream_stale_suppressed_total` | ~2.000/gün; restore sonrası bastırma > 0, yanlış stale = 0 | — |
| H-05 | Kural dağıtımı 10 sn poll | FR-09 | — | — | `fleetstream_rule_version` | yayılma ≤ 10 sn | — |
| H-06 | State taksonomisi: Asset son-durumu **ve** kural streak'i aynı keyed state'te, motorun içinde (hot path'in Kafka dışı veri bağımlılığı yok) | FR-06, FR-07, A-03, B-02 | §2.4 | SLI-01 | `flink_state_size`, `fleetstream_rule_state_bytes` | ~25 MB; hot path'te uzak state okuması = 0 | — |
| H-07 | Redis = türetilmiş okuma projeksiyonu, **best-effort sink** (hot path'te değil; araya topic koymak reddedildi) | A-02, A-03, L-02, FR-16 | §2.9 | SLI-03 | `fleetstream_projection_lag_seconds`, `fleetstream_projection_write_failures_total` | ~20.000 yazma/sn, lag < 1 sn; Redis kesintisinde Alert üretimi sürer | — |
| H-08 | A-03'ün bağımlılık yüzeyi = Kafka + akış motoru + **PostgreSQL**; Alert yazımı için ara tampon kurulmuyor (PG kesintisi = gecikme, kayıp değil) | A-03, D-01, L-01, H-01 | §2.11 | SLI-01, SLI-04 | `kafka_consumergroup_lag`, PostgreSQL uptime, `flink_backPressuredTimeMsPerSecond` | PG kesintisinde Alert kaybı = 0, lag büyür; A-03 bütçesi üç bileşen arasında paylaşılıyor | — |
| H-09 | Hot path ve late path **ayrı Flink deployment'ı** (tek session cluster değil) | A-03, B-03/H-03 (late path'in SLO'su yok) | §2.6 | SLI-04 | `flink_jobmanager_*` (iki deployment ayrı), `flink_numRestarts` | late path restart'ı hot path metriklerinde görünmez | — |
| H-10 | Canary + SLI-04 enstrümantasyonu, load test aracından **önce** (Adım 6'nın ilk parçası) | A-03 | — | SLI-04 | `fleetstream_canary_alert_age_seconds` | Adım 6 sonunda sinyal canlı; Adım 7'yi beklemiyor | — |
| H-11 | `assetType` Reading payload'ında taşınır; Asset registry hot path'te okunmaz *(`04-design/reading-contract.md` §3)* | FR-08, C-01, H-06 | §2.1 (payload +28 B) | — | *(bu kararın kendi sinyali yok — bilinçli boşluk; teknik borç kontrat §3'te)* | hot path'in Kafka dışı veri kaynağı = 0 (kural poll'u hariç) | — |
| H-12 | `eventTime > now + 5 dk` reddedilir — ileri damga Asset'i **sessizce kör ediyordu** *(`04-design/reading-contract.md` §2.3)* | FR-04, FR-05, D-03 | — | SLI-02 | `fleetstream_ingest_rejected_total{reason="future_event_time"}` | Slice 1'de beklenen ~0; > 0 ise cihaz saat sapması var | — |
| H-13 | Duplicate ↔ sıra dışı ayrımı: `eventTime` eşitliği **+** `eventId` eşitliği; state'te `last_event_id` *(ölçüm ve okunabilirlik kararı — doğruluk H-01'de; `hld.md` §2.3)* | FR-02, D-02 | §2.4 (+1,6 MB → SAP-02) | *(SLI yok — H-03'ün boşluğu devam ediyor)* | `fleetstream_duplicate_total`, `fleetstream_outoforder_total{reason}` | duplicate > 0 normaldir (cihaz retry'ı); outoforder artık yalnızca gerçek sıra dışı | — |
| H-14 | Kural dağıtımı **broadcast state** ile: tek Rule Poller source PG'yi 10 sn'de bir yoklar, kurallar broadcast stream olarak processor'a akar — her paralel instance kendi poll'unu yapmaz *(C4 §7.1, T1.3.3)* | FR-09, H-05, H-06 | §2.4 (broadcast state ~KB — mertebe değiştirmez) | *(SLI yok — FR-09'un kendi SLO'su yok, bilinçli boşluk)* | `fleetstream_rule_version` | yayılma ≤ 10 sn; PG'ye açılan kural bağlantısı = **1** (paralellikten bağımsız); tüm subtask'larda aynı sürüm | — |
| ADR-0001 | Mimari kararları ADR ile kaydetme | — (süreç kararı) | — | — | ADR'siz teknoloji kararı sayısı | 0 | — |
| ADR-0002 | Time-series storage: PostgreSQL + TimescaleDB *(**Öneri** — Faz 2, sinyali Adım 7'de gözlemlenemez)* | R-01, R-02, R-03, L-03 | §2.10 | SLI-03 | `insert_duration_seconds`, gerçekleşen sıkıştırma oranı | 155,5 milyar satır, ~2,1 TB (15× sıkıştırma) | — |
| ADR-0003 | Stream processing: Flink (yönetilen state) *(**Kabul**)* | L-01, D-01, D-02, C-01 | §2.4, §2.6, §2.3 | SLI-01, SLI-04 | `flink_checkpoint_duration`, `flink_backPressuredTimeMsPerSecond`, `kafka_consumergroup_lag` | checkpoint < 5 sn; back-pressure = 0; state ~25 MB | — |
| ADR-0004 | Event streaming: Kafka — replay edilebilir, key bazında sıralı log *(**Kabul**)*. `acks=all` + `min.insync.replicas=2` + RF 3; compaction yok; `telemetry.readings.invalid` ile FR-04 kapandı | D-01, D-02, D-03, A-01, FR-01, FR-04 | §2.3, §2.5, §2.8 | SLI-02 (dolaylı SLI-01) | `kafka_consumergroup_lag`, `kafka_under_replicated_partitions`, broker disk kullanımı, partition skew | ~7 TB disk; under-replicated = 0; lag ≈ 0; retention 7 günün altına inmez | — |
| ADR-0005 | İstek karşılayan servisler: .NET 10 *(**Kabul**)*. Gerekçe **ekip dili** — hesap ayrım üretmiyor; reddedilen ② (tek dil, JVM) teknik olarak daha sade | A-01, A-02 (platform ayrımı üretmiyor) | §2.8, §3 | SLI-02 (dolaylı SLI-03) | `fleetstream_ingest_duration_seconds`, `fleetstream_ingest_requests_total{outcome}`, pod CPU kullanımı | 9 pod ile tepe 40.000 istek/sn, pod CPU < %50 (B-08) | — |

## Okunması gereken zincir

BOTE'nin en öğretici çıktısı tek bir karar değil, bir **zincir**:

```
D-03 (24 saat geç veri kabul edilir)
  → A-01 gevşetilebilir (%99,9), çünkü kesinti kayıp değil gecikme üretir
    → ama kesinti sonrası recovery burst oluşur → S-05 = ×2
      → recovery sırasındaki Reading'lerin event-time'ı saatler öncesine ait
        → SLI-01 geç veriyi dışlamak zorunda, yoksa her kesinti error budget'ı bitirir
          → ve bunun bedeli: geç veri yolunun gecikmesini hiçbir SLO ölçmüyor
```

Tek bir gereksinim satırı (D-03) beş adım sonra bir **ölçüm boşluğu** üretiyor. Bu tabloyu tutmanın sebebi bu: tek tek bakıldığında her karar makul, zincir hâlinde bakıldığında boşluk görünüyor.

## Adım 7'de yapılacak

1. Son iki kolonun doldurulması.
2. Tahminden **1 mertebe** sapan her satır için: ya BOTE'nin varsayımı yanlıştı, ya implementasyon beklendiği gibi değil — ikisi farklı sonuçlar doğurur, hangisi olduğu yazılır.
3. Ölçülen noktadan geriye doğru gecikme-maliyet eğrisinin çizilmesi (`bote-model.md` §1.3'teki segment tablosuna gerçek değerlerin eklenmesi).
