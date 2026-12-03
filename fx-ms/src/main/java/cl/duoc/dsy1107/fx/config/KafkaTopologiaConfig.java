package cl.duoc.dsy1107.fx.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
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

    @Bean
    NewTopic topicUsd(FxProperties props) {
        return topicConRetencion(props.topics().usd(), props);
    }

    @Bean
    NewTopic topicEur(FxProperties props) {
        return topicConRetencion(props.topics().eur(), props);
    }

    @Bean
    NewTopic topicUsdDlt(FxProperties props) {
        return TopicBuilder.name(props.topics().usd() + ".DLT")
                .partitions(props.partitions())
                .replicas(props.replicationFactor())
                .build();
    }

    @Bean
    NewTopic topicEurDlt(FxProperties props) {
        return TopicBuilder.name(props.topics().eur() + ".DLT")
                .partitions(props.partitions())
                .replicas(props.replicationFactor())
                .build();
    }

    private static NewTopic topicConRetencion(String nombre, FxProperties props) {
        return TopicBuilder.name(nombre)
                .partitions(props.partitions())
                .replicas(props.replicationFactor())
                .configs(Map.of(
                        TopicConfig.RETENTION_MS_CONFIG, String.valueOf(props.retentionMs()),
                        TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE))
                .build();
    }

    /** Reintentos fijos + DLT (sufijo .DLT) tras agotar intentos. */
    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, Object> template) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template);
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1_000L, 2L));
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        return handler;
    }
}
