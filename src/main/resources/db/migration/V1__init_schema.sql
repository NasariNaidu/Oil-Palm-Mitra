CREATE TABLE farm_profile (
    id BIGSERIAL PRIMARY KEY, owner_name VARCHAR(100) NOT NULL, phone_number VARCHAR(20) UNIQUE NOT NULL,
    palm_count INT NOT NULL DEFAULT 210, area_acres DECIMAL(5,2) NOT NULL DEFAULT 2.65,
    planting_date DATE NOT NULL DEFAULT '2023-07-01', soil_type VARCHAR(50) NOT NULL DEFAULT 'BLACK_SOIL',
    irrigation_type VARCHAR(50) NOT NULL DEFAULT 'BASIN_FLOOD',
    latitude DECIMAL(9,6) NOT NULL DEFAULT 16.5960, longitude DECIMAL(9,6) NOT NULL DEFAULT 80.9380
);
CREATE TABLE fertilizer_logs (
    id BIGSERIAL PRIMARY KEY, farm_id BIGINT REFERENCES farm_profile(id), applied_date DATE NOT NULL,
    fertilizer_type VARCHAR(50) NOT NULL, bags_count DECIMAL(5,2), total_kg DECIMAL(7,2) NOT NULL,
    per_plant_grams DECIMAL(7,2) NOT NULL, cost_inr DECIMAL(10,2), notes TEXT, created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE irrigation_logs (
    id BIGSERIAL PRIMARY KEY, farm_id BIGINT REFERENCES farm_profile(id), irrigated_date DATE NOT NULL,
    source VARCHAR(50) DEFAULT 'CANAL_BORE', rainfall_mm DECIMAL(6,2) DEFAULT 0, next_due_date DATE NOT NULL
);
CREATE TABLE field_observations (
    id BIGSERIAL PRIMARY KEY, farm_id BIGINT REFERENCES farm_profile(id), observed_date DATE NOT NULL,
    observation_type VARCHAR(50), raw_input TEXT, ai_diagnosis TEXT, harvest_tons DECIMAL(6,2)
);
INSERT INTO farm_profile (owner_name, phone_number) VALUES ('Father', '919848000000');
INSERT INTO fertilizer_logs (farm_id, applied_date, fertilizer_type, bags_count, total_kg, per_plant_grams, cost_inr, notes) VALUES
(1, '2026-07-15', 'UREA', 3.0, 135.0, 642.86, 990.0, 'Pre-Aug'),
(1, '2026-07-15', 'SSP', 3.0, 150.0, 714.29, 1650.0, 'Pre-Aug'),
(1, '2026-07-15', 'AMMONIUM_SULPHATE', 3.0, 150.0, 714.29, 3300.0, 'Pre-Aug'),
(1, '2026-07-15', 'MOP', 2.0, 100.0, 476.19, 3420.0, 'Pre-Aug'),
(1, '2026-10-15', 'SSP', 6.0, 300.0, 1428.57, 3300.0, 'Post-Aug'),
(1, '2026-10-15', 'UREA', 2.0, 90.0, 428.57, 660.0, 'Post-Aug'),
(1, '2026-10-15', 'MOP', 2.0, 100.0, 476.19, 3420.0, 'Post-Aug'),
(1, '2026-10-15', 'BORON', 0.3, 14.7, 70.00, 1800.0, '70g/plant'),
(1, '2026-12-16', 'MAGNESIUM', 2.0, 100.0, 476.19, 3060.0, '2 bags @ 1530');
INSERT INTO irrigation_logs (farm_id, irrigated_date, source, next_due_date) VALUES (1, '2026-12-16', 'CANAL_BORE', '2026-12-27');
INSERT INTO field_observations (farm_id, observed_date, observation_type, raw_input, harvest_tons) VALUES (1, '2026-12-10', 'HARVEST', 'Patanjali weighbridge', 5.5);
