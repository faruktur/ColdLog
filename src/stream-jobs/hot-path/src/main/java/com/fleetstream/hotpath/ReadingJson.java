package com.fleetstream.hotpath;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fleetstream.rules.Reading;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * Kafka'daki JSON ile {@link Reading} arasındaki çeviri — reading-contract.md §1/§1.1.
 *
 * <p>Zaman damgasını <b>toleranslı</b> okur: çözünürlük ms veya daha ince olabilir,
 * offset biçimi {@code Z} veya {@code +00:00} olabilir (kontrat §1.1). Yazan taraf .NET'in
 * {@code DateTimeOffset}'i, yani pratikte yedi haneli kesir + {@code +00:00} geliyor;
 * daraltıp converter yazmak yerine okuyan taraf toleranslı — kontratın sözü bu.
 *
 * <p>Parse hatası sessizce yutulmaz: çağıran sayar
 * ({@code fleetstream_parse_failures_total}) — bir hata kontrat sapmasının erken uyarısıdır
 * (07-observability/metrik-envanteri.md §1).
 */
final class ReadingJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ReadingJson() {
    }

    static Reading parse(String json) {
        try {
            JsonNode n = MAPPER.readTree(json);
            return new Reading(
                    uuid(n, "eventId"),
                    uuid(n, "tenantId"),
                    uuid(n, "assetId"),
                    text(n, "assetType"),
                    instant(n, "eventTime"),
                    instant(n, "ingestTime"),
                    n.path("lat").doubleValue(),
                    n.path("lon").doubleValue(),
                    n.path("speed").doubleValue(),
                    optionalDouble(n, "temperatureC"),
                    optionalDouble(n, "humidityPct"));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Reading parse edilemedi: " + e.getMessage(), e);
        } catch (Exception e) {
            throw new IllegalArgumentException("Reading parse edilemedi: " + e.getMessage(), e);
        }
    }

    /** Side output'un (.outoforder) gövdesi: ham okuma + neden. Ingest'in .invalid biçimiyle aynı düzen. */
    static String toOutOfOrderJson(Reading r, String reason) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("reason", reason);
        root.set("payload", toNode(r));
        return root.toString();
    }

    static String toJson(Reading r) {
        return toNode(r).toString();
    }

    private static ObjectNode toNode(Reading r) {
        ObjectNode o = MAPPER.createObjectNode();
        o.put("eventId", r.eventId().toString());
        o.put("tenantId", r.tenantId().toString());
        o.put("assetId", r.assetId().toString());
        o.put("assetType", r.assetType());
        // Yazarken tek biçim: UTC + Z. Toleranslı olmak OKUYAN tarafın işi (kontrat §1.1).
        o.put("eventTime", DateTimeFormatter.ISO_INSTANT.format(r.eventTime()));
        o.put("ingestTime", DateTimeFormatter.ISO_INSTANT.format(r.ingestTime()));
        o.put("lat", r.lat());
        o.put("lon", r.lon());
        o.put("speed", r.speed());
        if (r.temperatureC() != null) {
            o.put("temperatureC", r.temperatureC().doubleValue());
        }
        if (r.humidityPct() != null) {
            o.put("humidityPct", r.humidityPct().doubleValue());
        }
        return o;
    }

    private static UUID uuid(JsonNode n, String field) {
        return UUID.fromString(required(n, field));
    }

    private static String text(JsonNode n, String field) {
        return required(n, field);
    }

    private static Instant instant(JsonNode n, String field) {
        // OffsetDateTime: hem Z hem +00:00 kabul eder ve kesir hane sayısını sınırlamaz.
        // Instant.parse Z dışını reddederdi — kontrat §1.1 onu yasaklıyor.
        return OffsetDateTime.parse(required(n, field)).toInstant();
    }

    private static Double optionalDouble(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : Double.valueOf(v.doubleValue());
    }

    private static String required(JsonNode n, String field) {
        JsonNode v = n.get(field);
        if (v == null || v.isNull() || v.asText().isEmpty()) {
            throw new IllegalArgumentException("zorunlu alan yok: " + field);
        }
        return v.asText();
    }
}
