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
