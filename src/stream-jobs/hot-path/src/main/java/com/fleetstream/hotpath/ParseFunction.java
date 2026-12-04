package com.fleetstream.hotpath;

import com.fleetstream.rules.Reading;
import org.apache.flink.api.common.functions.OpenContext;
import org.apache.flink.metrics.Counter;
import org.apache.flink.streaming.api.functions.ProcessFunction;
import org.apache.flink.util.Collector;

/**
 * JSON → {@link Reading}. Parse edilemeyen kayıt <b>düşürülür ve sayılır</b>: Ingest API
 * aynı kontrata göre doğruladığı için buradaki bir hata veri hatası değil, iki taraf
 * arasında <b>kontrat sapması</b> demektir (metrik-envanteri.md §1'in o satırı bunun
 * erken uyarısı). Job'u durdurmak tek bozuk kayıt için akışı kesmek olurdu.
 *
 * <p>shortcut: Reading record'u Flink'in generic (Kryo) serializer'ına düşüyor — keyBy
 * shuffle'ında okuma başına bir serialize/deserialize demek. Ölçüsü Adım 7'de görülecek;
 * pahalıysa POJO'ya veya elle yazılmış TypeInformation'a geçilir.
 */
class ParseFunction extends ProcessFunction<String, Reading> {

    private transient Counter parseFailures;

    @Override
    public void open(OpenContext openContext) {
        parseFailures = getRuntimeContext().getMetricGroup().counter("fleetstream_parse_failures_total");
    }

    @Override
    public void processElement(String json, Context ctx, Collector<Reading> out) {
        try {
            out.collect(ReadingJson.parse(json));
        } catch (IllegalArgumentException e) {
            parseFailures.inc();
        }
    }
}
