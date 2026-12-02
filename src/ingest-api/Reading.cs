// Reading kontratı — docs/04-design/reading-contract.md §1 (11 alan).
// Kontrat §5: DTO iki tarafta ELLE tutulur (kod üretimi seçilmedi) ve her iki tarafta
// şemaya karşı bir doğrulama testi durur -> ingest-api.tests/ReadingValidatorTests.cs
//
// Alanların hepsi nullable: eksik zorunlu alan "schema" reddi üretir (FR-04), bu yüzden
// deserialization aşamasında değil validator'da yakalanır — reddin SEBEBİ metriğe giriyor.

namespace FleetStream.IngestApi;

public sealed record Reading(
    string? EventId,
    string? AssetId,
    string? AssetType,
    DateTimeOffset? EventTime,
    double? Lat,
    double? Lon,
    double? Speed,
    double? TemperatureC,   // opsiyonel — kontrat §2.2
    double? HumidityPct     // opsiyonel — kontrat §2.2
);

// tenantId ve ingestTime payload'da TAŞINMAZ; ikisini de Ingest API koyar (kontrat §1).
// Cihazdan gelirse yok sayılır: SLI-01'in filtresi ve stale tespiti (H-04) ingest_time'a bağlı.
public sealed record AcceptedReading(
    string EventId,
    string AssetId,
    string AssetType,
    DateTimeOffset EventTime,
    double Lat,
    double Lon,
    double Speed,
    double? TemperatureC,
    double? HumidityPct,
    string TenantId,
    DateTimeOffset IngestTime
);
