ARG FLINK_VERSION
FROM flink:${FLINK_VERSION}

# Prometheus reporter Flink dağıtımında /opt/flink/opt/ altında gelir ama yüklenmez;
# plugin dizinine kopyalanması gerekir. ADR-0003'ün beş erken uyarı sinyalinin dördü
# (checkpoint süresi, back-pressure, state boyutu, restart sayısı) bu reporter'dan okunuyor.
RUN mkdir -p /opt/flink/plugins/metrics-prometheus \
 && cp /opt/flink/opt/flink-metrics-prometheus-*.jar /opt/flink/plugins/metrics-prometheus/
