-- Run in InsForge after confirming public.orders and package_schema.packages exist.
-- Links each order to at most one manually weighed shipment package.
BEGIN;

ALTER TABLE package_schema.packages
    ADD COLUMN IF NOT EXISTS order_id UUID;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'packages_order_id_fkey'
          AND conrelid = 'package_schema.packages'::regclass
    ) THEN
        ALTER TABLE package_schema.packages
            ADD CONSTRAINT packages_order_id_fkey
            FOREIGN KEY (order_id) REFERENCES public.orders(id);
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uq_packages_order_id
    ON package_schema.packages(order_id)
    WHERE order_id IS NOT NULL;

COMMIT;
