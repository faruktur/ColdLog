-- FleetStream — lokal seed verisi (Slice 1)
--
-- Amacı tek: iskeletin (Katman 1) çalıştığını görebilmek için en az bir kural olsun.
-- Üretim verisi değil; lokal ortam dışında çalıştırılmaz.

-- Referans senaryo kuralı: ReeferContainer sıcaklığı 2 dakika boyunca 8 °C üzerinde.
-- 8 °C eşiği functional.md FR-08'in örneğinden, 120 sn penceresi hld.md §3.2'nin
-- referans senaryosundan ("komşuluk toleransı = kuralın duration penceresi,
-- referans senaryoda 2 dk").
INSERT INTO rule (id, tenant_id, asset_type, measurement, comparison, threshold, duration_seconds, version)
VALUES (
  '11111111-1111-1111-1111-111111111111',
  '00000000-0000-0000-0000-000000000001',   -- C-02: tek tenant
  'ReeferContainer',
  'temperatureC',
  'gt',
  8.0,
  120,
  1
);

-- Canary'nin (T2.1, H-10) kullanacağı kural da bu olacak: canary sürekli 8 °C üzerinde
-- sıcaklık üreten bir ReeferContainer'dır, dolayısıyla ayrı bir kural gerekmiyor.
-- Canary Asset'in kimliği: 99999999-9999-9999-9999-999999999999 (T2.1'de kullanılacak)
