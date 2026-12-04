# BOTE Sapma Notları

**BOTE sabittir.** [`bote-model.md`](bote-model.md) ve [`bote.py`](bote.py) Adım 2'de yazıldıkları hâlde bırakılır; sonradan öğrenilen hiçbir sayı oraya geri yazılmaz. Sebep: BOTE'nin değeri bugünkü doğruluğunda değil, **o gün hangi varsayımlarla ne tahmin ettiğimizin kaydında.** Tahmini geriye dönük düzeltmek, Adım 7'nin *tahmin vs ölçülen* karşılaştırmasını anlamsız kılar — düzeltilmiş bir tahmin her zaman isabetli görünür.

Bu dosyanın işi **sapmanın oranını ve sebebini** izlemek. Her kayıt dört soruya cevap verir: ne saptı, ne kadar, neden, hangi kararı etkiliyor.

## Sapma türleri

| Tür | Anlamı | Ne yapılır |
|---|---|---|
| **Kapsam** | BOTE hesabına hiç girmemiş bir alan veya bileşen sonradan eklendi | Burada kaydedilir; mertebe değişmiyorsa ilgili karar açılmaz |
| **Varsayım** | BOTE'nin seçtiği bir sayının yanlış olduğu anlaşıldı | İlgili ADR'nin dayanağı kontrol edilir ([`core.md`](../../.claude/rules/core.md) — bağlam zinciri) |
| **Ölçüm** | Adım 7'de ölçülen değer tahminden saptı | [`karar-haritasi.md`](../05-adr/karar-haritasi.md) son iki kolonu + buraya kayıt |

---

## SAP-01 — Reading payload boyutu: ~200 B → ~275 B (+%37)

| | |
|---|---|
| **Tür** | Kapsam |
| **BOTE'nin değeri** | ~200 B JSON — [`bote-model.md`](bote-model.md) §2.1 |
| **Bugünkü değer** | ~275 B — [`04-design/reading-contract.md`](../04-design/reading-contract.md) §4 |
| **Sapma** | **+%37** (×1,375) |
| **İlişkili maddeler** | **B-05** (serialization), **B-04** (Kafka partition / disk / retention), **H-11** (`assetType` payload'da) |
| **Etkilenen BOTE bölümleri** | §2.1 payload · §2.2 bant genişliği · §2.3 Kafka disk |
| **Kararı değiştiriyor mu** | **Hayır** — her iki kalem de aynı mertebede kalıyor |
| **Tarih** | 2026-11-30 |

### Sebep

BOTE §2.1 payload'ı yedi alan üzerinden hesapladı: `assetId` + `eventTime` + beş ölçüm. Kontrat iki alan daha ekledi; ikisi de Adım 2'de **bilinmiyordu**, yani bu bir hesap hatası değil kapsam farkı:

| Eklenen alan | Boyut | Adım 2'de neden yoktu |
|---|---|---|
| `eventId` | ~47 B | FR-02'nin idempotency'si Adım 2'de *kavram* olarak vardı, *alan* olarak değil. Duplicate ile sıra dışı okumayı ayırt etmenin bir kimlik alanı gerektirdiği, `hld.md` §2.3 tartışılırken ortaya çıktı. |
| `assetType` | ~28 B | Asset Type bazlı kural (FR-08, C-01) Adım 2'de biliniyordu, ama type'ın **payload'da taşınacağı** kararı Adım 6'da verildi (H-11). Alternatif (registry poll) seçilseydi bu sapma hiç doğmazdı — yani sapmanın kaynağı bir tasarım kararı, bir eksik hesap değil. |

`tenantId` eklenmedi: C-02 tek tenant olduğu için Ingest API sabit atıyor (kontrat §1). Payload'da taşınsaydı sapma **+%61** olurdu.

### Aşağı akış

BOTE'nin kendi formülleri, yeni payload ile:

```
payload 200 B → 275 B   (×1,375)

bant genişliği   4 MB/sn → ~5,5 MB/sn      (tepe 8 → ~11 MB/sn)
                 = 1 Gbit NIC'in ~%9'u
                 → B-05'in sonucu AYAKTA: "serialization bir bant genişliği kararı değil."
                   Protobuf'ın 4× tasarrufu bu boyutta da hiçbir darboğaz açmıyor.

Kafka disk       346 GB/gün → ~476 GB/gün
                 7 gün:  2,4 TB → ~3,3 TB
                 × RF3:  ~7 TB  → ~9,9 TB
                 → B-04'ün partition sayısı (48) etkilenmiyor: o karar throughput'a değil
                   consumer paralelliğine ve repartition'ın tek yönlülüğüne dayanıyordu
                   (§2.3). Sapan tek şey broker disk tahmini.
```

### Açık kalan

Broker disk planı ~7 TB üzerine kurulduysa **%37'lik bir pay eksiktir.** Bu bir altyapı planlama kalemi (Adım 7 / k8s), Slice 1 kodunu etkilemiyor: lokal ortamda retention saatler mertebesinde olacak (T0.5).

### Ölçüm notu

Yukarıdaki sayılar **türetilmiş**, ölçülmüş değil: alan boyutları kontrat §4'ün alan-alan toplamından, aşağı akış BOTE §2.2–2.3'ün formüllerinden geliyor. Gerçek ortalama payload boyutu Adım 7'de `fleetstream_ingest_bytes_total / fleetstream_ingest_requests_total` ile ölçülecek ve bu satıra üçüncü bir değer olarak eklenecek.

---

## SAP-02 — Hot path state: ~25 MB → ~26,6 MB (+%6,4)

| | |
|---|---|
| **Tür** | Kapsam |
| **BOTE'nin değeri** | ~25 MB — [`bote-model.md`](bote-model.md) §2.4 (model a) |
| **Bugünkü değer** | ~26,6 MB — [`04-design/hld.md`](../04-design/hld.md) §5.1 |
| **Sapma** | **+%6,4** |
| **İlişkili maddeler** | **B-02** (kural state), **H-06** (iki state türü tek yerde), **H-13** (duplicate ayrımı), **ADR-0003** (state'in şekil analizi) |
| **Etkilenen BOTE bölümleri** | §2.4 state boyutu · §2.6 CPU (etkilenmiyor) |
| **Kararı değiştiriyor mu** | **Hayır** |
| **Tarih** | 2026-11-30 |

### Sebep

H-13, duplicate okumayı sıra dışı okumadan ayırabilmek için Asset başına son `eventId`'nin hatırlanmasını gerektiriyor:

```
100.000 asset × 16 B (UUID)  ≈  1,6 MB
```

BOTE §2.4'ün son-durum kalemi Asset başına 100 B varsaymıştı ve o 100 B'ın alan listesi `last_event_time`, `last_ingest_time`, lat, lon, speed, temp, humidity idi — `last_event_id` orada yok. Yani yine bir hesap hatası değil, Adım 2'de var olmayan bir alan.

### Neden ADR-0003'ü açmıyor

ADR-0003'ün kararı state'in **mertebesine** değil **şekline** dayanıyordu: ölçek kaldıraçlarının hepsi birden çekildiğinde 46× (1,2 GB — hâlâ bellekte), kural şekli değiştiğinde 115× (bellekten çıkıyor). +%6,4 birinci kategorinin içinde ve mertebeyi değiştirmiyor.

### Ölçüm notu

**Türetilmiş** sayı. Gerçek state boyutu Adım 7'de `flink_state_size` ve `fleetstream_rule_state_bytes` ile ölçülecek (H-06 satırı) ve bu kayda üçüncü bir değer olarak eklenecek.

---

## SAP-03 — Kural state entry'si: 16 B → 54 B (×3,4)

| | |
|---|---|
| **Tür** | Varsayım |
| **BOTE'nin değeri** | kural başına **16 B** → `100K × 7 × 16 B ≈ 11,2 MB` — [`bote-model.md`](bote-model.md) §2.4 (model b) |
| **Bugünkü değer** | entry başına **54 B** → worst case `100K × 7 × 54 B ≈ 37,8 MB` |
| **Sapma** | **×3,375** (+%238) — kural state kaleminde; toplam hot path state'te ×2,1 |
| **İlişkili maddeler** | **B-02** (kural state), **H-06** (iki state türü tek yerde), **ADR-0003** (state'in şekil analizi) |
| **Etkilenen BOTE bölümleri** | §2.4 state boyutu |
| **Kararı değiştiriyor mu** | **Hayır** — mertebe korunuyor, state hâlâ bellekte |
| **Tarih** | 2026-12-04 (T1.3.6) |

### Nasıl ölçüldü

Tahmin değil **ölçüm**: streak entry'si, state'in gerçekten kullandığı serializer'la serialize edilip baytı sayıldı (`AssetStateProcessor.measureEntryBytes()`, testi `AssetStateProcessorTest.streakEntryBoyutu_olculdu`). Ölçülen şey **serialized veri baytı** — backend'in (heap / RocksDB) kayıt başına ek yükü değil; BOTE'nin 16 B'ı da aynı eksende bir sayıydı, karşılaştırma bu yüzden anlamlı.

| Parça | Bayt | Ne |
|---|---|---|
| Anahtar | **37 B** | Kural id'si `String` olarak (36 karakter UUID + uzunluk baytı) |
| Değer | **17 B** | `RuleState` — `PojoSerializer` (Kryo değil): `Instant` (8 + 4 B) + null bayrakları + `boolean` |
| **Entry** | **54 B** | |

### Sebep

BOTE'nin 16 B'ı **veriyi** saydı: bir zaman damgası + bir bayrak. Ölçülen 54 B'ın **%69'u anahtar** — kural state'i `MapState<ruleId, RuleState>` olarak tutulduğu için her entry kendi anahtarını da taşıyor. Yani sapmanın kaynağı kural mantığı değil, state'in şekli: *"kural başına bir streak"* cümlesi Adım 2'de bir veri boyutu olarak okunmuştu, implementasyonda bir **map entry'si** oldu.

İki yönlü bir not: aynı entry'nin değeri (17 B) BOTE'nin 16 B tahminine **neredeyse birebir** oturuyor. Yanlış çıkan şey varsayımın kendisi değil, kapsamı.

### Aşağı akış

```
kural state      11,2 MB → 37,8 MB   (worst case, ×3,375)
toplam state     26,6 MB → 53,2 MB   (SAP-02'nin 26,6 MB'ı üzerinden; ×2,1)
                 → ADR-0003 AÇILMIYOR: kararı state'in mertebesine değil şekline
                   dayanıyordu (46× = 1,2 GB hâlâ bellekte; 115× şekil değişikliği
                   bellekten çıkarıyor). ×2,1 birinci kategorinin içinde.
                 → B-02'nin kural modeli (eşik + sürekli süre) etkilenmiyor.
```

**37,8 MB bir worst case'dir, beklenen değer değil:** IDLE state yazılmıyor, siliniyor (T1.3.6 kararı) — yani entry yalnızca streak'i *canlı* olan (asset, kural) çifti için var. 37,8 MB'a ancak 100.000 Asset'in tamamı yedi kuralın tamamında aynı anda streak içindeyken ulaşılır. Beklenen değer Adım 7'de `fleetstream_rule_state_bytes` ile ölçülecek ve bu kayda üçüncü bir değer olarak eklenecek.

### Küçültülebilir ama küçültülmedi

Anahtarı 16 bayt ikili UUID olarak tutmak entry'yi 54 B → ~21 B'a indirirdi (−%61). Yapılmadı: 37,8 MB worst case hiçbir sınıra yakın değil ve okunabilirliği bedelsiz kaybetmek gerekmiyor. Sayı bir sınırı zorlarsa (Adım 7 ölçümü) bu satır tekrar açılır.
