package cl.duoc.dsy1107.fx.servicio;

import cl.duoc.dsy1107.fx.config.FxProperties;
import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;
import cl.duoc.dsy1107.fx.dto.MonedaFx;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;

@Service
public class CotizacionProductor {

    private static final Logger log = LoggerFactory.getLogger(CotizacionProductor.class);

    private final KafkaTemplate<String, Object> kafka;
    private final FrankfurterCliente frankfurter;
    private final FxProperties props;

    public CotizacionProductor(
            KafkaTemplate<String, Object> kafka,
            FrankfurterCliente frankfurter,
            FxProperties props) {
        this.kafka = kafka;
        this.frankfurter = frankfurter;
        this.props = props;
    }

    /** Publica cotización del día para USD y EUR (cada 60s). */
    @Scheduled(fixedDelayString = "${fx.publish-interval-ms:60000}", initialDelay = 5_000)
    public void publicarHoy() {
        LocalDate hoy = LocalDate.now();
        publicar(MonedaFx.USD, hoy, props.topics().usd());
        publicar(MonedaFx.EUR, hoy, props.topics().eur());
    }

    public void publicar(MonedaFx moneda, LocalDate fecha, String topic) {
        double tasa = frankfurter.tasaClp(moneda, fecha);
        if (tasa <= 0) {
            throw new IllegalArgumentException("Tasa inválida para " + moneda + ": " + tasa);
        }
        CotizacionMensaje msg = new CotizacionMensaje(
                moneda, tasa, fecha, "frankfurter", Instant.now());
        String key = moneda.name();
        enviar(topic, key, msg);
        enviar(props.topics().ultima(), key, msg);
        log.info("Publicado {}={} CLP en {} y {} (fecha={})",
                moneda, tasa, topic, props.topics().ultima(), fecha);
    }

    private void enviar(String topic, String key, CotizacionMensaje msg) {
        kafka.send(topic, key, msg).whenComplete((res, ex) -> {
            if (ex != null) {
                log.error("Fallo al publicar en {} key={} (tasa={} fecha={}): {}",
                        topic, key, msg.tasaClp(), msg.fecha(), ex.getMessage(), ex);
            } else {
                log.debug("Confirmado {} key={} → partición {} offset {}",
                        topic, key, res.getRecordMetadata().partition(), res.getRecordMetadata().offset());
            }
        });
    }
}
