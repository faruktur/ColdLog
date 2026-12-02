// Geçerlilik kuralları — docs/04-design/reading-contract.md §2 (FR-04, FR-05).
//
// Aralıklar SENSÖR SAĞLIK KONTROLÜDÜR, iş kuralı değil (kontrat §2): 8 °C eşiği kural
// motorunun işi, -300 °C burada kesilir.
//
// Bir Reading için TEK red sebebi döner — sıra: schema -> eventTime -> range.
// Sebep metriğin label'ı olduğu için (rejected_total{reason}) ilk eşleşen kazanır;
// "hem şemasız hem aralık dışı" bir payload'ı iki kez saymak oranı bozardı.

namespace FleetStream.IngestApi;

public static class ReadingValidator
{
    // kontrat §2.3 — VARSAYIM: NTP'siz cihazda dakikalar mertebesinde sapma normal
    public static readonly TimeSpan FutureTolerance = TimeSpan.FromMinutes(5);

    // FR-05 + D-03 — 24 saatlik cihaz buffer'ı
    public static readonly TimeSpan MaxAge = TimeSpan.FromHours(24);

    public static readonly string[] AssetTypes = ["Truck", "AirCargo", "ReeferContainer"];

    /// <summary>Geçerliyse null; değilse rejected_total{reason} label değeri.</summary>
    public static string? Validate(Reading r, DateTimeOffset now)
    {
        if (!IsUuid(r.EventId) || !IsUuid(r.AssetId)
            || r.AssetType is null || !AssetTypes.Contains(r.AssetType)
            || r.EventTime is null
            || r.Lat is null || r.Lon is null || r.Speed is null)
            return "schema";

        var eventTime = r.EventTime.Value;
        if (eventTime > now + FutureTolerance) return "future_event_time";  // H-12
        if (eventTime < now - MaxAge) return "too_old";                     // FR-05

        if (r.Lat is < -90 or > 90) return "range";
        if (r.Lon is < -180 or > 180) return "range";
        if (r.Speed is < 0 or > 1000) return "range";               // AirCargo yüzünden gevşek (kontrat §6)
        if (r.TemperatureC is < -50 or > 60) return "range";
        if (r.HumidityPct is < 0 or > 100) return "range";

        return null;
    }

    /// <summary>
    /// Asset Type'ın beklediği ama gelmeyen ölçümler (kontrat §2.2 tablosu).
    /// Eksiklik REDDETMEZ, sayılır: bozuk bir sıcaklık sensörü yüzünden konum verisini de
    /// kaybetmek FR-04'ün tersi olurdu.
    /// </summary>
    public static IEnumerable<string> MissingMeasurements(Reading r)
    {
        if (r.AssetType is "ReeferContainer" or "AirCargo" and not null && r.TemperatureC is null)
            yield return "temperatureC";
        if (r.AssetType is "ReeferContainer" && r.HumidityPct is null)
            yield return "humidityPct";
    }

    private static bool IsUuid(string? s) => s is { Length: 36 } && Guid.TryParse(s, out _);
}
