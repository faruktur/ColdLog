# Kod Kuralları

**Durum:** Slice 1 (Adım 6) başladı — dizin düzeni aşağıda. CI akışı kesit kapanışında eklenecek. Build/test komutları [`.claude/stack.md`](../stack.md) içinde tutulur, burada tekrarlanmaz.

## Ne zaman kod yazılır

Bir dikey kesidin kodu; o kesidin HLD'si ([`docs/04-design/hld.md`](../../docs/04-design/hld.md)), ilgili ADR'leri ve C4 component seviyesi ([`docs/06-c4/c4-model.md`](../../docs/06-c4/c4-model.md)) yazılmadan başlamaz.

**İlk dikey kesit:** telemetri ingest → stream processing → asset state → kural tabanlı uyarı.

## Dizin düzeni

```
src/
  ingest-api/      .NET 10 · FR-01..05, B-07
  ingest-api.tests/  .NET 10 · validator davranış testleri
  operator-api/    .NET 10 · FR-08, FR-09, FR-14, FR-16, FR-17
  canary/          .NET 10 · C4-05 / H-10
  stream-jobs/     JVM · tek Maven projesi, üç modül (ADR-0003)
    rules-core/      saf fonksiyon: (state, reading) → violation?
    hot-path/        FR-06, FR-07, FR-10..FR-13, FR-15 · H-01, H-03, H-04, H-06
    late-path/       H-09 · Slice 1: kaydet + say
deploy/
  local/           docker-compose + Prometheus/Grafana config
  k8s/             dikey kesit kapandıktan sonra
```

Üç satır pazarlık konusu değil:

- **`rules-core` Flink'e bağımlı olamaz.** ADR-0003'ün çıkış maliyetini *Orta*'da tutan tek kısıt bu (*"kural mantığı akış motorundan habersiz saf bir fonksiyon"*) ve ADR onu bir kod review kuralı olarak bırakmıştı; modül sınırı aynı işi derleyiciye yaptırır. `rules-core/pom.xml`'e Flink bağımlılığı girmesi bu kuralın ihlalidir.
- **İki job tek Maven projesi, iki JAR.** H-09 ayrı *deployment* ister, ayrı *build* istemez.
- **`deploy/k8s/` sırası gelince doğar.** Lokal compose önce, k8s dikey kesit kapandıktan sonra — bu, *"kesit deployment manifest'i ile kapanır"* kuralından bilinçli bir sapmadır ve kesit kapanışında not düşülür.

## Kod yapısı — şimdilik sade, kesit kapanışında değerlendirilecek

Slice 1 kodu bilinçli olarak **sade** yazılıyor: Minimal API, endpoint'in akışı tek dosyada; domain katmanı, handler, command/query ayrımı, repository soyutlaması **yok**. Sebep ihtiyaç yokluğu — T1.1'de tek endpoint, tek validator, tek producer var ve bir soyutlama bugün okunacak kodu azaltmıyor, artırıyor.

**Karar: tüm dikey kesit bittikten sonra kod, DDD prensiplerine göre vertical slice + CQRS olarak refactor edilmek üzere değerlendirilecek.** Bu bir plan değil, kesit kapanışının **gündem maddesi**: o an kodun gerçek büyüklüğüne, kaç yerde tekrar olduğuna ve değişikliklerin hangi dosyaları birlikte etkilediğine bakılarak karar verilir. Şimdi yapılmaması da bir karardır — gerekçesiz soyutlama, bu projede gerekçesiz sayı kadar pahalıdır (`core.md` — kural 1 ve 10'un aynı mantığı).

Kodda bu kararın izi, akışın yazıldığı dosyada tek satır `shortcut:` olarak durur.

## Dikey kesit neyi birlikte içerir

Kod tek başına "biten iş" değildir. Bir kesit şunlarla birlikte kapanır: observability (metrik + log + trace), test, CI, deployment manifest'i. Biri eksikse kesit açık sayılır.

## Observability — kodun ADR'ye bağlandığı nokta

- `karar-haritasi.md`'de **Metrik** kolonunda adı yazan her metrik, kodda **o adla** yayınlanır. Metrik adı serbest seçim değil, dokümanda verilmiş bir sözdür; değişecekse önce doküman değişir.
- SLI-04 enstrümantasyonu ve canary, load test aracından **önce** gelir (H-10).
- Bir metriğin adı veya anlamı değişiyorsa `karar-haritasi.md` aynı değişiklikte güncellenir.

## Hot path disiplini

HLD'nin hot path için koyduğu sınırlar koda aynen geçer: hot path'in Kafka dışı veri bağımlılığı yoktur (H-06); Redis best-effort read projection'dır ve hot path'te değildir (H-07); reorder buffer yoktur (H-03); hot path ve late path ayrı deployment'tır (H-09). Bu sınırlardan birini esnetmek gerekiyorsa kod yazılmaz — önce HLD ve ilgili ADR revize edilir.

## Kısayol kaydı

Bilinen bir sınırla yazılan çözüm yanına tek satır bırakır:

```
shortcut: <sınır ne>, <ne zaman yükseltilecek>
```

Kesit kapanırken kalan kısayollar taranır; mimari etkisi olanlar dokümana (ADR veya HLD notu) taşınır, kalanı kodda kalır.

## Test

Yeni mantık (branch, loop, parser, zaman/state hesabı, güvenlik) testsiz kapanmaz; trivial değişiklik test istemez. Zaman ve state mantığı (event-time, stale timer, dedup aralığı) için test **davranışa** bakar, implementasyon detayına değil.

## Commit

Commit'i agent atmaz ([`core.md`](core.md) — kural 11); aşağıdakiler kullanıcının attığı commit'in kurallarıdır ve agent yalnızca mesaj taslağı önerir.

- commit mesajı türkçe yazılır
- Commit mesajı ne yapıldığını ve hangi dokümana/ADR'ye dayandığını söyler.
- Doküman ve onu uygulayan kod mümkünse aynı commit'te gider; ayrıysa commit mesajı diğerine atıf verir.
- Üretilmiş dosya commit edilmez. Sır içeren dosya (`.env`, credential) hiçbir koşulda commit edilmez.
- Commit mesajı task numarası ile başlar: `TASK-1234`
- 