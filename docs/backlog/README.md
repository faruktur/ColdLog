# Backlog

Devir notundan çıkan, **bir oturumdan uzun yaşayan** maddeler burada durur. Devir notu "nerede kaldık"ı tutar; bu klasör "henüz kapatılmamış ne var"ı.

**Tarih:** 2026-12-04 · doğuş sebebi: devir notu 20 maddeye ulaşıp her oturumda context'i şişirmeye başladı.

Klasör numarasız: `01-07` zincir halkalarının (Gereksinim → … → Kod), `08-validation` Adım 7'nin. Backlog bir halka değil, hepsinin üstünde duran bir liste.

## Ne burada yaşar, ne yaşamaz

| Burada | Devir notunda |
|---|---|
Kapatılmamış teknik borç | Bu oturumda nerede kaldık |
Karara bağlanmamış konu | Sıradaki task ve girdisi |
Ertelenmiş iş ve ertelemenin gerekçesi | Bekleyen açık onay |
Numaralı işlerin tarifi | — |

Bir madde kapandığında **silinmez**: başlığına `✅` ve kapatan task yazılır (`docs.md` — revizyon kuralı). Kapanmış maddeler altı ayda bir toplu temizlenir.

## Dosyalar

| Dosya | Madde | Konu |
|---|---|---|
[`observability.md`](observability.md) | 6 · BL-01…BL-06 | Metrik, log, trace — ad doğrulaması ve bekleyen ölçümler |
[`runtime.md`](runtime.md) | 10 · BL-07…BL-16 | Flink runtime, doğrulanmamış çalışma, deployment, kapasite |
[`kod-ve-model.md`](kod-ve-model.md) | 4 · BL-17…BL-20 | Kod yapısı, test altyapısı, veri modeli |
[`surec.md`](surec.md) | 2 · BL-21…BL-22 + numara borcu | Agent/hook düzeni, doküman boşlukları |

**22 madde.** Devir notundaki 20 maddenin (9 borç + 11 açık konu) tamamı ile iki bölüm notu (observability parkı → BL-06, RUNBOOK'un çalıştırılmamış satırları → BL-09) buraya taşındı. Hiçbir madde yeniden yazılmadı, hiçbir yeni madde icat edilmedi.

Madde numaraları `BL-xx`; devir notundaki eski numarası (borç #n / açık konu) her maddenin başlığında parantez içinde duruyor, böylece eski oturum notlarından gelen atıf kaybolmuyor.

## Karar bekleyenler — kullanıcının kararı

Bu altı madde bir ölçümle kendiliğinden kapanmıyor, karar istiyor:

| Madde | Nerede | Ne zaman |
|---|---|---|
**BL-11 · Alert sink paralelliği** | [`runtime.md`](runtime.md) | **T1.3.10 veya Adım 7 — en acil olan** |
BL-20 · `duration_seconds` üç iş yapıyor | [`kod-ve-model.md`](kod-ve-model.md) | Kesit kapanışı |
BL-18 · DDD / vertical slice + CQRS refactor | [`kod-ve-model.md`](kod-ve-model.md) | Kesit kapanışının gündem maddesi |
BL-21 · Agent/hook düzeni | [`surec.md`](surec.md) | Her an |
BL-22 · `assumptions.md` yazılacak mı | [`surec.md`](surec.md) | Her an |
BL-15 · `deploy/k8s/` zamanlaması | [`runtime.md`](runtime.md) | Kesit kapandıktan sonra |

Senin kararın olan ama **ölçüm gelmeden konuşulamayacak** üç madde ayrı duruyor: BL-14 (state TTL — simülatör tasarımı), BL-16 (broker disk — SAP-01), BL-06 (observability kapsamı).

## Numaralı işler — tarifler

Aşağıdaki numaralara kod ve dokümanlarda **11 yerde atıf var ama hiçbirinin tarifi yazılmamıştı**; atıflar kaydedilmemiş bir konuşmadan kalmıştı. Tarif burada doğuyor, atıflar değişmiyor.

| Task | İş | Nerede atıf var | Durum |
|---|---|---|---|
`T0.4` | Metrik envanterinin yazılması | `docs/README.md` (07 satırı) | ✅ bitti |
`T0.5` | Lokal ortam: compose + Prometheus/Grafana config | `compose.yaml`, `metrik-envanteri.md`, `bote-sapmalar.md` | ✅ bitti |
`T1.1` | Ingest API: validator + producer + back-pressure + OTel | `code.md`, `reading-contract.md`, `Program.cs` | ✅ bitti |
`T1.3.0–T1.3.10` | Slice 1 hot path | `devir.md` | T1.3.8'de |
`T1.6` | **Ingest API'nin container ağına alınması** — host'ta çalıştığı için Prometheus'un `fleetstream` hedefi DOWN; bu task onu compose'a taşıyıp hedefi UP'a çeker | `RUNBOOK.md`, `Program.cs` | ⬜ |
`T2.1` | **Canary** (`src/canary/`, C4-05 / H-10): sürekli 8 °C üzerinde okuma üretip uçtan uca yolun canlılığını ölçer; kullanacağı kural `02-seed.sql`'de hazır. SLI-04 enstrümantasyonuyla birlikte, load test aracından **önce** gelir | `02-seed.sql` ×2 | ⬜ |
`T2.2` | **Grafana panelleri + histogram kova listeleri + reporter ad doğrulaması**: üç histogram için açık `AddView` kova listesi, Flink reporter'ın `/metrics` çıktısındaki tam metrik adlarının envantere işlenmesi, panellerin yazılması | `RUNBOOK.md`, `metrik-envanteri.md` ×4, `IngestMetrics.cs` | ⬜ |
`T3.4` | **Restore sonrası lag bastırma eşiğinin ölçülmesi** (H-04): job restart'ından sonra kaç saniye boyunca stale timer'ının bastırılacağı; sayı tahminle yazılmaz (`core.md` kural 1) | `karar-haritasi.md` (H-04), `c4-model.md` §7.3, `metrik-envanteri.md` | ⬜ |
`T4.2` | **CI akışı**: `mvn test` + `dotnet test`, `AlertSinkTest`'in Testcontainers'a bağlanıp PG'siz ortamda da zorunlu hâle gelmesi (bugün `assumeTrue` ile atlanıyor) | `devir.md` | ⬜ |

`T1.2`, `T1.4`, `T1.5`, `T3.1–T3.3`, `T4.1` hiçbir yerde geçmiyor — numaralandırma bir oturumda konuşulup yazılmamış. Boş numaralar **doldurulmayacak**: yeni iş sıradaki boş numarayı değil, konusuna göre bir `BL-xx` veya mevcut şemadaki ilk uygun numarayı alır.

## Kapanmış

- **Borç #1 · `eventTime` mikrosaniye/offset sapması** → T1.3.6'da kapandı (kontrat §1.1 + `EventTimeNanosTest`; state epoch-nanos tutuyor).
