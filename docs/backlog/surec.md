# Backlog · Süreç ve doküman boşlukları

### BL-21 · Kodlama tarafının skill/agent/hook düzeni konuşulmadı *(açık konu)* — **karar bekliyor**

**Ne:** Doküman tarafının kuralları yazılı (`core.md`, `docs.md`, `workflow.md`) ve [`guard.js`](../../.claude/hooks/guard.js) ile teknik olarak zorlanıyor; kodlama tarafında karşılığı yok.

**Bilinen iki açık:**
- Hook, versiyon kontrolü komutlarını **komut satırında** yakalıyor; aynı kelimeler bir dokümanın **metninde** geçtiğinde de yakalıyor. Bu madde yazılırken tam olarak bu oldu: metin Bash heredoc'u içinde geçtiği için yazma reddedildi, dosya Write ile yazılmak zorunda kaldı. Yanlış pozitif, pahalı değil ama kuralın ne kadar kaba olduğunu gösteriyor.
- *Kabul* durumundaki ADR'lere yazma Edit üzerinden engelleniyor, kabuk üzerinden akış yönlendirmesiyle engellenmiyor. Kural metinde ("etrafından dolaşmak yasaktır") duruyor, derleyicide durmuyor.

**Ayrıca konuşulacak:** test/build hook'u (ör. kod değişince `mvn test` zorunluluğu).
**Karar:** **senin** · **Kapanış:** ayrı bir oturum.

### BL-22 · `assumptions.md` hiç yazılmadı *(açık konu)* — **karar bekliyor**

**Ne:** [`docs/README.md`](../README.md) çalışma kuralı 3, *varsayım* türündeki sayıların kaynağı olarak `03-capacity/assumptions.md`'yi gösteriyor; o dosya yok. Varsayımlar bugün `bote-model.md` ve `bote-sapmalar.md` içinde dağınık duruyor.
**Bağlantılı:** B-10 (Analytics Database) **bilinçli `TBD`** — FR-19 netleşene kadar kapanmayacak, tahminle ADR yazılmayacak (`core.md` kural 5). Bu madde o kararı değiştirmiyor, yalnızca varsayımların nerede yaşadığını soruyor.
**Karar:** **senin** · **Kapanış:** ya dosya yazılır ya `docs/README.md`'deki atıf düzeltilir. Üçüncü seçenek yok — bugünkü hâli kaynaksız atıf.

## Numara borcu

`T1.6`, `T2.1`, `T2.2`, `T3.4`, `T4.2` numaralarına kod ve dokümanlarda 11 yerde atıf vardı, tarifleri hiçbir yerde yazılı değildi — kaydedilmemiş bir konuşmadan kalmışlardı. Tarifleri [`README.md`](README.md) "Numaralı işler" tablosunda yazıldı (2026-12-04), atıflar değiştirilmedi.

`T1.2`, `T1.4`, `T1.5`, `T3.1–T3.3`, `T4.1` hiçbir yerde geçmiyor ve **doldurulmayacak**.
