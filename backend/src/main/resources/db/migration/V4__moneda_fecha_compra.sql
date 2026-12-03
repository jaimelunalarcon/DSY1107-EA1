-- EP5: moneda de la solicitud y fecha de la compra (p. ej. viático en USD/EUR).
ALTER TABLE solicitud_presupuesto
    ADD COLUMN moneda VARCHAR(3) NOT NULL DEFAULT 'CLP';

ALTER TABLE solicitud_presupuesto
    ADD COLUMN fecha_compra DATE;

ALTER TABLE solicitud_presupuesto
    ADD COLUMN monto_clp INTEGER;

UPDATE solicitud_presupuesto
SET fecha_compra = CAST(creado_en AS DATE)
WHERE fecha_compra IS NULL;

UPDATE solicitud_presupuesto
SET monto_clp = monto
WHERE moneda = 'CLP' AND monto_clp IS NULL;

ALTER TABLE solicitud_presupuesto
    ALTER COLUMN fecha_compra SET NOT NULL;

ALTER TABLE solicitud_presupuesto
    ADD CONSTRAINT moneda_valida CHECK (moneda IN ('CLP', 'USD', 'EUR'));
