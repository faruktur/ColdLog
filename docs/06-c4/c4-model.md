# C4 — Level 1 (Context), Level 2 (Container) ve Level 3 (Component — hot path)

**Girdiler:** `04-design/hld.md` (revize), `05-adr/0002`–`0004`, `03-capacity/bote-model.md` §3, `02-requirements/*`
**Kapsam:** ilk dikey kesit (telemetri ingest → kural değerlendirmesi → Alert) ve onun etrafındaki sınırlar.

Bu doküman yeni bir tasarım yapmıyor; **HLD ve ADR'lerde verilmiş kararları sınırlara oturtuyor.** Değeri de burada: bir kutu çizmek, o kutunun deployable olup olmadığını, hangi SLO'yu taşıdığını ve kiminle hangi protokolle konuştuğunu söylemeye zorluyor. §4'te bu zorlamanın ürettiği beş karar var — ikisi HLD'de yazılı olmayan boşluklardı.

> **Level 3 (component) ve Level 4 (code) bilinçli olarak çizilmiyor.** Level 3'ün tek ilginç kutusu kural motorunun içi olurdu; ADR-0003 onun sınırını zaten tek cümleyle çizdi (*"kural mantığı akış motorundan habersiz saf bir fonksiyon: `(state, reading) → violation?`"*). Kod yazılmadan component diyagramı çizmek, çizgileri uydurmak olur. Adım 6'da gerekirse eklenir.
>
> **Karar (2026-12-01, T1.1): eklenmiyor.** Ingest API için container = component — tek endpoint, tek validator, tek producer; çizilecek ikinci kutu yok. Bu, [`.claude/rules/code.md`](../../.claude/rules/code.md)'in *"C4 component seviyesi yazılmadan kod başlamaz"* kuralından **bilinçli bir sapmadır**; kesit kapanışında (`deploy/k8s/` notuyla birlikte) yeniden değerlendirilir. Level 3'ü hak eden ilk bileşen kural motorudur (hot path, T1.3+).
>
> **Revizyon (2026-12-03, T1.3.3): hot path için açıldı → §7.** Ingest API için karar değişmedi (container = component); sapma yalnızca o container için geçerliydi ve kesit kapanışında yine değerlendirilecek.

---

## 1. Level 1 — System Context

```mermaid
flowchart TB
    DEV["<b>Device</b><br/>[dış sistem · 100.000 adet]<br/>Reading üretir; ack alana kadar<br/>FIFO buffer'da tutar (24 saat)"]
    OP["<b>Fleet Operator</b><br/>[kişi · dispatcher, ofiste]<br/>Kural tanımlar, Alert'i görür,<br/>acknowledge eder"]
    FS["<b>FleetStream</b><br/>[sistem]<br/>Telemetriyi alır, kuralları değerlendirir,<br/>Alert üretir, canlı durumu sunar"]
    SIM["<b>Telemetri Simülatörü + Canary</b><br/>[dış sistem · Adım 7]<br/>Yük testi trafiği ve SLI-04'ün sürekli<br/>ihlal üreten sahte Asset'i"]
    NOTIF["<b>Bildirim kanalları</b><br/>e-posta / SMS / webhook<br/>[Faz 2 — yok]"]
    AI["<b>AI Agent</b><br/>[Faz 3 — yok]"]

    DEV -->|"Reading<br/>HTTPS/JSON · ~20.000/sn"| FS
    FS -->|"ack = kalıcı yazıldı<br/>veya 503 + Retry-After"| DEV
    OP -->|"kural CRUD, Alert listesi,<br/>canlı durum, acknowledge<br/>HTTPS/JSON"| FS
    SIM -.->|"sahte Reading"| FS
    FS -.->|"Alert dağıtımı"| NOTIF
    FS -.->|"doğal dilde sorgu"| AI

    style NOTIF stroke-dasharray: 5 5
    style AI stroke-dasharray: 5 5
    style SIM stroke-dasharray: 5 5
```

| Aktör / sistem | Yön | Not |
|---|---|---|
| **Device** | yazar | Sisteme veri yazan **tek** dış aktör. C-03 gereği Asset ↔ Device 1:1; FIFO buffer `hld.md` §2.1'in dayanağı. Cihaz yazılımı kapsam dışı. |
| **Fleet Operator** | okur + yazar | Yazdığı şeyler düşük hacimli ve insan hızında: kural tanımı (FR-08), acknowledge (FR-14). Slice 1'de arayüzü **API**; frontend Faz 2. |
| **Simülatör + Canary** | yazar | Adım 7'de yazılacak. **SLI-04 (A-03'ün ölçümü) buna bağlı** — bkz. §4.5. |
| Bildirim kanalları | — | Alert'in *üretimi* kesit içinde, *dağıtımı* değil (out-of-scope: Faz 2). |
| AI Agent | — | Faz 3. Cold path ve sorgu API'si olgunlaşmadan anlamsız. |

> **Reddin kodu 503'tür, 429 değil** *(2026-12-03, T1.3.1 — diyagram etiketi koda göre düzeltildi).* Throttle, cihazın çok hızlı yazması değil **sunucunun yetişemediği** durumdur (B-07); 429 seçilseydi SLI-02'nin 4xx'i hariç tutan tanımı ([`nfr-slo.md`](../02-requirements/nfr-slo.md) §7, label tablosu [`metrik-envanteri.md`](../07-observability/metrik-envanteri.md) §1) kendi kesintimizi error budget'tan **gizlerdi** — yani etiketin yanlışlığı kozmetik değildi. Ingest API 503 + `Retry-After` dönüyor (T1.1).

**Bu diyagramda bilinçli olarak olmayanlar:** Shipment/Trip ve ERP/TMS entegrasyonu (kapsam dışı — domain'i iki katına çıkarır), rota/ETA servisleri (farklı problem sınıfı), **ve bir kimlik sağlayıcısı.**

> **Kimlik doğrulama sınırı yok ve bu bir boşluk.** Out-of-scope dokümanı cihaz kimliğini *"verili kabul ediyoruz"* diyor, C-02 tenant bazlı auth'u kapsam dışı bırakıyor. Sonucu Level 1'de görünüyor: **100.000 cihaza açık bir ingest endpoint'i, önünde kimlik sınırı olmayan tek dış yüzey.** Yük testi için sorun değil; gerçek bir dağıtımda kapatılacak ilk şey bu. Kapsam dışı bırakılan bir şeyin diyagramda **boşluk olarak görünmesi**, listede satır olarak görünmesinden daha dürüst.

---

## 2. Level 2 — Container

```mermaid
flowchart TB
    DEV["Device<br/>[dış]"]
    OP["Fleet Operator<br/>[kişi]"]

    subgraph FS["FleetStream"]
        ING["<b>Ingest API</b><br/>[.NET 10 · stateless · 9 pod]<br/>Doğrula, ingest_time damgala,<br/>log'a yaz, ack dön"]
        LOG[("<b>Event Log</b><br/>[Kafka · 3 broker]<br/>telemetry.readings 48p<br/>.outoforder · .invalid")]
        HOT["<b>Hot Path Job</b><br/>[Flink · application mode]<br/>keyed state (son-durum + kural streak),<br/>stale timer, kural değerlendirmesi"]
        LATE["<b>Late Path Job</b><br/>[Flink · ayrı deployment]<br/>Slice 1: kaydet + say"]
        PROJ[("<b>Asset State Projection</b><br/>[Redis · 1+1 · 1 GB]<br/>son bilinen durum")]
        DB[("<b>Operational DB</b><br/>[PostgreSQL · 1+1]<br/>Alert · Rule · Asset registry")]
        API["<b>Operator API</b><br/>[.NET 10 · stateless]<br/>FR-16/17 okuma +<br/>FR-08/09 kural, FR-14 ack"]
        OBS["<b>Metrics & Dashboards</b><br/>[Prometheus + Grafana]<br/>SLI-01..04<br/>(Adım 6)"]
        TS[("<b>Time-Series Store</b><br/>[TimescaleDB]<br/>ADR-0002 · Faz 2")]
        UI["<b>Web UI</b><br/>[Angular 22]<br/>Faz 2"]
    end

    DEV -->|"HTTPS/JSON"| ING
    ING -->|"produce acks=all<br/>key: tenantId:assetId"| LOG
    LOG -->|"consume group<br/>48 partition"| HOT
    HOT -->|"sıra dışı okuma<br/>(side output)"| LOG
    LOG -->|"consume .outoforder"| LATE
    HOT -->|"Alert yaz<br/>(exclusion constraint)"| DB
    HOT -->|"best-effort sink"| PROJ
    DB -.->|"10 sn kural poll"| HOT
    API -->|"canlı durum"| PROJ
    API -->|"Alert, kural CRUD"| DB
    OP -->|"HTTPS/JSON"| API
    UI -.-> API
    HOT -.->|"Faz 2"| TS
    API -.->|"Faz 2"| TS
    ING -.-> OBS
    HOT -.-> OBS
    API -.-> OBS
    LOG -.-> OBS

    style TS stroke-dasharray: 5 5
    style UI stroke-dasharray: 5 5
    style OBS stroke-dasharray: 5 5
```

| Container | Teknoloji | Sorumluluk | State | Ölçekleme sürücüsü | Taşıdığı SLO |
|---|---|---|---|---|---|
| **Ingest API** | .NET 10 | FR-01–05; `ingest_time` damgası; back-pressure + `Retry-After` (B-07) | yok | istek/sn (9 pod, tepede ×2 — B-06/B-08) | **A-01 %99,9**, SLI-02 |
| **Event Log** | Kafka, 3 broker | Dayanıklılık sınırı, key bazında sıra, 7 günlük replay, tüketici paralelliği | 2,4 TB × RF3 ≈ 7 TB | disk ve partition sayısı (ADR-0004) | D-01'in taşıyıcısı |
| **Hot Path Job** | Flink, application mode | FR-06/07/10/11/12/13/**15** + H-01 dedup; stale timer (§5.2) *(2026-12-03, T1.3.1: FR-15 eklendi — auto-resolve'u hiçbir container taşımıyordu)* | **yönetilen keyed state ~25 MB** | partition paralelliği (JM 2×1 + TM 3×2 vCPU) | **A-03 %99,9**, L-01, SLI-01/04 |
| **Late Path Job** | Flink, ayrı deployment | Sıra dışı okumaları kaydet + say (Slice 1); Faz 2'de yeniden değerlendirme | Slice 1'de yok | hacim nadir | **SLO yok — bilinçli boşluk** (B-03/H-03) |
| **Operator API** | .NET 10 | FR-16/17 okuma; FR-08/09 kural CRUD; FR-14 acknowledge | yok | dispatcher sayısı (~50) | **A-02 %99,5**, L-02, SLI-03 |
| **Asset State Projection** | Redis | Query için son-durum görünümü (H-07) | 30 MB, **türetilmiş** | 20.000 yazma + 5.000 okuma/sn (§2.9) | A-02'ye dahil |
| **Operational DB** | PostgreSQL | Alert (+ exclusion constraint), Rule, Asset registry *(2026-11-30: registry Slice 1'de açılmadı — onu okuyan bileşen yok; gerekçe `deploy/local/initdb/01-schema.sql` sonunda)* | küçük (§2.11: 2.500 Alert/gün) | yok | A-03'e dahil — bkz. §4.4 |
| **Metrics & Dashboards** | Prometheus + Grafana | SLI-01..04 ve ADR'lerin erken uyarı sinyalleri | — | — | ölçümün kendisi (Adım 6) |
| *Time-Series Store* | TimescaleDB | Cold path (R-01/R-02) | ~3 TB | — | *Faz 2 — ADR-0002 **Öneri*** |
| *Web UI* | Angular 22 | Harita, grafik, Alert ekranı | — | — | *Faz 2* |
| *Analytics DB* | **TBD** | FR-19 agregasyon | — | — | *B-10: karar verecek sayı yok* |

**Bu bir deployment diyagramı değil.** k8s namespace'leri, node havuzları, ingress ve checkpoint depolaması Adım 6'da çizilir; buradaki "9 pod", "3 broker" gibi sayılar BOTE §3'ün mertebe tahminleri, dağıtım kararı değil.

---

## 3. Dikey okuma: bir Reading'in yolu

```
Device → Ingest API        doğrula (FR-04/05) → ingest_time → produce(acks=all)
                           ack ancak min.insync.replicas=2 sağlandıktan sonra döner (D-01)
     → Event Log           partition = hash(tenantId:assetId) → Asset'in sırası korunur
     → Hot Path Job        keyed state: last_event_time ile karşılaştır
                             event_time > last  → son-durumu güncelle, kuralları değerlendir,
                                                  stale timer'ı yenile
                             event_time ≤ last  → .outoforder topic'ine yaz + say (H-03)
     → Alert               Violation → H-01 aralık mantığı → PostgreSQL (exclusion constraint)
     → Projection          best-effort sink → Redis → Operator API → dispatcher ekranı
```

Bu zincir SLI-01'in ölçtüğü şeydir: `alert.created_at − lower(alert.period)`, p99 ≤ 5 sn — ve filtresi `ingest_time − event_time < 60 sn` (`hld.md` §3.5).

---

## 4. Diyagramın zorladığı beş karar

### 4.1 Hot path ve late path **ayrı** Flink deployment'ı (C4-01)

HLD ikisini "iki consumer" diye yazmıştı; container sınırı çizilince soru keskinleşti: aynı akış motoru cluster'ında iki job mu, iki ayrı deployment mı?

| Seçenek | Artı | Eksi |
|---|---|---|
| Tek session cluster, iki job | Tek JobManager, tek deploy hattı, kaynak paylaşımı | **Paylaşılan arıza alanı:** SLO'su olmayan bir job (late path), A-03 taşıyan job ile aynı JobManager ve aynı TaskManager slot'larını paylaşır. Late path'in OOM'u veya checkpoint hatası hot path'i etkiler |
| **İki application-mode deployment** *(seçildi)* | Arıza alanları ayrı; late path Faz 2'de ağırlaşsa (TSDB sorguları) hot path'i etkilemez; ölçekleme bağımsız | İkinci JobManager = ek operasyonel yük ve ek vCPU, 0,8 core'luk toplam iş için |

Gerekçe `hld.md` §7'nin mantığının aynısı: **SLO'su olan bir bileşen, SLO'su olmayan bir bileşenle arıza alanı paylaşmaz.** Degradation listesinde late path 1. sırada feda edilebilirken hot path 5. sırada *"hiçbir koşulda feda edilmez"* yazıyorsa, ikisi aynı process grubunda duramaz.

### 4.2 Ingest API ve Operator API ayrı container (C4-02)

İkisi de .NET; tek deployable yapmak daha az iş olurdu. Üç gerekçe ayırıyor:

1. **Farklı SLO:** A-01 %99,9 ile A-02 %99,5 aynı deployable'da birlikte tutulamaz — tek availability sınıfı olur, hem de yüksek olanı.
2. **Farklı ölçekleme sürücüsü:** 20.000 istek/sn ile ~50 dispatcher. Aynı pod'da ölçeklemek, sorgu trafiği için 9 pod çalıştırmak demek.
3. **`hld.md` §7'nin 2. degradation adımı:** *"Sorgu API'si rate limit'lenir"*. Aynı deployable'da bu cümle uygulanamaz — sorguyu kısmak ingest'i kısmak olur. ADR-0003 ①'in 3. gerekçesiyle aynı hata, bu kez API katmanında.

### 4.3 Operatör yazmaları için ayrı servis yok (C4-03)

FR-08/09 (kural CRUD) ve FR-14 (acknowledge) **yazma** işlemleri; "okuma API'si" adı onları dışarıda bırakıyordu. Ayrı bir admin servisi açmak yerine aynı container'a konuyor — hacmi insan hızında (dispatcher mertebesi), SLO'su aynı (A-02), bağımlılığı aynı (PostgreSQL). Bu yüzden container'ın adı **Operator API**: operatörün tek yüzeyi. Ayrı bir deployable, karşılığı olmayan bir sınır olurdu.

### 4.4 A-03'ün bağımlılık yüzeyi: Kafka + Flink + **PostgreSQL** (C4-04)

Oklar çizilince görünen şey: Alert yazımı PostgreSQL'e gidiyor, yani **A-03 (%99,9) üç bileşenin birleşimine bağlı.** `hld.md` §5.1 bunu *"hot path'in Kafka dışında veri bağımlılığı yok — Alert yazımı hariç"* diye yazmıştı; "hariç" kelimesinin bedeli burada ölçülüyor.

PostgreSQL kesintisinde ne olur:

```
Alert yazımı başarısız → Flink retry → checkpoint ilerlemez → back-pressure → consumer lag büyür
sonuç: Alert KAYBI yok (Kafka'da duruyor, offset ilerlemedi), Alert GECİKMESİ var
       → D-01 korunur, L-01 ihlal edilir
```

Bu, D-01 > L-01 öncelik sırasıyla (ve §7'nin mantığıyla) tutarlı: kayıp yerine gecikme. **Karara bağlanan şey, bunun kabul edilmesi:** Alert yazımı için ara tampon (outbox topic) veya PostgreSQL'i hot path'ten çıkaracak bir mekanizma **kurulmuyor** — çünkü §2.11'e göre hacim 0,03 Alert/sn ve ek bir tampon, H-01'in exclusion constraint'ini (aralık çakışmasını veritabanına doğrulatma) devre dışı bırakırdı. H-01 bu projede idempotency'nin tek gerçek mekanizması; onu bir tampon uğruna gevşetmek yanlış takas.

Yazılı sonucu: **A-03'ün SLO bütçesi üç bileşen arasında paylaşılıyor** ve PostgreSQL'in availability'si Adım 7'de ölçülecek kalemler arasına giriyor (H-08).

### 4.5 SLI-04'ün bileşeni yok (C4-05)

Level 1 çizilirken ortaya çıktı: **A-03'ün tek gerçek ölçümü (SLI-04 — canary Asset'in Alert yaşı) Slice 1'de var olmayan bir bileşene bağlı.** Canary, Adım 7'nin telemetri simülatörünün bir parçası olarak yazılacak; o zamana kadar A-03 için **uçtan uca sinyal yok**, yalnızca dolaylı göstergeler (consumer lag, back-pressure) var — ki `nfr-slo.md` zaten *"lag bu üç durumda da sağlıklı görünür"* diyerek bunların yetersizliğini yazmıştı.

Sonuç bir karar değil, bir **sıra** düzeltmesi: canary, Adım 7'nin load test aracının içinde değil, **Adım 6'nın observability işinin ilk parçası** olarak yazılır. Yoksa "A-03'ü ölçüyoruz" cümlesi load test gününe kadar doğru olmaz.

---

## 5. Karar haritasına eklenen satırlar

| # | Nereden çıktı |
|---|---|
| **H-08** | §4.4 — A-03'ün bağımlılık yüzeyi ve PostgreSQL kesintisindeki davranış |
| **H-09** | §4.1 — hot path / late path ayrı deployment |
| **H-10** | §4.5 — canary'nin Adım 6'ya alınması (ölçüm boşluğu) |
| **H-14** | §7.1 — kural dağıtımının broadcast state ile yapılması *(2026-12-03, T1.3.3)* |

§4.2 ve §4.3 tabloya satır açmıyor: ikisi de mevcut kararların (A-01/A-02 ayrımı, §7'nin degradation sırası) doğrudan sonucu, yeni bir dayanak getirmiyorlar.

---

## 6. Sırada ne var

Adım 6 (dikey kesit kodu) bu diyagramdaki **dolu çizgili** kutuların tamamını kapsıyor; dashed olanlar kapsam dışı. Adım 6'ya bu dokümandan giren iki ek madde:

1. İki ayrı Flink deployment'ının CI/deploy hattı (§4.1).
2. Canary + SLI-04 enstrümantasyonu, load test aracından **önce** (§4.5).

---

## 7. Level 3 — Component (Hot Path Job) *(2026-12-03, T1.3.3)*

Yukarıdaki blok Level 3'ü *"Level 3'ü hak eden ilk bileşen kural motorudur"* diyerek T1.3'e bırakmıştı. Burada açılıyor ve **yalnızca Hot Path Job için**: diğer container'larda container = component (Ingest API'de tek endpoint/validator/producer, Operator API henüz yazılmadı, sink'ler tek işli).

```mermaid
flowchart TB
    LOG[("Event Log<br/>[Kafka]<br/>telemetry.readings 48p")]
    DB[("Operational DB<br/>[PostgreSQL]")]
    RDS[("Asset State Projection<br/>[Redis]")]
    OOOT[("telemetry.readings<br/>.outoforder")]

    subgraph HOT["<b>Hot Path Job</b> — tek Flink application, tek JAR"]
        SRC["<b>Kafka Source</b><br/>[KafkaSource · paralellik = 48]<br/>offset'ler checkpoint'te"]
        PARSE["<b>Reading Parser</b><br/>[map]<br/>JSON → Reading DTO · toleranslı<br/>zaman damgası (kontrat §1.1)"]
        PROC["<b>Asset State Processor</b><br/>[KeyedBroadcastProcessFunction · keyBy(tenantId:assetId)]<br/>son-durum + kural streak state (H-06) · H-13 duplicate/sıra dışı ayrımı<br/>processing-time stale timer (§5.2) · lag bastırma"]
        CORE("<b>rules-core</b><br/>[saf Java modülü — Flink bağımlılığı YOK]<br/>(state, reading, rule) → violation?")
        POLL["<b>Rule Poller</b><br/>[source · 10 sn · paralellik 1]<br/>SELECT max(version) (FR-09, H-05)"]
        ALERT["<b>Alert Sink</b><br/>[JDBC sink]<br/>H-01 genişlet-veya-ekle · EXCLUDE ihlalinde yeniden oku<br/>INSERT ... RETURNING created_at → SLI-01"]
        PROJS["<b>Projection Sink</b><br/>[best-effort · hata yutulur + metrik]<br/>H-07"]
        OOOS["<b>Out-of-order Sink</b><br/>[KafkaSink]<br/>side output (H-03)"]
    end

    LOG --> SRC --> PARSE --> PROC
    POLL -->|"broadcast state<br/>(C4-06)"| PROC
    PROC -.->|"kütüphane çağrısı,<br/>operator değil"| CORE
    PROC -->|"violation"| ALERT
    PROC -->|"son-durum"| PROJS
    PROC -->|"side output"| OOOS
    ALERT --> DB
    DB -.->|"10 sn poll"| POLL
    PROJS --> RDS
    OOOS --> OOOT

    style CORE stroke-dasharray: 3 3
```

| Component | Tipi | Sorumluluk | State | Dayanak | Metrik |
|---|---|---|---|---|---|
| **Kafka Source** | `KafkaSource` | `telemetry.readings` tüketimi; offset'ler state ile **birlikte** checkpoint'lenir (§2.3'ün replay argümanının dayanağı) | offset | ADR-0004, B-04 | `kafka_consumergroup_lag` |
| **Reading Parser** | `map` | JSON → DTO; zaman damgasını **toleranslı** okur (kontrat §1.1). Parse hatası sessizce düşmez: sayılır | yok | kontrat §1/§1.1 | `fleetstream_parse_failures_total` |
| **Asset State Processor** | `KeyedBroadcastProcessFunction` | Son-durum ilerletme (FR-06/07), H-13 ayrımı, kural değerlendirmesi + streak, stale timer, lag bastırma, FR-15 ters streak | **~25 MB keyed** (H-06, B-02) + broadcast kurallar | H-04/06/13, FR-06/07/10..13/15 | `duplicate_total`, `outoforder_total{reason}`, `stale_assets`, `stale_suppressed_total`, `rule_state_bytes` |
| **rules-core** | saf Java modülü *(operator değil)* | `(state, reading, rule) → violation?` — tek karar noktası | yok | ADR-0003, `code.md` | — *(testi JUnit, metriği yok)* |
| **Rule Poller** | source, paralellik 1 | 10 sn'de bir kuralları okur, broadcast stream'e basar | son görülen `version` | FR-09, H-05, **C4-06** | `fleetstream_rule_version` |
| **Alert Sink** | JDBC sink | H-01 aralık mantığı, EXCLUDE ihlalinde yeniden oku-genişlet, `RETURNING created_at` ile gecikmeyi ölçer | yok | H-01, H-08, §3.4 | `alerts_created_total{rule_id}`, `alert_latency_seconds` |
| **Projection Sink** | best-effort sink | Son-durumu Redis'e yazar; hata **yutulur**, metrik artar | yok | H-07 | `projection_lag_seconds`, `projection_write_failures_total` |
| **Out-of-order Sink** | `KafkaSink` | Side output'u `.outoforder` topic'ine yazar | yok | H-03, H-13 | *(sayım processor'da)* |

> Metrik adları gövde olarak yazıldı; prefix (`fleetstream_`) ve suffix reporter'ın işi — [`metrik-envanteri.md`](../07-observability/metrik-envanteri.md) §1'in genel kuralı.

### 7.1 C4-06 — Kural dağıtımı: broadcast state, instance başına poll değil

HLD §6 *"hot path 10 sn'de bir PG'yi yoklar"* diyor; component sınırı çizilince soru keskinleşti: **kim** yokluyor?

| Seçenek | Sonuç |
|---|---|
| Her paralel instance kendi poll'unu yapar | 48 subtask × 10 sn = PG'ye sürekli 48 ayrı sorgu; dahası instance'lar **farklı kural sürümleriyle** çalışabilir — `fleetstream_rule_version` subtask'lar arasında ayrışır ve metrik tek bir şey söylemez |
| **Tek source + broadcast state** *(seçildi)* | PG'ye tek bağlantı, paralellikten bağımsız; tüm subtask'lar aynı sürümü görür; kurallar checkpoint'in parçası olur (job restart'ında PG dönene kadar eski kurallarla çalışılabilir) |

Bedeli: processor artık `KeyedProcessFunction` değil `KeyedBroadcastProcessFunction` — broadcast tarafı keyed state'e doğrudan dokunamaz (`applyToKeyedState` gerekir). Kural değişiminin mevcut streak'leri **sıfırlamadığı** bu yüzden bilinçli: yeni kural yeni streak'le başlar, geçmişe dönük yeniden değerlendirme yapılmaz (FR-13'ün Faz 2 sınırıyla aynı sebep — geçmiş okumalar state'te yok).

Karar haritasına satırı: **H-14**.

### 7.2 C4-07 — SLI-01'i Alert Sink yayınlar, processor değil

`alert_latency_seconds` = `created_at − lower(period)` ve `created_at` **PostgreSQL'in saati** (§2 zaman tablosu). Processor o değeri bilmiyor; `INSERT ... RETURNING created_at` ile öğrenen taraf sink. Dolayısıyla SLI-01'in enstrümantasyonu sink'te durur — iki ayrı saat kullanmamanın tek ucuz yolu.

Satır açmıyor: SLI-01'in dayanağı zaten **B-01**, bu yalnızca onun kodda nereye düştüğü. (§4.2 ve §4.3 ile aynı gerekçe.)

### 7.3 C4-08 — Lag bastırma sinyali nereden okunuyor

HLD §5.2 *"consumer lag eşiğin altına inene kadar stale üretimi bastırılır"* diyor ama **job'un lag'i nasıl bildiğini** yazmıyordu. Component seviyesinde bu bir boşluk: `kafka_consumergroup_lag` Prometheus'ta yaşıyor, processor'ın içinde değil — oradan okumak hot path'e Kafka dışı bir **veri** bağımlılığı eklerdi (H-06 ihlali).

> **Çözüm: proxy, processor'ın kendi içinde.** Bastırma kararı `now − ingest_time` (işlenen son okumanın yaşı) ile verilir. Mantığı §5.1'in aynısı: lag yüksekken işlenen okumalar **eski** olur, yani gecikmenin kanıtı veri akışının kendisinde taşınıyor. Dış bağımlılık yok, ek state yok (zaten tutulan `last_ingest_time`).

**Eşik yazılmadı** — T3.4'ün ölçümüne bırakıldı (`karar-haritasi.md` H-04; tahminle sayı yazılmaz, `core.md` kural 1). Proxy'nin kendisi H-04'ün *"yanlış stale fırtınası"* korumasının uygulanışıdır, yeni bir karar değil: H-04 satırına revizyon notu olarak yazıldı.

### 7.4 Level 3'ün açmadığı kutular

`rules-core`'un **içi** çizilmiyor (Level 4 olurdu ve ADR-0003 sınırı tek cümleyle çizdi), Late Path Job'ın içi çizilmiyor (Slice 1'de tek operator: tüket + say), Operator API'nin içi yazıldığında değerlendirilecek.

