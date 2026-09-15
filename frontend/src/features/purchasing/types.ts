export type Supplier = {
  id: string; code: string; name: string; contactName: string; phone: string;
  email: string; address: string; notes: string; active: boolean; version: number
}
export type SupplierInput = Pick<Supplier,'name'|'contactName'|'phone'|'email'|'address'|'notes'>
export type DraftHeader = {
  id: string; documentNumber: string; supplierId: string; supplierName: string; supplierInvoice: string;
  warehouseId: string; warehouseName: string; documentDate: string; currency: string; status: 'DRAFT'|'CANCELLED'|'RECEIVED';
  subtotal: string; discount: string; total: string; notes: string; cancelReason: string|null; version: number
}
export type DraftLine = {
  id: string; variantId: string; description: string; sku: string; tracking: 'SERIALIZED'|'QUANTITY';
  quantity: number; unitCost: string; lineTotal: string
}
export type Draft = {header: DraftHeader; lines: DraftLine[]}
export type EditLine = {variantId: string; description: string; sku: string; tracking: string; quantity: string; unitCost: string}
export type DraftInput = {
  supplierId: string; supplierInvoice: string; warehouseId: string; documentDate: string;
  currency: string; discount: string; notes: string;
  lines: {variantId: string; quantity: number; unitCost: string}[]
}
