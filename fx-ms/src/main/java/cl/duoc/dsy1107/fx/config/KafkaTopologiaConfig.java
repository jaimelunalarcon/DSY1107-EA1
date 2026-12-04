package cl.duoc.dsy1107.fx.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.config.TopicConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.util.Map;

@Configuration
@EnableConfigurationProperties(FxProperties.class)
public class KafkaTopologiaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaTopologiaConfig.class);
    /** Log de cotizaciones por fecha: varias particiones + retención larga para liquidar viáticos. */
    @Bean
    NewTopic topicUsd(FxProperties props) {
        return topicMercado(props.topics().usd(), props);
    }

    /** Log de cotizaciones por fecha: varias particiones + retención larga para liquidar viáticos. */
    @Bean
    NewTopic topicEur(FxProperties props) {
        return topicMercado(props.topics().eur(), props);
    }

    /** DLT de mercado: una partición y retención para revisar fallos de validación/procesamiento. */
    @Bean
    NewTopic topicUsdDlt(FxProperties props) {
        return topicDlt(props.topics().usd() + ".DLT", props);
    }

    /** DLT de mercado: una partición y retención para revisar fallos de validación/procesamiento. */
    @Bean
    NewTopic topicEurDlt(FxProperties props) {
        return topicDlt(props.topics().eur() + ".DLT", props);
    }

    /** Solo la última cotización por key (USD/EUR) = estado actual, a diferencia del log de mercado. */
    @Bean
    NewTopic topicUltimaCotizacion(FxProperties props) {
        return TopicBuilder.name(props.topics().ultima())
                .partitions(1)
                .replicas(props.replicationFactor())
                .compact()
                .config(TopicConfig.MIN_CLEANABLE_DIRTY_RATIO_CONFIG, "0.1")
                .config(TopicConfig.SEGMENT_MS_CONFIG, "60000")
                .config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, "2")
                .build();
    }

    private static NewTopic topicMercado(String nombre, FxProperties props) {
        FxProperties.TopicoParams p = props.mercado();
        return TopicBuilder.name(nombre)
                .partitions(p.partitions())
                .replicas(props.replicationFactor())
                .configs(Map.of(
                        TopicConfig.RETENTION_MS_CONFIG, String.valueOf(p.retentionMs()),
                        TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE,
                        TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, "2"))
                .build();
    }

    private static NewTopic topicDlt(String nombre, FxProperties props) {
        FxProperties.TopicoParams p = props.dlt();
        return TopicBuilder.name(nombre)
                .partitions(p.partitions())
                .replicas(props.replicationFactor())
                .configs(Map.of(
                        TopicConfig.RETENTION_MS_CONFIG, String.valueOf(p.retentionMs()),
                        TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE,
                        TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, "2"))
                .build();
    }

    /**
     * Reintentos fijos + DLT tras agotar intentos.
     * Destino {@code <topic>.DLT}; partición {@code -1} (la elige Kafka) porque DLT tiene 1 partición.
     */
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, Object> template) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                template,
                (record, ex) -> {
                    log.error("→ DLT {}.DLT | origen {}-{}@{} key={} | causa: {}",
                            record.topic(), record.topic(), record.partition(), record.offset(),
                            record.key(), causaRaiz(ex));
                    return new TopicPartition(record.topic() + ".DLT", -1);
                });
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1_000L, 2L));
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        return handler;
    }

    private static String causaRaiz(Exception ex) {
        Throwable t = ex;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }
}
