CREATE TABLE IF NOT EXISTS whatsapp_draft_sessions (
    phone_number VARCHAR(32) PRIMARY KEY,
    step VARCHAR(32) NOT NULL,
    pending_fertilizer VARCHAR(80),
    selected_fertilizer VARCHAR(80),
    rate_per_unit NUMERIC(10,2) DEFAULT 0,
    qty NUMERIC(10,2) DEFAULT 0,
    unit VARCHAR(16) DEFAULT 'BAG',
    entry_date DATE,
    date_is_stale BOOLEAN DEFAULT FALSE,
    expires_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() + INTERVAL '24 hours'),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

ALTER TABLE IF EXISTS fertilizer_logs
    ADD COLUMN IF NOT EXISTS unit VARCHAR(16) DEFAULT 'BAG',
    ADD COLUMN IF NOT EXISTS date_is_stale BOOLEAN DEFAULT FALSE;
