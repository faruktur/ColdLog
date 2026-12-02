// Metrik adları docs/07-observability/metrik-envanteri.md §1'de verilmiş sözdür; burada
// serbest seçim yok. Exporter'ın ad gövdesine ekleyebileceği suffix'ler o dosyada kabul edildi.
// Label değerleri de orada tanımlı — asset_id HİÇBİR metriğe label olarak girmez (kardinalite).

using System.Diagnostics.Metrics;

namespace FleetStream.IngestApi;

public static class IngestMetrics
{
    public const string MeterName = "FleetStream.IngestApi";
    private static readonly Meter Meter = new(MeterName);

    // SLI-02: "1 sn içinde 2xx dönen istek oranı, 4xx hariç" — dört kova envanterde tanımlı:
    // ok (2xx <1sn) · slow (2xx >=1sn) · rejected (4xx) · error (5xx)
    public static readonly Counter<long> Requests = Meter.CreateCounter<long>("fleetstream_ingest_requests");
    // shortcut: histogram kovaları OTel varsayılanı (0..10.000 — milisaniye için tasarlanmış,
    //           birimimiz saniye olduğu için her gözlem le="5" kovasına düşüyor),
    //           T2.2'de panellerle birlikte açık kova listesi yazılacak (metrik-envanteri.md §4)
    public static readonly Histogram<double> Duration = Meter.CreateHistogram<double>("fleetstream_ingest_duration_seconds");
    public static readonly Counter<long> Bytes = Meter.CreateCounter<long>("fleetstream_ingest_bytes");
    public static readonly Counter<long> Throttled = Meter.CreateCounter<long>("fleetstream_ingest_throttled");
    public static readonly Counter<long> Rejected = Meter.CreateCounter<long>("fleetstream_ingest_rejected");
    public static readonly Counter<long> MissingMeasurement = Meter.CreateCounter<long>("fleetstream_ingest_missing_measurement");

    public static KeyValuePair<string, object?> Tag(string key, string value) => new(key, value);
}
