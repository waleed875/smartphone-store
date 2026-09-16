CREATE TABLE store_settings (
 id SMALLINT PRIMARY KEY DEFAULT 1 CHECK (id = 1),
 store_name VARCHAR(160) NOT NULL CHECK (btrim(store_name) <> ''),
 store_phone VARCHAR(40),
 store_address VARCHAR(300),
 currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
 receipt_footer VARCHAR(500) NOT NULL CHECK (btrim(receipt_footer) <> ''),
 receipt_paper_width SMALLINT NOT NULL DEFAULT 80 CHECK (receipt_paper_width IN (58,80)),
 auto_print_receipt BOOLEAN NOT NULL DEFAULT false,
 default_warehouse_id UUID REFERENCES warehouses(id) ON DELETE SET NULL,
 default_warranty_days INTEGER NOT NULL DEFAULT 0 CHECK (default_warranty_days BETWEEN 0 AND 3650),
 allow_credit_sales BOOLEAN NOT NULL DEFAULT true,
 backup_retention_days INTEGER NOT NULL DEFAULT 30 CHECK (backup_retention_days BETWEEN 1 AND 3650),
 updated_by UUID REFERENCES app_users(id) ON DELETE SET NULL,
 updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

INSERT INTO store_settings(
 id,store_name,store_phone,store_address,currency,receipt_footer,receipt_paper_width,
 auto_print_receipt,default_warranty_days,allow_credit_sales,backup_retention_days
) VALUES (
 1,'متجر الهواتف الذكية',NULL,NULL,'USD','شكرًا لتسوقكم معنا',80,
 false,0,true,30
);
