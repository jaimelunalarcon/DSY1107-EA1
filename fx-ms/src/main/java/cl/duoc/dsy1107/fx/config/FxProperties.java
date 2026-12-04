package cl.duoc.dsy1107.fx.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fx")
public record FxProperties(
        Topics topics,
        TopicoParams mercado,
        TopicoParams dlt,
        short replicationFactor,
        String frankfurterBaseUrl,
        double umbralAlertaPorcentaje) {

    public record Topics(String usd, String eur, String ultima) {
    }

    /** Particiones y retención de un tipo de tópico (mercado o DLT). */
    public record TopicoParams(int partitions, long retentionMs) {
    }
}
