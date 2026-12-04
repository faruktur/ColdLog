# Lokal Runbook — log, metrik, uçtan uca akış, debug

Bu dosya **karar tutmaz**, elini çabuk tutmanı sağlar. Build/test komutları burada tekrarlanmaz:
[`.claude/stack.md`](../../.claude/stack.md). Lokal profilin üretimden sapmaları: [`README.md`](README.md).
Metrik adlarının kaynağı: [`docs/07-observability/metrik-envanteri.md`](../../docs/07-observability/metrik-envanteri.md).

**İki not, ikisi de zaman kaybı önler:**

- Komutlar **Git Bash** içindir. PowerShell 5.1'de `curl`, `Invoke-WebRequest`'in alias'ıdır ve `-s` gibi
  bayrakları anlamaz — PowerShell'de kalacaksan `curl.exe` yaz.
- `docker compose` komutları `deploy/local/` dizininden çalışır.

**Doğrulama durumu (2026-12-03):** ortam kaldırma, `psql` sorguları, `mvn test` / `mvn package`
bu makinede çalıştırıldı. **Job submit, Kafka'ya elle üretim, metrik grep'leri ve debug ayarları
henüz çalıştırılmadı** — ⚠️ ile işaretli; ilk denemede düzeltilirse satır burada güncellenir.

---

## 0. Haritada ne nerede

| Ne                            | Adres (host'tan)      | Not                                                                       |
| ----------------------------- | --------------------- | ------------------------------------------------------------------------- |
| Flink UI                      | http://localhost:8081 | job, operator zinciri, checkpoint, back-pressure                          |
| Flink metrikleri (JobManager) | http://localhost:9249 | **bizim counter'lar burada değil**, TaskManager'da                 |
| Prometheus                    | http://localhost:9090 | TM dahil her hedefi o scrape ediyor — metrik okumanın kısa yolu        |
| Grafana                       | http://localhost:3000 | giriş yok (lokal)                                                        |
| Kafka                         | `localhost:29092`   | container içinden `kafka:9092`                                         |
| PostgreSQL                    | `localhost:5432`    | `fleetstream` / `fleetstream` / db `fleetstream`                    |
| Redis                         | `localhost:6379`    | projeksiyon (T1.3 sonrası dolacak)                                       |
| Ingest API                    | http://localhost:8080 | host'ta `dotnet run` ile; `/health`, `/metrics`, `POST /readings` |

```bash
docker compose up -d                                    # ortamı kaldır
docker compose ps --format "table {{.Service}}\t{{.State}}"
docker compose logs kafka-init | tail -5                # topic'ler oluştu mu
```

---

## 1. Logları izlemek

```bash
docker compose logs -f flink-taskmanager               # job'ın kendi log'u (stdout + log4j) BURADA
docker compose logs -f flink-jobmanager                # submit, checkpoint, restart olayları
docker compose logs -f postgres kafka                  # birkaç servisi birlikte
docker compose logs --since 5m flink-taskmanager | grep -i "exception\|WARN"
```

- **Job'ın `System.out`'u TaskManager log'una düşer**, JobManager'a değil. `main()` içindeki satırlar
  (graph kurulumu) submit eden tarafta, operator içindeki satırlar TaskManager'da görünür.
- Flink UI → ilgili job → *TaskManagers* → *Logs* aynı log'u tarayıcıda gösterir (grep için terminal daha hızlı).
- **Ingest API host'ta çalışıyor**, log'u `dotnet run`'ın konsolunda; `docker compose logs`'ta yok.

---

## 2. Metrikleri izlemek — üç seviye

**(a) Ham endpoint.** Bizim counter'lar operator'de, yani **TaskManager'ın** 9249'unda; o port host'a
açılmamış (compose'da yalnızca JM'in portları yayınlı):

```bash
# ⚠️ doğrulanmadı — flink imajında wget var, curl olmayabilir
docker compose exec flink-taskmanager sh -c "wget -qO- localhost:9249 | grep fleetstream"
curl.exe -s localhost:8080/metrics | grep fleetstream_ingest          # ingest (host'ta)
```

**(b) Prometheus** — kısa yol, çünkü TM'i de o scrape ediyor:

```bash
# ⚠️ doğrulanmadı
curl -s "localhost:9090/api/v1/query?query=%7B__name__%3D~%22.%2Afleetstream.%2A%22%7D" \
  | python -c "import sys,json;[print(r['metric'].get('__name__'),r['metric'].get('reason',''),r['value'][1]) for r in json.load(sys.stdin)['data']['result']]"
```

Tarayıcıda: http://localhost:9090/graph → `{__name__=~".*fleetstream.*"}` (hepsini bir ekranda gör),
`up` (hangi hedef ayakta), `kafka_consumergroup_lag` (ADR-0003'ün 1. sinyali).

> **Flink reporter ad gövdesine dokunmaz, önüne scope ekler:** `fleetstream_duplicate_total` Prometheus'ta
> `flink_taskmanager_job_task_operator_fleetstream_duplicate_total` olarak görünür. Bu beklenen —
> ad gövdesi dokümanın sözü, prefix enstrümantasyonun işi (envanter §1). Tam biçimler T2.2'de yazılacak;
> `__name__=~".*fleetstream.*"` o yüzden bugünün en pratik sorgusu. `reason` label'ı aynen gelir.

**(c) Grafana** — panel yok henüz (T2.2). Explore → Prometheus datasource ile aynı sorgular.

---

## 3. Uçtan uca akış

### 3a. Job'ı submit et

```bash
cd ../../src/stream-jobs && mvn -q package && cd ../../deploy/local
# ⚠️ doğrulanmadı — T1.3.10 bunu compose'a mount olarak bağlayacak, bugün elle:
docker compose cp ../../src/stream-jobs/hot-path/target/hot-path-0.1.0-SNAPSHOT.jar flink-jobmanager:/tmp/hot-path.jar
docker compose exec flink-jobmanager flink run -d /tmp/hot-path.jar
docker compose exec flink-jobmanager flink list                      # JobID'yi al
docker compose exec flink-jobmanager flink cancel <JobID>
```

Submit'ten sonra Flink UI'da zincir görünür: `kafka-source → parse → asset-state → outoforder-sink`.
Operator'e tıklayıp `numRecordsIn/Out`'a bakmak, "kayıt buraya geldi mi" sorusunun en hızlı cevabı.

### 3b. Kafka'ya elle okuma bas (ingest olmadan — en hızlı yol)

Job, ingest'in yazdığı biçimi okur: `tenantId` ve `ingestTime` **payload'da olmak zorunda** (ingest onları
ekliyor — kontrat §1). Üç okuma, üç farklı sonuç:

```bash
# ⚠️ doğrulanmadı
docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh \
  --bootstrap-server kafka:9092 --topic telemetry.readings <<'EOF'
{"eventId":"11111111-0000-4000-8000-000000000001","tenantId":"00000000-0000-0000-0000-000000000001","assetId":"aaaaaaaa-0000-0000-0000-00000000000a","assetType":"ReeferContainer","eventTime":"2026-12-03T10:00:00.1234567+00:00","ingestTime":"2026-12-03T10:00:03Z","lat":41.0,"lon":29.0,"speed":0.0,"temperatureC":9.5,"humidityPct":55.0}
{"eventId":"11111111-0000-4000-8000-000000000001","tenantId":"00000000-0000-0000-0000-000000000001","assetId":"aaaaaaaa-0000-0000-0000-00000000000a","assetType":"ReeferContainer","eventTime":"2026-12-03T10:00:00.1234567+00:00","ingestTime":"2026-12-03T10:00:04Z","lat":41.0,"lon":29.0,"speed":0.0,"temperatureC":9.5,"humidityPct":55.0}
{"eventId":"11111111-0000-4000-8000-000000000002","tenantId":"00000000-0000-0000-0000-000000000001","assetId":"aaaaaaaa-0000-0000-0000-00000000000a","assetType":"ReeferContainer","eventTime":"2026-12-03T09:59:00Z","ingestTime":"2026-12-03T10:00:05Z","lat":41.0,"lon":29.0,"speed":0.0,"temperatureC":9.5,"humidityPct":55.0}
EOF
```

| Satır | Beklenen                                                                                                                   |
| ------ | -------------------------------------------------------------------------------------------------------------------------- |
| 1      | NORMAL — state kurulur, ana çıkışa geçer (tüketicisi T1.3.6'da bağlanacak)                                         |
| 2      | **DUPLICATE** — `fleetstream_duplicate_total` 1 artar, `.outoforder`'a **yazılmaz**                      |
| 3      | **SIRA DIŞI** — `fleetstream_outoforder_total{reason="older_event_time"}` 1 artar + `.outoforder`'a bir kayıt |

```bash
docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:9092 --topic telemetry.readings.outoforder --from-beginning --timeout-ms 5000
docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh \
  --bootstrap-server kafka:9092 --topic telemetry.readings --from-beginning --max-messages 3 --timeout-ms 5000
```

> Satır 2 bugün **duplicate olarak sayılmıyor**: state `toEpochMilli` ile tutuluyor, `.1234567`'nin
> mikrosaniyesi kesiliyor ve tekrar "yeni okuma" görünüyor. Düzeltmesi T1.3.6'da processor'a dokunurken.
> Runbook'un bu satırı o düzeltmenin testi: önce DUPLICATE görmüyorsan beklenen bu, sonra görmelisin.

### 3c. Gerçek uçtan uca (ingest API dahil)

```bash
cd ../../src/ingest-api && dotnet run        # ayrı terminal; host'ta :8080
curl.exe -s -o /dev/null -w "%{http_code}\n" -X POST localhost:8080/readings \
  -H "content-type: application/json" \
  -d '{"eventId":"11111111-0000-4000-8000-000000000009","assetId":"aaaaaaaa-0000-0000-0000-00000000000a","assetType":"ReeferContainer","eventTime":"2026-12-03T10:00:00Z","lat":41.0,"lon":29.0,"speed":0.0,"temperatureC":9.5,"humidityPct":55.0}'
```

`202` = Kafka ack'i geldi (FR-01). `400` = red; sebebi gövdede (`{"rejected":"range"}`) ve `.invalid`
topic'inde ham payload'la birlikte durur. `503` = back-pressure veya Kafka erişilemez (B-07).
`eventTime`'ı 25 saat geriye alırsan `too_old`, 10 dakika ileriye alırsan `future_event_time` görürsün (H-12).

### 3d. Veritabanı tarafı

```bash
docker compose exec -T postgres psql -U fleetstream -d fleetstream -c \
  "SELECT asset_type, measurement, comparison, threshold, duration_seconds FROM rule ORDER BY measurement;"
docker compose exec -T postgres psql -U fleetstream -d fleetstream -c \
  "SELECT id, asset_id, state, lower(period) AS ihlal_basi, upper(period) AS ihlal_sonu, source_lag_sn, created_at FROM alert ORDER BY id;"
# SLI-01 (T1.3.7'den sonra anlamlı): gecikme = created_at - lower(period)
docker compose exec -T postgres psql -U fleetstream -d fleetstream -c \
  "SELECT id, created_at - lower(period) AS gecikme FROM alert WHERE source_lag_sn < 60 ORDER BY id;"
```

---

## 4. Debug — kod akışını adım adım görmek

**(a) En hızlısı: job'ı IDE'de çalıştır.** `StreamExecutionEnvironment.getExecutionEnvironment()` cluster
yoksa **LocalStreamEnvironment** döner, yani `HotPathJob.main`'i IDE'den çalıştırmak tam bir mini Flink
başlatır ve `processElement`'teki breakpoint durur.

- Ortam değişkeni: `KAFKA_BOOTSTRAP_SERVERS=localhost:29092` (host'tan konuşacak).
- **Run config'de "include dependencies with provided scope" açılmalı** — `flink-streaming-java` ve
  `flink-clients` `provided` olduğu için aksi hâlde `NoClassDefFoundError` alırsın. ⚠️ doğrulanmadı.
- Tek okumayı 3b ile basıp breakpoint'te `verdict`, `lastEventTimeMs`, `reading.eventTime()`'a bakmak
  H-13 ayrımını gözle görmenin en kısa yolu.

**(b) Cluster'daki job'a remote debug.** `compose.yaml`'da taskmanager'a geçici olarak:

```yaml
    ports: ["5005:5005"]
    environment:
      FLINK_PROPERTIES: |
        ...
        env.java.opts.taskmanager: -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=*:5005
```

sonra IDE'den `localhost:5005`'e attach. ⚠️ doğrulanmadı. Tek TaskManager olduğu için lokalde çalışır;
üretimde paralellik yüzünden anlamsız.

**(c) Saf mantık — cluster'a hiç dokunmadan.** `rules-core` ve sınıflandırıcı testsiz çalıştırılabilir;
tek bir davranışı izlemek için: `mvn test -Dtest=ReadingClassifierTest` (ayrıntı `.claude/stack.md`).
Kural mantığının Flink'siz olması (ADR-0003) tam bunun için.

**(d) Ingest API.** `dotnet run` + IDE'den attach, veya `dotnet run` konsolunda tek isteği izle.
Akış tek dosyada (`Program.cs`) — endpoint'ten producer'a kadar tek breakpoint yeter.

---

## 5. "Trace" — bugün ne var, ne yok

**Dağıtık trace YOK.** Ingest'te OpenTelemetry var ama yalnızca **metrik** exporter'ı bağlı
(`AddPrometheusExporter`); span üretilmiyor, collector yok, job tarafında hiç OTel yok. Yani bir isteği
ingest'ten Flink'e kadar tek trace id ile takip etmek bugün mümkün değil.

**Bugünkü korelasyon anahtarı `eventId`** (cihaz koyar, retry'da değişmez — kontrat §1). Bir okumayı uçtan
uca aramanın yolu:

```bash
EV=11111111-0000-4000-8000-000000000001
docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
  --topic telemetry.readings --from-beginning --timeout-ms 5000 | grep $EV
docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server kafka:9092 \
  --topic telemetry.readings.outoforder --from-beginning --timeout-ms 5000 | grep $EV
docker compose logs flink-taskmanager | grep $EV
```

İkinci anahtar `tenantId:assetId` — Kafka partition key'i, Flink'in state key'i ve `alert` satırının
adresi aynı şey (B-04). Bir Asset'in yolunu aramak istiyorsan bununla ara.

Trace'in gerçekten gerekip gerekmediği ve bedeli (`eventId`'yi log'a basmak mı, OTel collector mı)
**kesit kapanışının gündem maddesi** — bugün yazılı boşluk.

---

## 6. Sık takılmalar

| Belirti                                              | Sebep                                                                                                    |
| ---------------------------------------------------- | -------------------------------------------------------------------------------------------------------- |
| Prometheus'ta `fleetstream` hedefi **DOWN**  | Beklenen: ingest host'ta çalışıyor, container ağında `ingest-api` adı yok. T1.6'da kapanır     |
| Metrik `/metrics`'te hiç yok                      | Counter yalnızca **ilk artıştan sonra** görünür (ör. `throttled_total` tetiklenmeden yok) |
| Şema değişikliği uygulanmıyor                   | `initdb/*.sql` yalnızca boş veri dizininde çalışır → `docker compose down -v`                 |
| Eski Kafka kaydı kayboldu                           | Lokal retention **2 saat** (README — sapma 2)                                                     |
| Job ayakta ama `alert` tablosu boş                | Beklenen: kural değerlendirmesi T1.3.6, Alert sink T1.3.7                                               |
| `NoClassDefFoundError: StreamExecutionEnvironment` | IDE run config'de `provided` scope dahil edilmemiş (§4a)                                             |
