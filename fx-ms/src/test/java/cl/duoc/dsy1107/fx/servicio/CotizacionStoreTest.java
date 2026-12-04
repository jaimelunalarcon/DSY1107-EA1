package cl.duoc.dsy1107.fx.servicio;

import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;
import cl.duoc.dsy1107.fx.dto.MonedaFx;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CotizacionStoreTest {

    @Test
    void guardaYResuelvePorFechaExactaOAnterior() {
        CotizacionStore store = new CotizacionStore();
        LocalDate d1 = LocalDate.of(2026, 1, 10);
        LocalDate d2 = LocalDate.of(2026, 1, 12);
        store.guardar(new CotizacionMensaje(MonedaFx.USD, 900.0, d1, "test", Instant.now()));
        store.guardar(new CotizacionMensaje(MonedaFx.USD, 950.0, d2, "test", Instant.now()));

        assertEquals(950.0, store.porFecha(MonedaFx.USD, d2).orElseThrow().tasaClp());
        assertEquals(900.0, store.porFecha(MonedaFx.USD, LocalDate.of(2026, 1, 11)).orElseThrow().tasaClp());
        assertTrue(store.ultima(MonedaFx.USD).isPresent());

        store.limpiar();
        assertTrue(store.porFecha(MonedaFx.USD, d2).isEmpty());
        assertTrue(store.ultima(MonedaFx.USD).isEmpty());
    }
}
