# Teknoloji ve Araç Haritası

Bu dosya **karar vermez, haritayı gösterir.** Üç kaynağı birbirine karıştırmamak için:

| Ne arıyorsun | Kaynak |
|---|---|
| Hipotez listesi (henüz karar değil) | [`docs/01-project-info/project-summary.md`](../docs/01-project-info/project-summary.md) — Teknolojiler tablosu |
| Kararın kendisi ve gerekçesi | [`docs/05-adr/`](../docs/05-adr/) — ilgili ADR |
| Dayanak → ölçüm zinciri | [`docs/05-adr/karar-haritasi.md`](../docs/05-adr/karar-haritasi.md) |

Bir teknoloji hakkında konuşurken **durumu** mutlaka belirtilir: *hipotez*, *Öneri*, *Kabul*, *bilinçli TBD*.

## Karar durumu özeti

| Alan | Seçim | Durum |
|---|---|---|
| Event Streaming | Apache Kafka | **Kabul** — ADR-0004 |
| Stream Processing | Apache Flink | **Kabul** — ADR-0003 |
| Time-Series Storage | PostgreSQL + TimescaleDB | **Öneri** — ADR-0002 (Faz 2) |
| Analytics Database | — | **Bilinçli TBD** — B-10 |
| Backend (istek karşılayan servisler) | .NET 10 | **Kabul** — ADR-0005 |
| Relational DB · Cache | PostgreSQL · Redis | *hipotez* — bilinçli olarak ADR yazılmıyor (B-09; `hld.md` §8) |
| Frontend · Orchestration | Angular 22 · Kubernetes | *hipotez* |

> Bu tablo bir kısaltmadır. Çelişki halinde `project-summary.md` ve ADR'ler geçerlidir.

**Dil notu:** ADR-0003 ile sistem tek dilli değil — backend .NET, kural değerlendirme job'u JVM tarafında. Dil/arayüz seçimi Adım 6'ya bırakılmıştı; **2026-11-30'da kapandı: Java + Flink DataStream API.** Bu seçim bir ADR'ye bağlanmıyor, çünkü ADR-0003 onu açıkça kendi dışında bıraktı: *"job'un hangi dilde/arayüzde yazılacağı … geri dönüşü ucuz ve seçimi Adım 6'nın implementasyon detayı."*

Elenenler: **PyFlink** — üçüncü bir dil getirir. **Flink SQL** — H-04'ün key başına *processing-time* timer'ını ifade edemez. **.NET** — Flink'in .NET API'si yok; topluluk portu ADR-0003 ③'ün gerekçesiyle elendi (*"sistemin doğruluk mekanizmasını yeniden-yazıma bağlamak"*).

## Araçlar

| Amaç | Araç | Nerede |
|---|---|---|
| BOTE kapasite hesabı | Python script | [`docs/03-capacity/bote.py`](../docs/03-capacity/bote.py) — sayı değişince script çalıştırılır, sonuç elle düzeltilmez |
| Diyagram | Mermaid (doküman içi) | [`docs/06-c4/c4-model.md`](../docs/06-c4/c4-model.md) |
| Versiyon kontrolü | git, `master` dalı | — |
| Lokal log/metrik/debug | `deploy/local/RUNBOOK.md` | ortam ayakta ne nerede, uçtan uca akış, breakpoint ayarları |

## Build / test / run

Dizin düzeni [`.claude/rules/code.md`](rules/code.md) içindedir; o dosya komut tekrarlamaz, buraya atıf verir.

| Ne | Komut | Nerede |
|---|---|---|
| .NET build | `dotnet build` | `src/` (tek solution) |
| .NET test | `dotnet test` | `src/` |
| JVM build + JAR | `mvn package` | `src/stream-jobs/` |
| JVM test | `mvn test` | `src/stream-jobs/` |
| Lokal altyapıyı kaldır | `docker compose up -d --build` | `deploy/local/` |
| Lokal altyapıyı indir | `docker compose down` *(şema değiştiyse `down -v`)* | `deploy/local/` |
| Topic listesi | `docker compose logs kafka-init` | `deploy/local/` |

JVM tarafında build aracı **Maven**: Flink'in resmi archetype'ları ve shade plugin örnekleri Maven üzerinden veriliyor.

**Lokal zincir — 2026-12-03'te bu makinede ölçüldü (T1.3.0):** .NET SDK `11.0.100` · JDK `17.0.17` (Temurin) · Maven `3.10.2` · Docker Engine `29.6.2`. JDK 17, `FLINK_VERSION=2.3.0-java17` imajının LTS'i; Flink 2.x'in desteklediği sürümün dışına çıkılmaz.

> **Maven'ın platform encoding'i bu makinede `Cp1254`** (locale `tr_TR`). Kaynak dosyalar UTF-8 olduğu için `pom.xml`'de `project.build.sourceEncoding=UTF-8` **yazılmak zorunda** (T1.3.4) — yazılmazsa derleme makineye göre farklı davranır ve hata, Türkçe karakter taşıyan bir string veya test adında ortaya çıkar. Aynı sebeple `maven.compiler.release=17` açıkça verilir.

> **Sürümler [`deploy/local/.env`](../deploy/local/.env) içinde tutulur**, bu dosyada değil — doğrulanmamış sürüm numarası buraya girmez, adres girer. O liste 2026-12-01'de **teyit edildi** (dokuz servis o tag'lerle ayakta kalktı). Lokal profilin üretimden sapmaları: [`deploy/local/README.md`](../deploy/local/README.md).
