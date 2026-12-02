-- MPS OF: tarjetas por entrega, cada detalle sigue correspondiendo a una sola OF.
ALTER TABLE productos ADD COLUMN tiempo_dias_fabricacion_of INTEGER NULL;
ALTER TABLE productos ADD CONSTRAINT chk_semi_plazo_of
    CHECK (tiempo_dias_fabricacion_of IS NULL OR (tipo_producto = 'S' AND tiempo_dias_fabricacion_of >= 0));

ALTER TABLE mps_fabricacion_semanal
    ADD COLUMN modelo_programacion VARCHAR(30) NOT NULL DEFAULT 'LEGADO_INICIO',
    ADD CONSTRAINT chk_mps_of_modelo CHECK (modelo_programacion IN ('LEGADO_INICIO', 'LOTES_ENTREGA'));

CREATE TABLE mps_fabricacion_item (
    id BIGSERIAL PRIMARY KEY,
    mps_id BIGINT NOT NULL REFERENCES mps_fabricacion_semanal(id),
    semiterminado_id VARCHAR(255) NOT NULL REFERENCES productos(producto_id),
    semiterminado_nombre VARCHAR(200) NOT NULL,
    unidad_medida VARCHAR(20) NOT NULL,
    fecha_entrega DATE NOT NULL,
    lote_size_aplicado NUMERIC(18,4) NOT NULL CHECK (lote_size_aplicado > 0),
    tiempo_dias_fabricacion_aplicado INTEGER NOT NULL CHECK (tiempo_dias_fabricacion_aplicado >= 0),
    numero_lotes INTEGER NOT NULL CHECK (numero_lotes >= 0 AND numero_lotes <= 1000),
    cantidad_total NUMERIC(18,4) NOT NULL CHECK (cantidad_total >= 0),
    observaciones VARCHAR(2000),
    posicion INTEGER NOT NULL,
    estado VARCHAR(20) NOT NULL DEFAULT 'ACTIVO' CHECK (estado IN ('ACTIVO','CANCELADO')),
    -- NULL en canceladas permite conservar su historia; TRUE identifica la tarjeta activa.
    clave_activa BOOLEAN GENERATED ALWAYS AS (CASE WHEN estado = 'ACTIVO' THEN TRUE ELSE NULL END) STORED,
    CONSTRAINT uk_mps_of_item_padre UNIQUE (id, mps_id),
    -- Un intercambio de días puede ocupar temporalmente una clave que otra tarjeta abandona.
    -- Se valida el resultado de la transacción, sin estados ni fechas ficticios en las entidades.
    CONSTRAINT uk_mps_of_item_activo UNIQUE (mps_id, semiterminado_id, fecha_entrega, clave_activa)
        DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT chk_mps_of_item_entrega CHECK (EXTRACT(ISODOW FROM fecha_entrega) BETWEEN 1 AND 6),
    CONSTRAINT chk_mps_of_item_total CHECK (cantidad_total = numero_lotes * lote_size_aplicado),
    CONSTRAINT chk_mps_of_item_activo CHECK (estado <> 'ACTIVO' OR numero_lotes > 0)
);
ALTER TABLE mps_fabricacion_detalle
    ADD COLUMN item_id BIGINT NULL,
    ADD COLUMN lote_ordinal INTEGER NULL,
    ADD CONSTRAINT fk_mps_of_detalle_item FOREIGN KEY(item_id,mps_id) REFERENCES mps_fabricacion_item(id,mps_id),
    ADD CONSTRAINT chk_mps_of_detalle_ordinal CHECK (
        (item_id IS NULL AND lote_ordinal IS NULL) OR (item_id IS NOT NULL AND lote_ordinal IS NOT NULL AND lote_ordinal > 0)),
    ADD CONSTRAINT uk_mps_of_detalle_ordinal UNIQUE(item_id,lote_ordinal);

-- Adopción autorizada: recrear vacíos solamente los borradores sin ninguna OF vinculada.
CREATE TEMP TABLE mps_of_borradores_reinicio ON COMMIT DROP AS
    SELECT m.id FROM mps_fabricacion_semanal m
    WHERE m.estado = 'BORRADOR' AND m.modelo_programacion = 'LEGADO_INICIO'
      AND NOT EXISTS (SELECT 1 FROM mps_fabricacion_detalle d JOIN orden_fabricacion o
          ON o.mps_fabricacion_detalle_id = d.id WHERE d.mps_id = m.id);
DELETE FROM mps_fabricacion_observacion WHERE mps_id IN (SELECT id FROM mps_of_borradores_reinicio);
DELETE FROM mps_fabricacion_detalle WHERE mps_id IN (SELECT id FROM mps_of_borradores_reinicio);
UPDATE mps_fabricacion_semanal SET modelo_programacion = 'LOTES_ENTREGA',
    version = version + 1, revision_numero = revision_numero + 1,
    aprobado_por_username = NULL, fecha_aprobacion = NULL, emitido_por_username = NULL, fecha_emision = NULL,
    actualizado_en = CURRENT_TIMESTAMP, actualizado_por = 'SYSTEM_MIGRACION_MPS_OF'
    WHERE id IN (SELECT id FROM mps_of_borradores_reinicio);
ALTER TABLE mps_fabricacion_semanal ALTER COLUMN modelo_programacion SET DEFAULT 'LOTES_ENTREGA';
DO $$ BEGIN
    IF EXISTS (SELECT 1 FROM mps_fabricacion_semanal WHERE estado='BORRADOR' AND modelo_programacion='LEGADO_INICIO') THEN
        RAISE NOTICE 'MPS OF: se conservaron borradores con OF vinculadas; requieren revisión, no fueron reiniciados.';
    END IF;
END $$;
