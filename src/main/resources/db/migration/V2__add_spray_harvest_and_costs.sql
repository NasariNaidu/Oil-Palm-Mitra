ALTER TABLE fertilizer_logs
ADD COLUMN IF NOT EXISTS cost_inr NUMERIC(10,2) DEFAULT 0;

CREATE TABLE IF NOT EXISTS spray_logs (
    id BIGSERIAL PRIMARY KEY,
    applied_date DATE NOT NULL,
    chemical_name VARCHAR(120) NOT NULL,
    dose VARCHAR(80),
    target_pest VARCHAR(120),
    cost_inr NUMERIC(10,2) DEFAULT 0,
    notes TEXT,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS harvest_logs (
    id BIGSERIAL PRIMARY KEY,
    harvest_date DATE NOT NULL,
    bunches_count INT,
    weight_tonnes NUMERIC(8,3) NOT NULL,
    rate_per_tonne NUMERIC(10,2) NOT NULL,
    revenue_inr NUMERIC(12,2) GENERATED ALWAYS AS (weight_tonnes * rate_per_tonne) STORED,
    factory_name VARCHAR(100) DEFAULT 'Patanjali Food & Herbals',
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
