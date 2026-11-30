# ADR-0005: İstek karşılayan servisler .NET 10 üzerinde çalışacak

| | |
|---|---|
| **Durum** | **Kabul** |
| **Tarih** | 2026-11-30 |
| **İlgili** | ADR-0003, `02-requirements/nfr-slo.md` A-01/A-02, `03-capacity/bote-model.md` §2.8/§3, `06-c4/c4-model.md` §4.2, `.claude/rules/code.md` (dizin düzeni) |

## Bağlam

Dikey kesitte istek karşılayan üç servis var: telemetriyi kabul eden uç (A-01 %99,9, tepede ~40.000 istek/sn), operatörün tek yüzeyi (A-02 %99,5, insan hızında) ve uyarı hattının ayakta olduğunu sürekli kanıtlayan sahte üretici. Üçü de stateless; durum taşıyan tek bileşenin runtime'ı başka bir kararla (akış motoru kararı) belirlendi.

Gerilim "kaç dil" sorusunda değil: akış motoru kararı sistemi zaten iki dilli yaptı ve bunu kabul edilen bir bedel olarak yazdı. Soru şu: **ikinci dil hangisi olacak — yoksa akış motorunun dili her şeyi yutup sistemi tek dile mi indirecek?**

İkinci gerilim kararın türünde. Bu seçimin arkasında bir sayı yok; olmadığını gizlemek, projenin *"her sayının kaynağı yazılır"* kuralını tersinden ihlal etmek olurdu. Sayı uydurmak kadar, olmayan bir sayıyı varmış gibi anlatmak da savunulamaz.

## Hesap dayanağı

**Hesap gerektirmiyor; gerekçe ekibin ürettiği ve sürdürdüğü dil.**

Sayıların bu kararı neden belirlemediği:

> Tepe ingest yükü ~40.000 istek/sn (`bote-model.md` §2.8, B-06), bunu karşılayan tahmini kaynak 9 pod + N+1 headroom (`bote-model.md` §3, B-08), payload JSON (B-05). İşin şekli: doğrula, `ingest_time` damgala, log'a yaz, ack dön — yani **CPU'ya değil ağ ve broker ack'ine bağlı bir iş** (`hld.md` §1).

Masadaki hiçbir platform bu yükte mertebe farkı üretmiyor ve 9 pod rakamı platforma değil istek başına yapılan işe dayanıyor. Kararı belirleyen bir sayı olmadığı için **bu bir hesap kararı değil, süreklilik kararıdır.**

## Değerlendirilen alternatifler

| Alternatif | Artı | Eksi | Neden seçilmedi |
|---|---|---|---|
| ① **Hiçbir şey yapma** — platformu hipotez olarak bırak, kesidi öyle yaz | ADR yazma maliyeti yok | Kesit kodu yazıldığı an hipotez fiilen karar gibi davranır; `docs/README.md` çalışma kuralı 1 ve `core.md` kural 2 tam bunu yasaklıyor | Kodu yazılmış bir hipotez, yazılmamış bir karardır |
| ② **Tek dil: her şey akış motorunun dilinde (JVM)** | **Masadaki tek gerçek sadeleştirme:** tek toolchain, tek CI hattı, tek paketleme; Reading kontratı tek dilde temsil edilir. ADR-0003'ün *"CI'da ikinci bir dil"* bedelini **sıfırlar** | Ekibin üretim dili değil; üç servis öğrenme eğrisinde yazılır ve o eğride sürdürülür | Tek gerekçesi ekip dili olan bir ret — ②'nin teknik üstünlüğü bu ADR'de **kabul ediliyor** |
| ③ Go / Node / Python | Hafif runtime, hızlı başlangıç | ②'nin sadeleştirmesini vermez (üçüncü dil), ekip dili de değil | İki dezavantajı birden taşıyor: ne tek dil, ne ekip dili |
| ④ **.NET 10** *(seçilen)* | Ekibin ürettiği ve sürdürdüğü dil; servisin doğru yazılma ve ayakta tutulma olasılığı burada en yüksek. ADR-0003 JVM sınırını *operasyonel* ilan etmişti (*"JVM sınırı operasyoneldir, kod içinde değil"*) — bu karar o cümleyi geçerli tutar | Sistem kalıcı olarak iki dilli; ②'nin sunduğu sadeleştirme kalıcı olarak kaybedilir | — |

## Karar

**İstek karşılayan üç servis (Ingest API, Operator API, canary) .NET 10 üzerinde yazılacak; kural değerlendirme job'u JVM tarafında kalacak (ADR-0003).** Gerekçe tek ve sayıya dayanmıyor: ekibin ürettiği ve sürdürdüğü dil budur, dolayısıyla bu platformda yazılan servisin doğru yazılma ve ayakta tutulma olasılığı en yüksektir. Bu ADR, ②'nin teknik olarak daha sade olduğunu **kabul eder** ve yine de ④'ü seçer.

## Sonuçlar

- **Kazandığımız:** Üç servisin yazım ve bakım hızı. Akış motorunun JVM sınırı kod içine sızmıyor, operasyonel sınır olarak kalıyor — ADR-0003'ün ④ gerekçesi ayakta kalır.
- **Kabul ettiğimiz bedel / teknik borç:**
  - **Tek dilli olma opsiyonu kalıcı olarak kapandı.** ADR-0003'ün *"CI'da ikinci bir dil"* bedeli artık tek bir kararın sonucu değil: ② seçilseydi o bedel sıfırlanabilirdi, bu ADR onu kalıcı hâle getiriyor. Bedel bir kez ödeniyor, ama iki karardan ötürü ödeniyor.
  - **Reading kontratı iki dilde tekrarlanıyor.** Aynı şema hem .NET hem JVM tarafında temsil edilecek; tek kaynaktan türetilmesi Adım 6'nın çerçeve işine bırakıldı. Bu tekrar ②'de hiç doğmayacak bir maliyettir.
  - **Gerekçenin zayıflığı yazılıdır.** `.claude/rules/docs.md` *"reddedilen alternatifler sayıyla gerekçelendirilir; 'daha basit' tek başına gerekçe değildir"* diyor. Burada tersi oldu: **seçilen alternatifin gerekçesi sayısız, reddedilen ②'nin üstünlüğü ise somut.** Bu ADR o asimetriyi gizlemiyor, kaydediyor — ekip değişirse karar yeniden açılabilsin.
- **Etkilenen bileşenler:** Ingest API, Operator API, canary, `.claude/rules/code.md` dizin düzeni, CI hattı (iki toolchain), `.claude/stack.md`, `project-summary.md` teknoloji tablosu.

## Geri dönüş maliyeti

| | |
|---|---|
| **Maliyet** | **Yüksek** (>1 ay) — üç servisin yeniden yazımı. Veri göçü gerekmez (servisler stateless), ama kod göçü tamdır. ADR-0003'ün saf fonksiyon kısıtı buraya yardım etmiyor: o kısıt kural mantığını korur, HTTP katmanını korumaz. |
| **Erken uyarı sinyali** | ① Tepe yükte ingest pod CPU'su B-08'in headroom'unu (%50) yiyorsa; ② ingest tarafının L-01 bütçesinden aldığı pay beklenenden büyükse. Metrikler: **`fleetstream_ingest_duration_seconds`** (histogram — süre dağılımı) ve SLI-02'nin `fleetstream_ingest_requests_total{outcome}` sayacı (oran). *(2026-11-30: ikinci metriğin adı "istek süresi histogramı" olarak yazılmıştı; `code.md` adlandırma kuralı gereği ad verildi — karar değişmedi.)* |

### Sinyalin ölçülebilir ama atfedilemez olması

İki sinyal de **ölçülebilir**: SLI-02 enstrümantasyonuyla Slice 1 içinde görünür hâle gelir, anlamlı değerleri Adım 7'de okunur. Ama bu kararın yanlışlığına **atfedilemez** — yüksek pod CPU'sunun platformdan mı yoksa kötü yazılmış bir handler'dan mı geldiğini ayırt etmiyor. Yani bu ADR'nin sinyali, ADR-0003'ün beş sinyalinden zayıftır.

*Kabul* durumunun şartı (`docs.md`: *"erken uyarı sinyali seçilen dikey kesit içinde gözlemlenebilir olmalı"*) yine de sağlanıyor: sinyal gözlemlenebilir. Eksik olan **atfedilebilirlik** ve bu, platform kararlarının doğasında olan bir sınır — gizlenmemesi için buraya yazıldı.
