CREATE TABLE IF NOT EXISTS farmers (
  id BIGSERIAL PRIMARY KEY,
  wa_phone VARCHAR(20) UNIQUE NOT NULL,
  full_name VARCHAR(120),
  preferred_lang VARCHAR(10) NOT NULL DEFAULT 'te',
  reg_state VARCHAR(24) NOT NULL DEFAULT 'REG_NAME',
  reg_completed BOOLEAN NOT NULL DEFAULT FALSE,
  draft_plot_name VARCHAR(120),
  draft_plant_count INT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE IF NOT EXISTS farm_plots (
  id BIGSERIAL PRIMARY KEY,
  farmer_id BIGINT NOT NULL REFERENCES farmers(id) ON DELETE CASCADE,
  plot_name VARCHAR(120) NOT NULL DEFAULT 'Main Plot',
  plant_count INT NOT NULL,
  planted_month DATE NOT NULL,
  water_source VARCHAR(32),
  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_farm_plots_farmer_id ON farm_plots(farmer_id);
