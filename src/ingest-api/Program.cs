// FleetStream — Ingest API (Katman 1 / T1.1)
//
// Dayanak: functional.md FR-01..FR-05 · reading-contract.md · hld.md §1-2, §7(4)
//          c4-model.md §2 (stateless, 9 pod) · ADR-0004 · ADR-0005 (.NET 10)
// Metrikler: docs/07-observability/metrik-envanteri.md §1 — adlar oradan gelir, burada icat edilmez.
//
// Kimlik doğrulama YOK: c4-model.md §1'in bilinçli boşluğu (C-02 auth'u kapsam dışı bırakıyor).
//
// shortcut: akış tek dosyada — katman, handler, command/query ayrımı yok; tek endpoint için
//           soyutlama okunacak kodu artırıyor. Dikey kesit kapandığında kod DDD prensiplerine
//           göre vertical slice + CQRS'e refactor edilmek üzere DEĞERLENDİRİLECEK; karar o an
//           kodun gerçek büyüklüğüne bakılarak verilir (.claude/rules/code.md — "Kod yapısı").

using System.Diagnostics;
using System.Text;
using System.Text.Json;
using Confluent.Kafka;
using FleetStream.IngestApi;
using OpenTelemetry.Metrics;
using OpenTelemetry.Resources;

var builder = WebApplication.CreateBuilder(args);

builder.Services.AddOpenTelemetry()
    .ConfigureResource(r => r.AddService("ingest-api"))
    .WithMetrics(m => m.AddMeter(IngestMetrics.MeterName).AddPrometheusExporter());


builder.Services.AddSingleton<ReadingProducer>();
builder.Services.AddOpenApi();
var app = builder.Build();
app.MapOpenApi();

// 3. Swagger UI'ı yerleşik OpenAPI uç noktasına bağlayın
app.UseSwaggerUI(options =>
{
    options.SwaggerEndpoint("/openapi/v1.json", "v1");
});
// Prometheus hedefi: deploy/local/prometheus/prometheus.yml -> ingest-api:8080/metrics
app.MapPrometheusScrapingEndpoint();

// Liveness. Container healthcheck'i T1.6'da buna bağlanır.
app.MapGet("/health", () => Results.Text("ok"));

var json = new JsonSerializerOptions(JsonSerializerDefaults.Web);

// Tek Reading / tek istek. Batch bilinçli olarak yok (out-of-scope.md — Faz 2).
app.MapPost("/readings", async (HttpRequest http, ReadingProducer producer, CancellationToken ct) =>
{
    var started = Stopwatch.GetTimestamp();
    var body = await new StreamReader(http.Body, Encoding.UTF8).ReadToEndAsync(ct);
    IngestMetrics.Bytes.Add(Encoding.UTF8.GetByteCount(body));   // B-05 / SAP-01: gerçek payload boyutu

    Reading? reading = null;
    string? reason;
    try
    {
        reading = JsonSerializer.Deserialize<Reading>(body, json);
        reason = reading is null ? "schema" : ReadingValidator.Validate(reading, DateTimeOffset.UtcNow);
    }
    catch (JsonException)
    {
        reason = "schema";   // parse edilemeyen gövde de FR-04'ün "şemaya uymayan"ı
    }

    string outcome;
    IResult result;
    try
    {
        if (reason is not null)
        {
            // FR-04: önce sakla, sonra reddet — sıra önemli, aksi hâlde veri kaybolur.
            await producer.ProduceInvalidAsync(body, reason, ct);
            IngestMetrics.Rejected.Add(1, IngestMetrics.Tag("reason", reason));
            outcome = "rejected";
            result = Results.BadRequest(new { rejected = reason });
        }
        else
        {
            foreach (var measurement in ReadingValidator.MissingMeasurements(reading!))
                IngestMetrics.MissingMeasurement.Add(1,
                    IngestMetrics.Tag("measurement", measurement),
                    IngestMetrics.Tag("asset_type", reading!.AssetType!));

            var accepted = new AcceptedReading(
                reading!.EventId!, reading.AssetId!, reading.AssetType!, reading.EventTime!.Value,
                reading.Lat!.Value, reading.Lon!.Value, reading.Speed!.Value,
                reading.TemperatureC, reading.HumidityPct,
                ReadingProducer.TenantId,
                DateTimeOffset.UtcNow);   // ingest_time: cihazdan gelirse yok sayılır (kontrat §1)

            await producer.ProduceAsync(accepted, ct);   // ack broker'dan gelince dönüyor (FR-01)
            outcome = Stopwatch.GetElapsedTime(started) < TimeSpan.FromSeconds(1) ? "ok" : "slow";
            result = Results.Accepted();
        }
    }
    catch (ProduceException<string, string> e) when (e.Error.Code == ErrorCode.Local_QueueFull)
    {
        // B-07 / hld.md §7 (4. adım): yükü cihazın buffer'ına devret — gecikme, kayıp değil.
        IngestMetrics.Throttled.Add(1);
        outcome = "error";
        http.HttpContext.Response.Headers.RetryAfter = "1";
        result = Results.StatusCode(StatusCodes.Status503ServiceUnavailable);
    }
    catch (KafkaException)
    {
        outcome = "error";   // ack dönmüyor: cihaz Reading'i kendinde tutar (FR-01)
        result = Results.StatusCode(StatusCodes.Status503ServiceUnavailable);
    }

    IngestMetrics.Duration.Record(Stopwatch.GetElapsedTime(started).TotalSeconds);
    IngestMetrics.Requests.Add(1, IngestMetrics.Tag("outcome", outcome));
    return result;
})
    .WithName("Readings");

app.Run();
