# Backlog · Runtime, doğrulama ve deployment

Flink runtime'ı, henüz gerçek çalışmada görülmemiş yollar ve deployment/kapasite maddeleri.

## Doğrulanmamış çalışma

### BL-07 · Hot path job hiç submit edilmedi *(açık konu)*

**Ne:** Metrik adlarının reporter çıktısındaki tam hâli, state restore ve side output sink'i gerçek çalışmada görülmedi. T1.3.6/T1.3.7 ile listeye eklenenler: **Rule Poller gerçek PG'ye hiç bağlanmadı**, broadcast'in yayılması ve `compose.yaml`'a eklenen `PG_URL`/`PG_USER`/`PG_PASSWORD` (TaskManager) doğrulanmadı.
**Dikkat:** Çalışan TaskManager, env değişkenleri eklenmeden **önce** başlatılmış — job submit edilmeden önce `docker compose up -d` ile yeniden yaratılması gerekiyor.
**Nereden:** T1.3.5 → T1.3.7.
**Karar:** benim · **Kapanış:** `T1.3.10`.

### BL-08 · Back-pressure yolu tetiklenip görülmedi *(borç #2)*

**Ne:** 503 + `Retry-After` + `throttled_total` kodda var ama lokal tek broker'da producer kuyruğu dolmadığı için yol hiç çalışmadı; metrik çıktıda bu yüzden yok — eksiklik değil (`metrik-envanteri.md` yazılı).
**Nereden:** T1.1.
**Karar:** benim · **Kapanış:** Adım 7 — gerçek sinyali load test verir.

### BL-09 · RUNBOOK'un ⚠️ satırları çalıştırılmadı

**Ne:** [`RUNBOOK.md`](../../deploy/local/RUNBOOK.md)'de ⚠️ işaretli tarifler (job submit, Kafka'ya elle üretim, metrik grep, IDE debug) **henüz hiç koşulmadı**; ilk denemede düzeltilecek.
**Nereden:** T1.3 ortası.
**Karar:** benim · **Kapanış:** `T1.3.10`.

## Flink runtime

### BL-10 · Checkpoint dizini yapılandırılmadı *(açık konu)*

**Ne:** Checkpointing açık (AT_LEAST_ONCE) ama dizin verilmediği için state restart'ta kalıcı değil.
**Karar:** benim · **Kapanış:** `T1.3.10`.

### BL-11 · Alert sink'in paralelliği konuşulmadı *(açık konu)* — **karar bekliyor**

**Ne:** Sink processor'a chain'li, yani varsayılan paralellikte çalışıyor: 48 partition'lı üretimde **48 subtask = 48 PG bağlantısı** (+ poller'ın 1'i), PG'nin varsayılan `max_connections=100`'üne göre dar.
**Seçenek:** Alert hızı 0,03/sn (B-09) olduğundan paralellik 1 bedelsiz görünüyor — bedeli chain'in kırılması ve saniyede ~0,03 event'lik bir shuffle.
**Nereden:** T1.3.7.
**Karar:** **senin** · **Kapanış:** `T1.3.10` veya Adım 7.

### BL-12 · `Reading` keyBy shuffle'ında Kryo'ya düşüyor *(borç #5)*

**Ne:** `ParseFunction`'da `shortcut:` olarak yazılı. **Bu bir performans sorusu, doğruluk sorusu değil** — Kryo'nun `Instant`'ın mikrosaniyesini koruduğu ölçüldü (`EventTimeNanosTest`). `RuleState` ise Kryo'ya değil `PojoSerializer`'a düşüyor (SAP-03).
**Karar:** benim · **Kapanış:** bedeli Adım 7'de ölçülür; ölçüm pahalı derse POJO'ya veya explicit `TypeInfo`'ya geçilir.

### BL-13 · `RulePoller` legacy `SourceFunction` API'si kullanıyor *(borç #6)*

**Ne:** Flink 2.3'te `functions.source.legacy` altında, deprecated ama çalışıyor; `shortcut:` kodda. Yeni Source API'ye geçiş için bugün gerekçe yok.
**Karar:** benim · **Kapanış:** API kaldırıldığında veya poll'un state tutması gerektiğinde.

### BL-14 · Keyed state'te TTL yok *(borç #10)*

**Ne:** Asset id'leri sabit değilse (ör. rastgele UUID üreten bir simülatör) state sınırsız büyür. Bugün sınır yok çünkü gerçek Asset kümesi sabit varsayılıyor.
**Karar:** senin (simülatör tasarımıyla birlikte) · **Kapanış:** Adım 7'nin simülatör tasarımı.

## Deployment ve kapasite

### BL-15 · `deploy/k8s/` kesit kapandıktan sonra *(açık konu)*

**Ne:** `code.md`'nin *"kesit deployment manifest'i ile kapanır"* kuralından **bilinçli sapma**; lokal compose önce. Kesit kapanışında not düşülecek.
**Karar:** senin (zamanlama) · **Kapanış:** kesit kapanışı.

### BL-16 · Broker disk planı SAP-01 yüzünden ~%37 eksik *(açık konu)*

**Ne:** B-04'ün disk kalemi ~7 TB diyor, SAP-01'in ölçülen event boyutuyla ~9,9 TB çıkıyor. Mertebe değişmiyor, kapasite planı değişiyor.
**Nereden:** [`03-capacity/bote-sapmalar.md`](../03-capacity/bote-sapmalar.md) SAP-01.
**Karar:** senin · **Kapanış:** Adım 7'de ölçümle karşılaştırılır.
