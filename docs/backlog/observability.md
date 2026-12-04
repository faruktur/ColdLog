# Backlog · Observability

Metrik, log ve trace tarafında kapatılmamış maddeler. Kaynak: [`07-observability/metrik-envanteri.md`](../07-observability/metrik-envanteri.md).

### BL-01 · `ingest_duration_seconds` kovaları OTel varsayılanı *(borç #3)*

**Ne:** Tüm gözlemler `le="5"` kovasına düşüyor; histogram bugün ayrım üretmiyor. Kodda `shortcut:` olarak duruyor (`IngestMetrics.cs`). SLI-02 etkilenmiyor — o oran metriği.
**Nereden:** T1.1 doğrulaması.
**Karar:** benim · **Kapanış:** `T2.2` — her üç histogram için açık `AddView` kova listesi.

### BL-02 · Prometheus exporter prerelease *(borç #4)*

**Ne:** `OpenTelemetry.Exporter.Prometheus.AspNetCore` **1.21.0-beta.1** — stable sürümü yok, prerelease bir pakete bağlıyız.
**Nereden:** T1.1.
**Karar:** benim · **Kapanış:** stable çıkınca yükseltilir; çıkmazsa Adım 7 öncesi alternatif değerlendirilir.

### BL-03 · SLI-01 serisinin reporter çıktısındaki tam adı okunmadı *(borç #8)*

**Ne:** Gövde `fleetstream_alert_latency_seconds_p99` yazıldığı gibi yayınlanıyor, ama Flink reporter'ın eklediği prefix/suffix `/metrics` çıktısından **okunmadı**. `metrik-envanteri.md`'nin kendi kuralı: tam biçim okunarak yazılır, tahmin edilmez.
**Nereden:** T1.3.7.
**Karar:** benim · **Kapanış:** `T1.3.10` — job ilk submit edildiğinde `/metrics`'ten okunup envantere işlenir.

### BL-04 · `rule_state_bytes` restore'dan sonra eksik okur *(borç #9)*

**Ne:** Keyed state taranamadığı için canlı entry sayacı incremental tutuluyor; restore'dan hemen sonra düşük değer verir ve her Asset'in ilk okumasıyla yakınsar (S-02 altında saniyeler mertebesi). Değer **subtask başına** yayınlanıyor, job-wide toplam için Prometheus'ta `sum()` gerekir.
**Nereden:** T1.3.6 · `metrik-envanteri.md` §4'te bilinçli boşluk olarak yazılı.
**Karar:** benim · **Kapanış:** kapatılmayacak — yazılı sınır olarak kalıyor. Yanıltıcı olduğu görülürse gauge yerine Adım 7'de ölçülen gerçek state boyutu kullanılır.

### BL-05 · Platform metriklerinin tam adları ve T3.4'ün eşiği

**Ne:** Flink reporter'ın yayınladığı platform metriklerinin tam adları envanterde yazılı değil — kendi metriklerimizin adı için verilen söz platform metrikleri için verilemez. H-04'ün lag bastırma eşiği de aynı şekilde ölçüm bekliyor.
**Nereden:** `metrik-envanteri.md` (ad kuralı bölümü) · H-04 satırı.
**Karar:** benim · **Kapanış:** `T2.2` (adlar) ve `T3.4` (eşik).

### BL-06 · Merkezi log, trace korelasyonu ve dashboard'lar — karar verildi, şimdi yapılmıyor

**Ne:** Loki + collector, `trace_id` korelasyonu ve Grafana panelleri **bu kesitte yapılmayacak**; konu ilk dikey kesit sonrası genel review'ın gündem maddesi. Bugün: Prometheus platform metriklerini topluyor, Grafana'da panel yok, dağıtık trace yok — korelasyon anahtarı `eventId` ve `tenantId:assetId` ([`RUNBOOK.md`](../../deploy/local/RUNBOOK.md) §5). Kurulumun ucuz ve pahalı katmanlarının ayrımı o oturumda tekrar konuşulacak.
**Tek kalıcı not:** **hot path'te okuma başına log yasak** (20.000 okuma/sn × ~200 B ≈ 4 MB/sn); kayıt başına bilgi metriğe yazılır.
**Nereden:** T1.3 öncesi karar.
**Karar:** senin (kapsam) · **Kapanış:** kesit sonrası observability review'ı.
