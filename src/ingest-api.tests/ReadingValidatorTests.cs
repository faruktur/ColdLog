// Kontrat testi — docs/04-design/reading-contract.md §5: "her iki tarafta şemaya karşı
// bir doğrulama testi durur". Test DAVRANIŞA bakar (hangi reason döner), implementasyona değil.

using FleetStream.IngestApi;

namespace FleetStream.IngestApi.Tests;

public class ReadingValidatorTests
{
    private static readonly DateTimeOffset Now = new(2026, 12, 1, 12, 0, 0, TimeSpan.Zero);

    private static Reading Valid(
        string? eventId = "11111111-1111-1111-1111-111111111111",
        string? assetId = "22222222-2222-2222-2222-222222222222",
        string? assetType = "ReeferContainer",
        DateTimeOffset? eventTime = null,
        double? lat = 41.0, double? lon = 29.0, double? speed = 80.0,
        double? temperatureC = 4.0, double? humidityPct = 55.0)
        => new(eventId, assetId, assetType, eventTime ?? Now.AddSeconds(-2),
               lat, lon, speed, temperatureC, humidityPct);

    [Fact]
    public void Gecerli_reading_kabul_edilir() => Assert.Null(ReadingValidator.Validate(Valid(), Now));

    // --- schema (FR-04): zorunlu alan eksik veya biçim bozuk
    [Fact] public void EventId_yoksa_schema() => Assert.Equal("schema", ReadingValidator.Validate(Valid(eventId: null), Now));
    [Fact] public void EventId_uuid_degilse_schema() => Assert.Equal("schema", ReadingValidator.Validate(Valid(eventId: "abc"), Now));
    [Fact] public void AssetId_yoksa_schema() => Assert.Equal("schema", ReadingValidator.Validate(Valid(assetId: null), Now));
    [Fact] public void Bilinmeyen_assetType_schema() => Assert.Equal("schema", ReadingValidator.Validate(Valid(assetType: "Drone"), Now));
    [Fact] public void EventTime_yoksa_schema() => Assert.Equal("schema", ReadingValidator.Validate(Valid() with { EventTime = null }, Now));
    [Fact] public void Speed_yoksa_schema() => Assert.Equal("schema", ReadingValidator.Validate(Valid(speed: null), Now));

    // --- eventTime sınırları
    [Fact] public void Ileri_damga_reddedilir()          // H-12: Asset'i sessizce kör ediyordu
        => Assert.Equal("future_event_time", ReadingValidator.Validate(Valid(eventTime: Now.AddMinutes(6)), Now));
    [Fact] public void Tolerans_icindeki_ileri_damga_kabul()   // 5 dk varsayımı (kontrat §2.3)
        => Assert.Null(ReadingValidator.Validate(Valid(eventTime: Now.AddMinutes(4)), Now));
    [Fact] public void Yirmidort_saatten_eski_reddedilir()     // FR-05
        => Assert.Equal("too_old", ReadingValidator.Validate(Valid(eventTime: Now.AddHours(-25)), Now));
    [Fact] public void Yirmiuc_saatlik_gec_veri_kabul()        // FR-03 / D-03
        => Assert.Null(ReadingValidator.Validate(Valid(eventTime: Now.AddHours(-23)), Now));

    // --- range (FR-04: fiziksel olarak imkânsız) ve sınır değerleri
    [Theory]
    [InlineData(91.0, 29.0, 80.0, 4.0, 55.0)]
    [InlineData(41.0, 181.0, 80.0, 4.0, 55.0)]
    [InlineData(41.0, 29.0, 1001.0, 4.0, 55.0)]
    [InlineData(41.0, 29.0, -1.0, 4.0, 55.0)]
    [InlineData(41.0, 29.0, 80.0, -50.1, 55.0)]
    [InlineData(41.0, 29.0, 80.0, 60.1, 55.0)]
    [InlineData(41.0, 29.0, 80.0, 4.0, 101.0)]
    public void Aralik_disi_deger_range(double lat, double lon, double speed, double t, double h)
        => Assert.Equal("range", ReadingValidator.Validate(Valid(lat: lat, lon: lon, speed: speed, temperatureC: t, humidityPct: h), Now));

    [Theory]
    [InlineData(-90.0, -180.0, 0.0, -50.0, 0.0)]
    [InlineData(90.0, 180.0, 1000.0, 60.0, 100.0)]
    public void Sinir_degerleri_kabul_edilir(double lat, double lon, double speed, double t, double h)
        => Assert.Null(ReadingValidator.Validate(Valid(lat: lat, lon: lon, speed: speed, temperatureC: t, humidityPct: h), Now));

    // --- eksik ölçüm: reddetmez, sayılır (kontrat §2.2)
    [Fact]
    public void Sicakligi_olmayan_reefer_reddedilmez_ama_sayilir()
    {
        var r = Valid(temperatureC: null);
        Assert.Null(ReadingValidator.Validate(r, Now));
        Assert.Equal(["temperatureC"], ReadingValidator.MissingMeasurements(r));
    }

    [Fact]
    public void Reefer_iki_olcumu_de_eksikse_ikisi_de_sayilir()
        => Assert.Equal(["temperatureC", "humidityPct"],
                        ReadingValidator.MissingMeasurements(Valid(temperatureC: null, humidityPct: null)));

    [Fact]
    public void Kamyonda_nem_beklenmez()     // glossary: "bir kamyonda kargo nemi yoktur"
        => Assert.Empty(ReadingValidator.MissingMeasurements(
               Valid(assetType: "Truck", temperatureC: null, humidityPct: null)));

    [Fact]
    public void AirCargo_sicaklik_bekler_nem_beklemez()
        => Assert.Equal(["temperatureC"],
                        ReadingValidator.MissingMeasurements(
                            Valid(assetType: "AirCargo", temperatureC: null, humidityPct: null)));
}
