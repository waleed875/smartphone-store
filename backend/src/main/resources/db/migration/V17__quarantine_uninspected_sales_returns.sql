-- Prior releases made serialized returns AVAILABLE immediately. Quarantine units
-- whose latest sale/return event is a return and which were never sold again.
-- Historical stock quantities and accounting entries must not be changed here.
UPDATE inventory_serial_items s
SET status='RETURNED_PENDING_INSPECTION',version=version+1
WHERE s.status='AVAILABLE'
  AND (
    SELECT sm.movement_type
    FROM stock_movements sm
    WHERE sm.serial_item_id=s.id AND sm.movement_type IN ('SALE','SALE_RETURN')
    ORDER BY sm.created_at DESC,sm.id DESC
    LIMIT 1
  )='SALE_RETURN';
