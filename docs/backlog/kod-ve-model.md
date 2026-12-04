# Backlog · Kod yapısı, test altyapısı ve model

### BL-17 · `AlertSink`'in yalnızca test için bir constructor'ı var *(borç #7)*

**Ne:** Bağlantıyı dışarıdan alan bir constructor, sırf `AlertSinkTest` lokal PG'ye bağlanabilsin diye duruyor. Başka ucuz yol yoktu: env'i surefire'a yazmak kimlik bilgisini repoda **ikinci kez** kopyalardı.
**Nereden:** T1.3.7.
**Karar:** benim · **Kapanış:** `T4.2` — Testcontainers'a geçilince constructor gerekçesini kaybeder, ya kalkar ya `@VisibleForTesting` olarak kalır.

### BL-18 · DDD / vertical slice + CQRS refactor'u *(açık konu)* — **karar bekliyor**

**Ne:** Slice 1 kodu bilinçli olarak sade yazıldı: Minimal API, akış tek dosyada, domain katmanı/handler/CQRS ayrımı/repository soyutlaması **yok**. Gerekçe ihtiyaç yokluğu — bir soyutlama bugün okunacak kodu azaltmıyor, artırıyor.
**Nasıl karara bağlanacak:** kodun gerçek büyüklüğüne, kaç yerde tekrar olduğuna ve değişikliklerin hangi dosyaları birlikte etkilediğine bakılarak. Şimdi yapılmaması da bir karardır.
**Nereden:** [`code.md`](../../.claude/rules/code.md) — "Kod yapısı".
**Karar:** **senin** · **Kapanış:** kesit kapanışının gündem maddesi.

### BL-19 · `code.md` "üç modül" diyor, bugün iki modül var *(açık konu)*

**Ne:** `rules-core` + `hot-path` var, `late-path` yok. Gerekçe parent `pom.xml`'de yazılı.
**Karar:** benim · **Kapanış:** `T1.3.9` — `late-path` doğduğunda kendiliğinden kapanır.

### BL-20 · `duration_seconds` üç iş yapıyor *(açık konu)* — **karar bekliyor**

**Ne:** Aynı kolon üç ayrı anlamı taşıyor: (1) kuralın ihlal süresi, (2) H-01'in komşuluk toleransı (`AlertSink`'in EXTEND sorgusu `make_interval(secs => r.duration_seconds)` ile okuyor), (3) presence kuralında stale eşiği.
**Risk:** Üçünden biri değişmek istediğinde diğer ikisi de değişir; bugün bunu engelleyen tek şey üç anlamın aynı sayıya denk gelmesi.
**Nereden:** T1.3.2 (presence) + T1.3.7 (tolerans).
**Karar:** **senin** · **Kapanış:** ayrılması gerekirse HLD §5.2 + şema revizyonu + H-01 satırı aynı değişiklikte.
