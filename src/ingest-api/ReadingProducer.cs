// Kafka'ya yazma — ADR-0004 (acks=all, compaction yok), B-04 (key = tenantId:assetId),
// FR-01 (ack ancak kalıcı yazmadan sonra), FR-04 (reddedilen veri kaybolmaz).

using System.Text.Json;
using Confluent.Kafka;

namespace FleetStream.IngestApi;

public sealed class ReadingProducer : IDisposable
{
    // C-02: tek tenant. Payload'da taşınmaz, ingest atar (kontrat §1).
    public const string TenantId = "00000000-0000-0000-0000-000000000001";

    private const string ReadingsTopic = "telemetry.readings";
    private const string InvalidTopic = "telemetry.readings.invalid";

    private static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web);

    private readonly IProducer<string, string> _producer;

    public ReadingProducer(IConfiguration config)
    {
        _producer = new ProducerBuilder<string, string>(new ProducerConfig
        {
            BootstrapServers = config["Kafka:BootstrapServers"] ?? "localhost:29092",
            // D-01 / ADR-0004: ack "min.insync.replicas kadar replikaya ulaştı" demektir.
            // Producer-side idempotence AÇILMADI: cihaz retry'ı da duplicate üretiyor (D-02)
            // ve ayrım zaten hot path'te yapılıyor (H-13) — iki mekanizma gerekmiyor.
            Acks = Acks.All,
        }).Build();
    }

    /// <summary>Broker ack'i gelene kadar bekler — dönüşü FR-01'in ack'idir.</summary>
    public Task ProduceAsync(AcceptedReading r, CancellationToken ct) =>
        _producer.ProduceAsync(
            ReadingsTopic,
            new Message<string, string>
            {
                Key = $"{r.TenantId}:{r.AssetId}",      // B-04: Asset'in sırası tek partition'da korunur
                Value = JsonSerializer.Serialize(r, Json),
            }, ct);

    /// <summary>FR-04: reddedilen Reading ham hâliyle ve red sebebiyle birlikte saklanır.</summary>
    public Task ProduceInvalidAsync(string rawBody, string reason, CancellationToken ct) =>
        _producer.ProduceAsync(
            InvalidTopic,
            new Message<string, string>
            {
                Value = JsonSerializer.Serialize(new
                {
                    reason,
                    ingestTime = DateTimeOffset.UtcNow,
                    payload = rawBody,   // ham gövde: parse edilemeyen payload da incelenebilir olmalı
                }, Json),
            }, ct);

    public void Dispose()
    {
        _producer.Flush(TimeSpan.FromSeconds(5));
        _producer.Dispose();
    }
}
