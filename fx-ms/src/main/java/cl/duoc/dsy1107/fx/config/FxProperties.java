package cl.duoc.dsy1107.fx.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fx")
public record FxProperties(
        Topics topics,
        int partitions,
        short replicationFactor,
        long retentionMs,
        String frankfurterBaseUrl,
        double umbralAlertaPorcentaje) {

    public record Topics(String usd, String eur) {
    }
}
