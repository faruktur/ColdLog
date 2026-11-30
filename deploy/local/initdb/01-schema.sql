-- FleetStream — Operational DB şeması (Slice 1)
--
-- Dayanak: hld.md §3.4 (exclusion constraint), §3.5 (source_lag_sn), §4 (Alert yaşam döngüsü),
--          §6 (kural poll); functional.md FR-08/09/12/13/14/15; nfr-slo.md C-01/C-02; B-09
--
-- Bu dosya postgres image'ının /docker-entrypoint-initdb.d/ dizininden, yalnızca boş bir
-- veri dizininde ilk açılışta otomatik çalışır.
--
-- shortcut: migration aracı yok, şema tek init dosyası — ikinci bir şema sürümü
--           gerektiğinde (alan ekleme/değiştirme, veri taşıma) migration aracı eklenir

CREATE EXTENSION IF NOT EXISTS btree_gist;   -- EXCLUDE ... WITH = için gerekli

-- C-02: tek tenant. tenant_id şemada ve Kafka partition key'inde rezerve ama Slice 1'de
-- tek sabit değer; Ingest API atar (reading-contract.md §1).
-- Sabit tenant: 00000000-0000-0000-0000-000000000001

-- ============================================================ rule (FR-08, FR-09)
CREATE TABLE rule (
  id                uuid             PRIMARY KEY,
  tenant_id         uuid             NOT NULL,
  asset_type        text             NOT NULL CHECK (asset_type IN ('Truck', 'AirCargo', 'ReeferContainer')),
  measurement       text             NOT NULL CHECK (measurement IN ('temperatureC', 'humidityPct', 'speed')),
  comparison        text             NOT NULL CHECK (comparison IN ('gt', 'lt')),
  threshold         double precision NOT NULL,
  duration_seconds  integer          NOT NULL CHECK (duration_seconds > 0),
  enabled           boolean          NOT NULL DEFAULT true,
  version           bigint           NOT NULL,
  updated_at        timestamptz      NOT NULL DEFAULT now()
);

-- Kural modeli B-02 / C-01 ile sınırlı: eşik + sürekli süre. Ortalama veya pencere tabanlı
-- kural YOK (state'te ham veri saklamak 2,9 GB — bote-model.md §2.4). measurement listesi
-- bu yüzden kapalı bir CHECK: yeni bir ölçüm türü eklemek kontrat değişikliğidir.
--
-- duration_seconds aynı zamanda H-01'in komşuluk toleransıdır (hld.md §3.2): iki ihlal
-- arasındaki boşluk bu pencereden kısaysa aynı excursion sayılır. Yani bu kolon iki iş
-- yapıyor — kuralın tetikleme süresi ve Alert aralığının genişleme toleransı.
--
-- FR-09: hot path 10 sn'de bir SELECT max(version) FROM rule ile değişiklik yoklar
-- (hld.md §6) ve fleetstream_rule_version metriğini bu değerle yayınlar (H-05).
-- Kural SİLİNMEZ, enabled=false yapılır: silme max(version)'ı değiştirmediği için
-- poll'un gözünden kaçardı.
--
-- shortcut: version'ı uygulama artırıyor (max(version)+1), veritabanı zorlamıyor —
--           kural sayısı 5-10 (C-01) ve tek yazar (Operator API) olduğu için trigger kurulmadı;
--           ikinci bir yazar eklenirse sequence veya trigger gerekir

-- ============================================================ alert (FR-12..FR-15, H-01, H-02)
CREATE TABLE alert (
  id               bigserial   PRIMARY KEY,
  tenant_id        uuid        NOT NULL,
  asset_id         uuid        NOT NULL,
  rule_id          uuid        NOT NULL REFERENCES rule (id),
  period           tstzrange   NOT NULL,                      -- event-time aralığı (H-01)
  state            text        NOT NULL CHECK (state IN ('Raised', 'Acknowledged', 'Resolved')),
  created_at       timestamptz NOT NULL DEFAULT now(),         -- processing-time, SLI-01'in üst sınırı
  acknowledged_at  timestamptz,                               -- H-02: MTTA = acknowledged_at - created_at
  source_lag_sn    integer     NOT NULL,                      -- hld.md §3.5: ingest_time - event_time (sn)
  EXCLUDE USING gist (
    tenant_id WITH =, asset_id WITH =, rule_id WITH =, period WITH &&
  )
);

-- period NEDEN bir aralık: FR-12 (dedup) ile FR-13 (geriye dönük Alert) çatışmasının çözümü
-- event-time ekseninde bir aralık tutmaktan geçiyor (hld.md §3.1-3.2). Dedup sorusu
-- "açık kayıt var mı" değil, "bu ihlalin zamanı mevcut bir aralığın içine düşüyor mu".
--
-- EXCLUDE ... WITH && : çakışan iki Alert aralığının var olması veritabanı seviyesinde
-- imkânsız. Bu, projedeki idempotency'nin TEK gerçek mekanizması — ADR-0003 bunu açıkça
-- yazıyor: "H-01 framework alınsa da alınmasa da zorunludur", çünkü akış motorunun
-- exactly-once garantisi PostgreSQL'e ulaşmıyor.
--
-- source_lag_sn NEDEN burada: SLI-01 yalnızca (ingest_time - event_time) < 60 sn olan
-- okumalardan doğan Alert'leri sayar (nfr-slo.md SLI-01). Bu alan olmasa SLI sorgusu
-- Reading'e geri gitmek zorunda kalırdı (hld.md §3.5).
--
-- acknowledged_at NULL ise Alert henüz görülmedi. Resolved olurken upper(period) son ihlal
-- okumasının event_time'ına kapanır (H-02, hld.md §4.1); "veri gelmemesi resolve değildir".
--
-- Index YOK: B-09'a göre ~2.500 Alert/gün, 90 gün ≈ 225K satır. FR-17'nin filtreleri
-- (durum, asset, zaman aralığı) bu boyutta index gerektirmiyor; exclusion constraint'in
-- GIST index'i asset + zaman aralığı sorgularını zaten karşılıyor.

-- ============================================================ Asset registry: Slice 1'de YOK
--
-- c4-model.md §2, Operational DB'nin sorumluluğunu "Alert · Rule · Asset registry" diye
-- yazıyor. Slice 1'de registry tablosu açılmıyor, çünkü onu okuyan kimse yok:
--   * hot path: assetType Reading payload'ında taşınıyor (H-11, reading-contract.md §3)
--   * Operator API: canlı durumu Redis projeksiyonundan okuyor (H-07, hld.md §5.3)
--   * kural tanımı: Asset Type bazlı (FR-08), Asset listesi gerektirmiyor
--
-- Registry, H-11'in teknik borcu ödendiğinde (auth sınırı geldiğinde veya assetType'ın
-- cihaz beyanı olmaktan çıkması gerektiğinde) doğar.
