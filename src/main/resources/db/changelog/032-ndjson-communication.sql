ALTER TABLE communication_instances DROP CONSTRAINT ck_communication_instances_type;
ALTER TABLE communication_instances ADD CONSTRAINT ck_communication_instances_type
    CHECK (type IN ('APRS_IS','KISS_TCP','KISS_SERIAL','TNC2_TCP','TNC2_SERIAL','KENWOOD_SERIAL','NDJSON'));
ALTER TABLE communication_instances ADD COLUMN server_url VARCHAR(255);
ALTER TABLE communication_instances ADD COLUMN source_id VARCHAR(255);
ALTER TABLE communication_instances ADD COLUMN api_key VARCHAR(255);
ALTER TABLE station_packets DROP CONSTRAINT packet_direction_valid;
ALTER TABLE station_packets ADD CONSTRAINT packet_direction_valid CHECK (direction IN ('RX','TX','RP'));
CREATE TABLE ndjson_transmissions (
    request_id VARCHAR(128) PRIMARY KEY, instance_id UUID NOT NULL,
    endpoint VARCHAR(512) NOT NULL, packet_hash VARCHAR(64) NOT NULL,
    state VARCHAR(20) NOT NULL, created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    FOREIGN KEY (instance_id) REFERENCES communication_instances(id) ON DELETE CASCADE
);
CREATE INDEX idx_ndjson_transmissions_instance ON ndjson_transmissions(instance_id, updated_at);
