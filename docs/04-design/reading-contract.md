# Reading Kontratı

**Girdiler:** `02-requirements/functional.md` FR-01..FR-05, `02-requirements/nfr-slo.md` D-02/D-03/C-01/C-02/C-03, `03-capacity/bote-model.md` §2.1–2.3, `04-design/hld.md` §1/§2, `01-project-info/glossary.md`
**Kapsam:** Device'ın yazdığı tek bir Reading'in alanları, geçerlilik kuralları ve kimin ne koyduğu. Üç bileşenin (Ingest API, hot path, late path) ortak dili budur.

Bu doküman **şemayı** tanımlar. Aynı okumanın tekrar işlenmesinin nasıl ayırt edileceği (duplicate ↔ sıra dışı) şemanın değil state mantığının konusu; [`hld.md`](hld.md) §2.3'te karara bağlandı (**H-13**): `eventTime` eşitliği + `eventId` eşitliği.

---

## 1. Alanlar

| Alan (JSON) | Tip | Zorunlu | Kim koyar | Not |
|---|---|:---:|---|---|
| `eventId` | UUID (string, 36) | ✅ | **Device** | FR-02'nin dayanağı. Retry'da **aynı** kalmak zorunda — değişirse duplicate tespit edilemez. |
| `assetId` | UUID (string, 36) | ✅ | Device | Partition key'in ikinci parçası (B-04). |
| `assetType` | `Truck` / `AirCargo` / `ReeferContainer` | ✅ | Device | §3 |
| `eventTime` | ISO-8601, UTC, **ms veya daha ince** | ✅ | **Device** | Ölçümün yapıldığı an (glossary: *Event-time*). Çözünürlük alt sınırı yok — §1.1 |
| `lat` | number, −90..90 | ✅ | Device | |
| `lon` | number, −180..180 | ✅ | Device | |
| `speed` | number, km/h | ✅ | Device | |
| `temperatureC` | number, °C | ➖ | Device | Asset Type'a göre beklenir; §2.2 |
| `humidityPct` | number, % | ➖ | Device | Asset Type'a göre beklenir; §2.2 |
| `tenantId` | — | ❌ | **Ingest API** | Payload'da **taşınmaz.** C-02 tek tenant: ingest sabit değer atar. Kafka key'i ve DB şeması `tenantId` taşımaya devam eder (C-02'nin tek yönlü kapı önlemi), ama cihaz onu bilmez. |
| `ingestTime` | ISO-8601 | ❌ | **Ingest API** | Kabul anında damgalanır (`hld.md` §2). Cihazdan gelirse **yok sayılır** — SLI-01'in filtresi ve stale tespiti (H-04) buna bağlı; cihaza bırakılırsa ikisi de manipüle edilebilir hâle gelir. |

**Adlandırma:** JSON tarafı `camelCase`, PostgreSQL tarafı `snake_case` (`event_time`, `ingest_time`). Dokümanlardaki `event_time` / `ingest_time` yazımı **terim adıdır**, JSON alan adı değil — ikisi aynı kavramı gösterir, çelişki değildir.

### 1.1 Zaman damgası çözünürlüğü — parse eden taraf toleranslıdır *(2026-12-03, T1.3.1)*

`eventTime` ve `ingestTime` ISO-8601/UTC'dir; çözünürlük **ms veya daha ince** olabilir (mikrosaniye dahil) ve offset biçimi (`Z` veya `+00:00`) serbesttir. Kontratın ilk hâli *"ms çözünürlük"* diyordu; T1.1'de .NET tarafının `DateTimeOffset` ile **mikrosaniye** ürettiği görüldü ve JVM tarafı aynı damgayı `Instant` ile okuyacak — ikisi de standardın içinde, çelişen taraf kontratın kendisiydi.

> Sorumluluk **okuyan taraftadır:** her iki parser da daha ince çözünürlüğü kaybetmeden kabul eder. Doğrulaması bir JVM parse testidir (T1.3.5), kontrata yazılmış bir daraltma değil. Kontratı ms'e sabitleyip .NET'e özel bir converter yazmak, standardın altına inmek olurdu: bedeli var (iki tarafta ek kod), faydası yok (hiçbir tüketici ms'ten fazlasına takılmıyor).

## 2. Geçerlilik kuralları (FR-04, FR-05)

FR-04 *"şemaya uymayan veya **fiziksel olarak imkânsız** değer"* diyor — *beklenmedik* değer demiyor. Bu ayrım kontratın merkezinde: aşağıdaki aralıklar **sensör sağlık kontrolüdür**, iş kuralı değil. 8 °C eşiği kural motorunun işi (C-01); −300 °C'yi burada keseriz.

### 2.1 Aralıklar

| Alan | Kabul aralığı | Kaynak |
|---|---|---|
| `lat` / `lon` | −90..90 / −180..180 | Tanım gereği — varsayım değil |
| `humidityPct` | 0..100 | Tanım gereği (bağıl nem) |
| `temperatureC` | **−50 .. +60** | **Varsayım:** reefer alt sınırı derin donmuş kargo için −40 mertebesinde (glossary: *Cold Chain*), sensör kalibrasyon payıyla −50. Üst sınır: güneş altında kapalı konteyner içi. |
| `speed` | **0 .. 1000 km/h** | **Varsayım:** `AirCargo` kapsamda olduğu için kara aracı sınırı kullanılamaz (glossary: *Asset Type*); kargo uçağı seyir hızı ~900 km/h mertebesinde. Asset Type bazlı daha sıkı aralık **teknik borç** — §6. |
| `eventTime` | `now − 24 saat` .. `now + 5 dakika` | Geriye: FR-05 + D-03. İleriye: **varsayım**, §2.3 |

### 2.2 Eksik ölçüm red sebebi değildir

`temperatureC` ve `humidityPct` opsiyonel. Asset Type hangi sensörlerin beklendiğini belirler (glossary) ama **beklenen sensörün eksik olması Reading'i reddetmez**: bozuk bir sıcaklık sensörü yüzünden o Asset'in konum verisini de kaybetmek, FR-04'ün korumaya çalıştığı şeyin tersidir. Eksiklik sayılır (`fleetstream_ingest_missing_measurement_total`), reddedilmez — ve o Asset'in sıcaklık kuralı değerlendirilemediği için **sessizce** değil, Stale Asset mantığının (FR-11) dışında kalan ayrı bir boşluk olarak kalır (§6).

Beklenmeyen bir ölçüm alanı (kamyonda nem) reddedilmez, yok sayılır: kural motoru o kuralı zaten uygulamıyor.

**Hangi Asset Type hangi ölçümü bekler** (2026-12-01, T1.1'de eklendi — metrik `fleetstream_ingest_missing_measurement_total{measurement, asset_type}` bu tabloya dayanır):

| Asset Type | Beklenen | Gerekçe |
|---|---|---|
| `ReeferContainer` | `temperatureC`, `humidityPct` | Soğuk zincir: hem sıcaklık hem kargo nemi izlenir (glossary: *Cold Chain*) |
| `AirCargo` | `temperatureC` | Sıcaklık izlenir; kargo nemi için **varsayım:** hava kargosunda nem sensörü beklenmiyor |
| `Truck` | — | Glossary: *"bir kamyonda kargo nemi yoktur"*; sıcaklıklı kamyon (reefer trailer) bu kesitte `ReeferContainer` olarak beyan edilir |

`lat` / `lon` / `speed` zorunlu alanlar (§1), yani "eksik" olamazlar — eksiklik yalnızca iki opsiyonel ölçüm için sayılır. Envanterdeki `measurement` label'ının `speed` değeri bu yüzden pratikte hiç artmaz; liste şema CHECK'i ile hizalı olduğu için daraltılmadı.

> Bu tablo bir **varsayım**dır, sistem kaydı değil: Asset Type'ın kendisi de cihaz beyanı (§3). Yanlış beyan edilmiş bir type, eksik ölçüm sayımını da yanlış yapar — §3'ün teknik borcunun aynı kökü.

### 2.3 İleri tarihli `eventTime` — kapatılan boşluk

FR-05 ve D-03 yalnızca **geriye** dönük sınır koyuyor (24 saat). İleri tarihli bir damga hiçbir gereksinimde yazılı değildi ve bu, kontratın bulduğu bir boşluktur. Kapatılmasının sebebi tek bir Reading'in bir Asset'i kör edebilmesi:

```
cihaz saati 3 saat ileri → eventTime = now + 3 saat → kabul edilirse:
  state.last_event_time 3 saat ileri taşınır
  → sonraki 3 saatin GERÇEK okumaları "event_time <= last" olur
  → hepsi sıra dışı sayılır, Asset state ilerlemez, kurallar değerlendirilmez
  → ve stale timer her okumada yenilendiği için Stale Asset de üretilmez
sonuç: Asset sessizce kör olur — hiçbir alarm, hiçbir ihlal
```

**Karar: `eventTime > now + 5 dakika` olan Reading reddedilir** (FR-04'ün *"fiziksel olarak imkânsız"* kapsamında: gelecekte ölçüm yapılamaz) ve `fleetstream_ingest_rejected_total{reason="future_event_time"}` ile sayılır. 5 dakika **varsayım**: NTP'siz cihazda dakikalar mertebesinde saat sapması normal davranış, saatler mertebesinde değil.

### 2.4 Reddedilen Reading nereye gider

FR-04 gereği kaybolmaz: `telemetry.readings.invalid` topic'ine, **red sebebi ile birlikte** yazılır (ADR-0004). Metrik `fleetstream_ingest_rejected_total{reason}` — `reason` değerleri: `schema`, `range`, `too_old` (FR-05), `future_event_time`.

## 3. `assetType` payload'da taşınır

Kural tanımı Asset Type bazında (FR-08, C-01), yani hot path her Reading için Asset'in type'ını bilmek zorunda. Bu eşlemenin yolu hiçbir dokümanda yazılı değildi.

**Karar: `assetType` Reading payload'ında taşınır.** Sonucu: hot path'in Kafka dışı veri bağımlılığı **artmıyor** — `hld.md` §5.1'in *"hot path'in Kafka dışında hiçbir veri bağımlılığı yoktur"* sözü, mevcut kural poll'u (§6) dışında korunuyor.

| | Payload *(seçildi)* | Registry poll *(alternatif)* |
|---|---|---|
| Hot path bağımlılığı | yok | +1 kaynak (PostgreSQL asset registry), 10 sn poll |
| State maliyeti | yok | ~100K × 40 B ≈ 4 MB — BOTE §2.4'ün 25 MB mertebesini değiştirmez |
| Payload maliyeti | ~28 B/event → §4 | yok |
| Güven modeli | **cihazın beyanına güvenilir** | sistem kaydı yetkili |
| Type değişimi | yeni okumalardan itibaren geçerli | aynı |

> **Teknik borç — kabul edilen bedel:** Asset Type sistemin kaydı değil, cihazın beyanı oluyor. Yanlış veya değiştirilmiş bir `assetType` yanlış kural setinin uygulanmasına yol açar ve bunu yakalayan bir kontrol yok (kimlik doğrulama sınırının olmaması — `c4-model.md` §1 — bu borcu büyütüyor).
> **Ne zaman yükseltilir:** auth sınırı geldiğinde veya Asset registry Slice 1 dışında bir ihtiyaç için zaten okunur hâle geldiğinde → registry poll'a geçilir, payload alanı doğrulama için tutulur.

## 4. Payload boyutu — BOTE ile karşılaştırma

BOTE §2.1 payload'ı **~200 B JSON** olarak hesaplamıştı; o hesapta `eventId` ve `assetType` **yok** (`tenantId` de yoktu, bu kontratta da yok).

```
BOTE §2.1 temeli                                      ~200 B
+ eventId   (36 B değer + ~11 B alan adı/noktalama)    ~47 B
+ assetType (~15 B değer + ~13 B alan adı)             ~28 B
                                                      -------
kontrat sonucu                                        ~275 B   (+%37)
```

Aşağı akış etkisi (BOTE §2.2–2.3'ün formülleri, yeni payload ile):

| | B-05 varsayımı (200 B) | Kontrat (275 B) | Sonuç |
|---|---|---|---|
| Ingest bant genişliği | 4 MB/sn (tepe 8) | ~5,5 MB/sn (tepe ~11) | 1 Gbit NIC'in %9'u — **karar değişmiyor** |
| Kafka 7 gün × RF3 | ~7 TB | **~9,9 TB** | Mertebe aynı, ama B-04'ün disk tahmini %37 sapıyor |

> **BOTE güncellenmiyor, sabit bırakılıyor.** Tahmini geriye dönük düzeltmek Adım 7'nin *tahmin vs ölçülen* karşılaştırmasını anlamsız kılar. Sapma, sebebi ve aşağı akış etkisi ayrı bir kayıtta tutulur: [`03-capacity/bote-sapmalar.md`](../03-capacity/bote-sapmalar.md) — **SAP-01**. `karar-haritasi.md` B-05 satırı o kayda atıf verir.

## 5. Kontratın iki dilde tek kaynaktan tutulması

ADR-0005'in kabul ettiği bedel: aynı şema hem .NET hem JVM tarafında temsil edilecek.

**Karar: bu doküman tek kaynaktır; iki tarafta da DTO elle yazılır ve her iki tarafta şemaya karşı bir doğrulama testi durur.** Kod üretimi (JSON Schema → DTO) seçilmedi: bir araç, bir build adımı ve iki toolchain'de iki eklenti karşılığında 11 alanlık bir şemayı senkron tutuyor.

```
shortcut: kontrat iki dilde elle tutuluyor, alan sayısı iki katına çıkarsa veya
          şema versiyonlanmaya başlarsa JSON Schema + kod üretimine geçilir
```

## 6. Bilinçli boşluklar

| Konu | Durum |
|---|---|
| `assetType`'ın cihaz beyanı olması | **Teknik borç** — §3, yükseltme tetikleyicisi yazılı |
| `speed` aralığının Asset Type'tan bağımsız olması | Teknik borç: tek global aralık, `AirCargo` yüzünden gevşek. Kamyonda 900 km/h reddedilmez. |
| Beklenen sensörün eksik olması | **Ölçülüyor, alarm üretmiyor.** Sıcaklık sensörü bozuk bir reefer "sessiz" değil (konum verisi geliyor), ama sıcaklık kuralı hiç değerlendirilmiyor ve FR-11 bunu yakalamıyor. Kapatılması yeni bir kural tipi gerektirir — kapsam dışı (C-01). |
| Şema versiyonlama | **Yok.** Slice 1'de tek sürüm; `schemaVersion` alanı eklenmedi, çünkü eklenecek sürüm yok. İkinci sürüm doğduğunda bu kontrat revize edilir. |
