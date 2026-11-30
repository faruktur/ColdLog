# Lokal Ortam

Komutlar [`.claude/stack.md`](../../.claude/stack.md) içinde. Bu dosya **lokal profilin üretimden nerede ayrıldığını** ve bunun neyi test edilemez kıldığını yazar.

Lokal ölçek bir kapasite kararı değil, kodlama kolaylığıdır: S-01'in 100.000 Asset'i ve S-03'ün 20.000 event/sn'si burada üretilmez. Gerçek ölçek Adım 7'nin işi.

## Üretimden sapmalar

| # | Lokal | Üretim kararı | Neyi test edilemez kılıyor |
|---|---|---|---|
| **1** | **1 broker, RF 1** | 3 broker, RF 3, `min.insync.replicas=2` (ADR-0004, B-04) | **D-01'in dayanıklılık garantisi.** `acks=all` kodda yazılı kalır ama tek replikada anlamı *"lider yazdı"*. Broker kaybı senaryosu, `kafka_under_replicated_partitions` sinyali ve ingest ack'inin gerçek maliyeti (`hld.md` §1) burada doğrulanamaz. |
| **2** | retention **2 saat** | 7 gün (B-04) | **D-03'ün 24 saatlik late data penceresi.** Recovery burst ve `hld.md` §2.1'in *"geç ama sıralı"* senaryosu lokalde ancak dakikalar ölçeğinde taklit edilir. |
| **3** | tek Flink **session cluster**, 1 TaskManager / 2 slot | iki ayrı **application-mode** deployment, 3 TM × 2 vCPU (H-09, C4-01) | **Arıza alanı ayrımı.** H-09'un tek gerekçesi late path'in hot path'i etkilememesiydi; lokalde ikisi aynı cluster'da, yani o ayrım burada *yok*. `flink_numRestarts`'ın iki deployment'ta ayrı görünmesi de doğrulanamaz. |
| **4** | PostgreSQL ve Redis tek node | 1+1 (C4 §2) | PostgreSQL kesintisinde back-pressure zinciri (C4 §4.4 / H-08) elle durdurularak denenebilir, ama failover davranışı denenemez. |
| **5** | **48 partition** *(aynı)* | 48 (B-04) | — **Bilinçli olarak aynı bırakıldı.** Partition sayısını düşürmek `hash(tenantId:assetId)` eşlemesini ve Asset bazlı sıralamayı lokalde farklı kılardı; sıralama bu projenin temel varsayımı (`hld.md` §2.1). |
| **6** | Grafana'da giriş yok | — | Yalnızca lokal. |

## Dikkat

- **Şema değişikliği:** `initdb/*.sql` yalnızca boş bir veri dizininde çalışır. Şemayı değiştirdiysen `docker compose down -v` gerekir, yoksa eski şema sessizce kalır.
- **Sürümler** [`.env`](.env) içinde ve çoğu **teyit edilmemiş** — ilk `docker compose pull` listeyi doğrular. Doğrulanan tek sürüm Flink 2.3 (flink.apache.org/downloads).
- **Servisler henüz yok.** Bu compose altyapıyı kaldırır; `ingest-api`, `operator-api`, `canary` ve Flink job'ları Katman 1–2'de eklenecek. Prometheus o hedefleri şimdiden tanıyor, bu yüzden `fleetstream` job'u DOWN görünür — beklenen durum.
- **`deploy/k8s/` henüz yok:** dikey kesit kapandıktan sonra yazılacak. Bu, `code.md`'nin *"kesit deployment manifest'i ile kapanır"* kuralından bilinçli bir sapmadır ve kesit kapanışında not düşülecek.
