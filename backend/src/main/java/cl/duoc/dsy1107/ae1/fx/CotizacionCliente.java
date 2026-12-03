package cl.duoc.dsy1107.ae1.fx;

import cl.duoc.dsy1107.ae1.presupuestos.DecisionInvalidaException;
import cl.duoc.dsy1107.ae1.presupuestos.MonedaSolicitud;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.LocalDate;
import java.util.Map;

/**
 * Consulta fx-ms (alimentado por el stream Kafka de cotizaciones) para obtener
 * la tasa CLP de una moneda en una fecha de compra.
 */
@Component
public class CotizacionCliente {

    private static final Logger log = LoggerFactory.getLogger(CotizacionCliente.class);

    private final RestClient http;

    public CotizacionCliente(@Value("${fx.base-url:http://localhost:8083}") String baseUrl) {
        String root = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.http = RestClient.builder().baseUrl(root).build();
    }

    public double tasaClp(MonedaSolicitud moneda, LocalDate fecha) {
        if (moneda == MonedaSolicitud.CLP) {
            return 1.0;
        }
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = http.get()
                    .uri("/api/cotizaciones/{moneda}?fecha={fecha}", moneda.name(), fecha.toString())
                    .retrieve()
                    .body(Map.class);
            if (body == null || body.get("tasaClp") == null) {
                throw new DecisionInvalidaException(
                        "fx-ms no devolvió tasa para " + moneda + " en " + fecha);
            }
            return ((Number) body.get("tasaClp")).doubleValue();
        } catch (RestClientException e) {
            log.error("No se pudo consultar fx-ms ({}/{}): {}", moneda, fecha, e.getMessage());
            throw new DecisionInvalidaException(
                    "No hay cotización disponible para " + moneda + " en " + fecha
                            + ". Actualice cotizaciones en fx-ms / Kafka.");
        }
    }
}
