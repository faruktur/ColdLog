package com.fleetstream.hotpath;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fleetstream.rules.Reading;
import java.time.Instant;
import java.util.UUID;
import org.apache.flink.api.common.serialization.SerializerConfigImpl;
import org.apache.flink.api.common.typeinfo.TypeInformation;
import org.apache.flink.api.common.typeutils.TypeSerializer;
import org.apache.flink.core.memory.DataInputDeserializer;
import org.apache.flink.core.memory.DataOutputSerializer;
import org.junit.jupiter.api.Test;

/**
 * Zaman çözünürlüğünün uçtan uca korunduğunun sınavı (kontrat §1.1 — "ms veya daha ince").
 *
 * <p>Neden test ediliyor: Ingest API .NET {@code DateTimeOffset} ile <b>mikrosaniye</b>
 * gönderiyor. Çözünürlük iki ayrı yerde kesilebilir — (1) keyed state'in zaman alanında,
 * (2) {@code Reading}'in keyBy shuffle'ındaki serializer'ında. İkisi ayrı ayrı sınanıyor,
 * çünkü birini düzeltip diğerini ölçmemek H-13'ün eşitlik testini yarım bırakır:
 * tek mikrosaniye kesilirse cihaz retry'ı DUPLICATE değil NORMAL görünür ve
 * {@code fleetstream_duplicate_total} sessizce 0 kalır.
 */
class EventTimeNanosTest {

    /** Mikrosaniyesi olan bir damga: millis'e yuvarlanırsa 123456 → 123000 olur. */
    private static final Instant MICROS = Instant.parse("2026-12-04T10:00:00.123456Z");

    private static Reading reading(Instant eventTime) {
        return new Reading(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "ReeferContainer",
                eventTime, eventTime.plusSeconds(3), 41.0, 29.0, 60.0, 9.0, 50.0);
    }

    @Test
    void stateDonusumu_mikrosaniyeyiKorur() {
        assertEquals(MICROS, AssetStateProcessor.fromNanos(AssetStateProcessor.toNanos(MICROS)));
        assertEquals(123_456_000, AssetStateProcessor.fromNanos(AssetStateProcessor.toNanos(MICROS)).getNano());
    }

    @Test
    void flinkSerializer_mikrosaniyeyiKorur() throws Exception {
        Reading original = reading(MICROS);
        TypeSerializer<Reading> serializer =
                TypeInformation.of(Reading.class).createSerializer(new SerializerConfigImpl());

        DataOutputSerializer out = new DataOutputSerializer(512);
        serializer.serialize(original, out);
        Reading restored = serializer.deserialize(new DataInputDeserializer(out.getCopyOfBuffer()));

        assertEquals(original.eventTime(), restored.eventTime());
        assertEquals(original.ingestTime(), restored.ingestTime());
        assertEquals(original.eventId(), restored.eventId());
    }
}
