package cl.duoc.dsy1107.fx.servicio;

import cl.duoc.dsy1107.fx.config.FxProperties;
import cl.duoc.dsy1107.fx.dto.MonedaFx;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.LocalDate;
import java.util.Map;

/** Fuente externa de cotizaciones (Frankfurter). Fallback mock si no hay red. */
@Component
public class FrankfurterCliente {

    private static final Logger log = LoggerFactory.getLogger(FrankfurterCliente.class);

    private final RestClient http;

    public FrankfurterCliente(FxProperties props) {
        String base = props.frankfurterBaseUrl();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        this.http = RestClient.builder().baseUrl(base).build();
    }

    public double tasaClp(MonedaFx moneda, LocalDate fecha) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = http.get()
                    .uri("/{fecha}?from={from}&to=CLP", fecha.toString(), moneda.name())
                    .retrieve()
                    .body(Map.class);
            return extraerClp(body, moneda);
        } catch (RestClientException | ClassCastException e) {
            log.warn("Frankfurter no disponible ({} {}): {} — usando mock", moneda, fecha, e.getMessage());
            return mock(moneda);
        }
    }

    private double extraerClp(Map<String, Object> body, MonedaFx moneda) {
        if (body == null) {
            return mock(moneda);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> rates = (Map<String, Object>) body.get("rates");
        if (rates == null || rates.get("CLP") == null) {
            return mock(moneda);
        }
        return ((Number) rates.get("CLP")).doubleValue();
    }

    /** Valores de referencia solo para demo offline. */
    static double mock(MonedaFx moneda) {
        return moneda == MonedaFx.USD ? 950.0 : 1030.0;
    }
}
