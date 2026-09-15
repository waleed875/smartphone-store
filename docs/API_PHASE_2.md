# Implemented API - v0.2

All routes below require `Authorization: Bearer <access-token>`. Prefix: `/api/v1`.
Existing auth routes are documented in the foundation source. The JSON error contract
is `{code,message,timestamp,fieldErrors?}`. Money is returned as decimal strings.

| Method | Path | Permission |
|---|---|---|
| GET | /catalog/masters | PRODUCT_VIEW or INVENTORY_VIEW |
| POST | /catalog/masters/{brands,categories,warehouses} | PRODUCT_CREATE |
| GET | /catalog/products | PRODUCT_VIEW |
| POST | /catalog/products | PRODUCT_CREATE |
| POST | /catalog/products/{id}/variants | PRODUCT_CREATE |
| GET | /catalog/variants?q=&page=0&size=25 | PRODUCT_VIEW |
| GET | /catalog/variants/{id} | PRODUCT_VIEW |
| PUT | /catalog/variants/{id} | PRODUCT_EDIT |
| POST | /catalog/variants/{id}/barcodes | PRODUCT_EDIT |
| GET | /catalog/lookup?code=... | PRODUCT_VIEW |
| GET | /inventory/summary | INVENTORY_VIEW |
| GET | /inventory/balances?q=&page=0&size=25 | INVENTORY_VIEW |
| GET | /inventory/serials?q=&page=0&size=25 | INVENTORY_VIEW |
| GET | /inventory/movements?page=0&size=25 | INVENTORY_VIEW |
| POST | /inventory/opening | INVENTORY_OPENING and PRODUCT_VIEW_COST |

Read costs require PRODUCT_VIEW_COST in addition to the read permission. Costs are not
included in responses for callers lacking that permission, including summary valuations.

## Opening accessory stock

`POST /api/v1/inventory/opening`, with an `Idempotency-Key` header containing a UUID:

```json
{
  "variantId": "<existing variant UUID>",
  "warehouseId": "<existing warehouse UUID>",
  "quantity": 10,
  "unitCost": "12.5000",
  "note": "Opening physical count",
  "serials": []
}
```

## Opening serialized stock

```json
{
  "variantId": "<existing SERIALIZED variant UUID>",
  "warehouseId": "<existing warehouse UUID>",
  "quantity": 1,
  "unitCost": null,
  "note": "Opening physical count",
  "serials": [{
    "imei1": "490154203237518",
    "imei2": null,
    "serialNumber": "TEST-SERIAL-001",
    "cost": "80.0000"
  }]
}
```

The sample IMEI is test data, not an assertion about a real device's ownership.
Quantity must equal serial count. A repeated request by the same user with the same key
and body returns the original batch. Reusing a key with another body/user returns 409.
The fingerprint is based on the validated request representation, so keep request values
and decimal formatting unchanged when retrying after an uncertain network response.

## Failure semantics

- 400: invalid input/IMEI, serial count mismatch, missing identifier or invalid cost.
- 401: missing or expired authentication.
- 403: missing permission.
- 404: missing catalog or warehouse resource.
- 409: duplicate data, stale variant version, conflicting key or already-opened stock.

All errors roll back the opening operation. No HTTP route deletes financial rows.
The movement reference is the full opening UUID in the API; its short UI display is only
a convenience, not an official sales or tax invoice number.
