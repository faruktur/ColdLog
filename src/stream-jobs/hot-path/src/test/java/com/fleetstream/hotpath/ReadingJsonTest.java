package com.fleetstream.hotpath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fleetstream.rules.Reading;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * Borç #1'in kod yarısı: kontrat §1.1 "ms veya daha ince; parse eden taraf toleranslı"
 * diyor ve bu testler onu JVM tarafında doğruluyor. Örnek damgalar .NET'in
 * {@code DateTimeOffset} serializasyonundan (System.Text.Json) alındı — yedi haneli kesir
 * ve {@code +00:00} offset. Ingest API'nin ürettiği biçim budur.
 */
class ReadingJsonTest {

    private static String payload(String eventTime, String extra) {
        return """
            {"eventId":"4e1b8f9a-0000-4000-8000-000000000001",
             "tenantId":"00000000-0000-0000-0000-000000000001",
             "assetId":"aaaaaaaa-0000-0000-0000-00000000000a",
             "assetType":"ReeferContainer",
             "eventTime":"%s",
             "ingestTime":"2026-12-03T10:00:03Z",
             "lat":41.0,"lon":29.0,"speed":60.0%s}
            """.formatted(eventTime, extra);
    }

    @Test
    void netinYediHaneliKesirliDamgasi_kayipsizOkunur() {
        Reading r = ReadingJson.parse(payload("2026-12-03T10:00:00.1234567+00:00", ",\"temperatureC\":9.5"));

        assertEquals(Instant.parse("2026-12-03T10:00:00.1234567Z"), r.eventTime());
        assertEquals(9.5, r.temperatureC());
    }

    @Test
    void zOffsetiVeKesirsizDamga_okunur() {
        Reading r = ReadingJson.parse(payload("2026-12-03T10:00:00Z", ""));

        assertEquals(Instant.parse("2026-12-03T10:00:00Z"), r.eventTime());
    }

    @Test
    void msCozunurlugu_okunur() {
        Reading r = ReadingJson.parse(payload("2026-12-03T10:00:00.123+00:00", ""));

        assertEquals(Instant.parse("2026-12-03T10:00:00.123Z"), r.eventTime());
    }

    @Test
    void eksikOpsiyonelOlcumler_nullOlarakGelir() {
        Reading r = ReadingJson.parse(payload("2026-12-03T10:00:00Z", ""));

        assertNull(r.temperatureC());
        assertNull(r.humidityPct());
    }

    @Test
    void sourceLag_ingestTimeIleEventTimeArasindakiFark() {
        Reading r = ReadingJson.parse(payload("2026-12-03T10:00:00Z", ""));

        assertEquals(3, r.sourceLagSeconds());
    }

    @Test
    void zorunluAlanYoksa_parseHatasi() {
        String missingAssetId = """
            {"eventId":"4e1b8f9a-0000-4000-8000-000000000001",
             "tenantId":"00000000-0000-0000-0000-000000000001",
             "assetType":"Truck","eventTime":"2026-12-03T10:00:00Z",
             "ingestTime":"2026-12-03T10:00:03Z","lat":41.0,"lon":29.0,"speed":60.0}
            """;

        assertThrows(IllegalArgumentException.class, () -> ReadingJson.parse(missingAssetId));
    }

    @Test
    void bozukJson_parseHatasi() {
        assertThrows(IllegalArgumentException.class, () -> ReadingJson.parse("{\"eventId\":"));
    }

    @Test
    void tanimsizZamanBicimi_parseHatasi() {
        // Offset'siz damga kontratın dışında (UTC zorunlu): sessizce yerel saat sayılmaz.
        assertThrows(IllegalArgumentException.class, () -> ReadingJson.parse(payload("2026-12-03T10:00:00", "")));
    }

    @Test
    void yazipYenidenOkumak_ayniOkumayiVerir() {
        Reading original = ReadingJson.parse(payload("2026-12-03T10:00:00.1234567+00:00", ",\"humidityPct\":55.0"));

        Reading again = ReadingJson.parse(ReadingJson.toJson(original));

        assertEquals(original, again);
    }

    @Test
    void siraDisiGovdesi_hamOkumayiVeNedeniTasir() throws Exception {
        Reading r = ReadingJson.parse(payload("2026-12-03T10:00:00Z", ""));

        JsonNode body = new ObjectMapper().readTree(ReadingJson.toOutOfOrderJson(r, "older_event_time"));

        assertEquals("older_event_time", body.get("reason").asText());
        assertEquals(r, ReadingJson.parse(body.get("payload").toString()));
    }
}
