package cl.duoc.dsy1107.fx.kafka;

import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;
import cl.duoc.dsy1107.fx.servicio.CotizacionStore;

import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.ConsumerSeekAware;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reconstruye {@link CotizacionStore} desde la retención Kafka al arrancar.
 * <p>
 * El store es en memoria: si solo se confía en offsets committeados del group
 * {@code fx-historial}, tras un reinicio el store queda vacío y
 * {@code auto-offset-reset: earliest} no relee nada. Con {@code seekToBeginning}
 * en la primera asignación de cada partición, las fechas retenidas en el tópico
 * vuelven al store (y las liquidaciones no dependen solo de frankfurter-directo).
 */
@Component
public class CotizacionHistorialConsumidor implements ConsumerSeekAware {

    private static final Logger log = LoggerFactory.getLogger(CotizacionHistorialConsumidor.class);

    private final CotizacionStore store;
    private final AtomicBoolean storeReiniciado = new AtomicBoolean(false);
    private final Set<TopicPartition> particionesConSeek = ConcurrentHashMap.newKeySet();

    public CotizacionHistorialConsumidor(CotizacionStore store) {
        this.store = store;
    }

    @KafkaListener(
            id = "fx-historial",
            topics = {"${fx.topics.usd}", "${fx.topics.eur}"},
            groupId = "fx-historial")
    public void historial(@Payload CotizacionMensaje msg) {
        CotizacionValidacion.exigirValida(msg);
        store.guardar(msg);
        log.debug("Historial {} fecha={} tasa={}", msg.moneda(), msg.fecha(), msg.tasaClp());
    }

    @Override
    public void onPartitionsAssigned(
            Map<TopicPartition, Long> assignments, ConsumerSeekCallback callback) {
        if (assignments.isEmpty()) {
            return;
        }
        if (storeReiniciado.compareAndSet(false, true)) {
            store.limpiar();
            log.info("fx-historial: CotizacionStore limpio; se reconstruye desde retención Kafka");
        }
        for (TopicPartition tp : assignments.keySet()) {
            if (particionesConSeek.add(tp)) {
                callback.seekToBeginning(tp.topic(), tp.partition());
                log.info("fx-historial: seekToBeginning {}-{}", tp.topic(), tp.partition());
            }
        }
    }
}
