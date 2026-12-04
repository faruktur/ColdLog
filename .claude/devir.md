# Devir Notu

Oturumlar arası tek hatırlatıcı. **Her oturum sonunda üzerine yazılır, geçmiş tutulmaz.**

| Burada durur | Burada durmaz → yeri |
|---|---|
Nerede kaldık, neyin commit'i bekliyor | Kapanmış task'ların listesi → git geçmişi + dokümanların revizyon satırları |
Sıradaki task ve hazır girdisi | Teknik borç, açık konu, ertelenmiş iş → [`docs/backlog/`](../docs/backlog/README.md) |
Bugün ayakta olan ortam | Kesit sonrası gündem maddeleri → `docs/backlog/` |
Bekleyen açık onay | Kalıcı kural → `.claude/rules/` |

Bir oturumdan uzun yaşayan hiçbir şey bu dosyada durmaz. Bu dosya üç ekrandan uzunsa bir şey yanlış yere yazılmıştır.

---

**Tarih:** 2026-12-04

**Nerede kaldık:** Adım 6 / Slice 1 — **T1.3.0 … T1.3.7 bitti.** Sırada **T1.3.8** (stale timer + lag bastırma). Açık onay yok, yarım bırakılmış iş yok.

**Versiyon kontrolünü bekleyen iki iş var** (`core.md` kural 11 — komutu kullanıcı çalıştırır): (1) **T1.3.7 kodu** — `src/stream-jobs/`, `compose.yaml`, `01-schema.sql` + dört doküman; (2) **backlog temizliği** — `docs/backlog/` (5 yeni dosya), bu dosya, `rules/docs.md`, `docs/README.md`, `CLAUDE.md`. T1.3.6 ve öncesi alındı.

**Bu oturumda ayrıca:** devir notu 20 maddeye ulaşıp context'i şişirmeye başlayınca borçlar ve açık konular [`docs/backlog/`](../docs/backlog/README.md)'a taşındı (22 madde, dört konu dosyası); tarifi olmayan beş task numarası (`T1.6`, `T2.1`, `T2.2`, `T3.4`, `T4.2`) orada tanımlandı — 11 atıfa dokunulmadı. Kapananlar tablosu kaldırıldı; "bir oturumdan uzun yaşayan şey devir notunda durmaz" kuralı [`rules/docs.md`](rules/docs.md)'ye yazıldı.

## Ayakta olanlar

- **Lokal ortam** — 8 servis ayakta, `down -v` sonrası sıfırdan kalktı, **şema v2** yüklü (presence + `rule_presence_shape`), seed'de 3 presence + 1 sıcaklık kuralı. Flink'in Prometheus reporter'ı compose'da açık (`:9249`). ⚠️ TaskManager, `PG_*` env değişkenleri eklenmeden önce başlatıldı — job submit edilmeden önce yeniden yaratılmalı (BL-07).
- **Ingest API (T1.1)** — değişmedi; Prometheus'ta `fleetstream` hedefi DOWN (host'ta çalışıyor, `T1.6`'da kapanır).
- **stream-jobs** — `mvn test` **50/50** (18 rules-core + 32 hot-path), `mvn package` hot-path shaded JAR'ı üretiyor (Main-Class doğru, flink-dist sızmıyor, PG sürücüsü içinde). `AlertSinkTest` lokal PostgreSQL'e bağlanıp koşuyor (bilgileri `deploy/local/.env`'den okur, PG yoksa `assumeTrue` ile atlanır — CI'da zorunlu hâle gelmesi `T4.2`). Testler kendi satırlarını siliyor; koşu sonrası `alert` tablosu boş.

## Sıradaki adım — T1.3.8 → T1.3.10

| Task | İş |
|---|---|
| T1.3.8 | Stale timer + H-04 lag bastırma (C4-08'in `now − ingest_time` proxy'si) · `stale_assets`, `stale_suppressed_total` |
| T1.3.9 | `late-path` modülü: tüket, kaydet + say · `latedata_lag_seconds` |
| T1.3.10 | Compose'a JAR mount + **checkpoint dizini** + uçtan uca doğrulama |

**Kesit kapanış ölçütü (değişmedi):** 8 °C üstünde 2 dk süren bir `ReeferContainer` akışı PG'de tek `alert` satırı üretir; aynı akış tekrar oynatıldığında ikinci satır **üretmez**; sıcaklık 2 dk eşiğin altına dönünce satır `Resolved` olur; akış kesilince stale Alert'i düşer.

**T1.3.8'e başlarken okunacaklar:** [`hld.md`](../docs/04-design/hld.md) §5.2 (timer, yanlış stale fırtınası, presence kuralının Alert'e dönüşü), [`c4-model.md`](../docs/06-c4/c4-model.md) **§7.3 (C4-08 — lag bastırma proxy'si `now − ingest_time`)**, H-04 satırı, [`code.md`](rules/code.md) (hot path disiplini — H-06).

**T1.3.8'in hazır girdisi:** `AssetStateProcessor` artık `KeyedBroadcastProcessFunction`, yani timer servisi ve broadcast kurallar elinde; presence kuralları (seed'de üç tane, eşik 300 sn) broadcast state'te zaten akıyor. Timer'ın üreteceği Violation `Signal`'a dönüşüp aynı `AlertSink`'ten geçecek — sink presence kuralı için ayrı bir yol istemiyor (tek noktalık `period` + EXCLUDE dedup, `01-schema.sql`'in presence bloğu). Eksik olan tek şey `last_ingest_time`'ın state'te tutulması ve bastırma eşiği (`T3.4`'ün ölçümü).

## Backlog

22 madde, dördü dosyaya ayrılmış: [`docs/backlog/`](../docs/backlog/README.md). **Karar bekleyen 6 madde var**, en acili **BL-11 — Alert sink'in paralelliği** (T1.3.10'da gerekecek).
