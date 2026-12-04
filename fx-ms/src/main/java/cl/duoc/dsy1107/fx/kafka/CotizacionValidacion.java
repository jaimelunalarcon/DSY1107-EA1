package cl.duoc.dsy1107.fx.kafka;

import cl.duoc.dsy1107.fx.dto.CotizacionMensaje;

final class CotizacionValidacion {

    private CotizacionValidacion() {
    }

    static void exigirValida(CotizacionMensaje msg) {
        if (msg == null || msg.moneda() == null || msg.fecha() == null) {
            throw new IllegalArgumentException("CotizacionMensaje incompleto");
        }
        if (msg.tasaClp() <= 0) {
            throw new IllegalArgumentException("tasaClp debe ser positiva: " + msg.tasaClp());
        }
    }
}
