-- Incremento de roles sobre el corte consolidado V137. No modifica la raiz ni datos historicos.
ALTER TABLE ruta_proceso_cat_version ADD COLUMN roles_schema_version INTEGER NULL,
    ADD CONSTRAINT chk_ruta_roles_schema CHECK (roles_schema_version IS NULL OR roles_schema_version = 1);

CREATE TABLE ruta_proceso_node_semiterminado_producido (
    node_id BIGINT NOT NULL REFERENCES ruta_proceso_node(id) ON DELETE CASCADE,
    producto_id VARCHAR(255) NOT NULL REFERENCES productos(producto_id) ON DELETE RESTRICT,
    PRIMARY KEY (node_id, producto_id)
);
CREATE INDEX idx_ruta_node_semi_producido_producto ON ruta_proceso_node_semiterminado_producido(producto_id);

ALTER TABLE ordenes_produccion ADD COLUMN configuracion_ruta_op_json TEXT NULL;
COMMENT ON COLUMN ordenes_produccion.configuracion_ruta_op_json IS
    'Decision por nodo y evidencias de la regla de roles congeladas antes del primer persist de la OP; NULL conserva legados.';
