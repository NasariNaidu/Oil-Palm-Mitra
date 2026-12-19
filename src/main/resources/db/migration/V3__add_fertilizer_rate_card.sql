CREATE TABLE IF NOT EXISTS fertilizer_rate_card (
    id BIGSERIAL PRIMARY KEY,
    display_name VARCHAR(80) NOT NULL UNIQUE,
    common_name VARCHAR(40) NOT NULL,
    short_code VARCHAR(20) NOT NULL,
    bag_weight_kg NUMERIC(6,2) NOT NULL,
    society_rate_inr NUMERIC(10,2) NOT NULL,
    source_name VARCHAR(80) DEFAULT 'AP Society / RBK',
    updated_at DATE DEFAULT CURRENT_DATE
);

INSERT INTO fertilizer_rate_card (display_name, common_name, short_code, bag_weight_kg, society_rate_inr, source_name)
VALUES
    ('Super (SSP)', 'Super', 'SSP', 50.00, 450.00, 'AP Society / RBK'),
    ('Potash (MOP)', 'Potash', 'MOP', 50.00, 1700.00, 'AP Society / RBK'),
    ('Magnesium (MgSO4)', 'Magnesium', 'MgSO4', 50.00, 1200.00, 'AP Society / RBK'),
    ('Boron (Boron)', 'Boron', 'Boron', 1.00, 220.00, 'AP Society / RBK'),
    ('Urea (Urea)', 'Urea', 'Urea', 45.00, 266.50, 'AP Society / RBK')
ON CONFLICT (display_name) DO NOTHING;
