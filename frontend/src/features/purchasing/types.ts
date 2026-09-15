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
export type SupplierBalance = {currency:string;balance:string}
export type PaymentMethod = {id:string;code:string;name:string;accountCode:string}
export type SupplierStatementEntry = {id:string;sourceType:'PURCHASE_RECEIPT'|'SUPPLIER_PAYMENT'|'PURCHASE_RETURN';sourceId:string;debit:string;credit:string;currency:string;createdAt:string;balance:string}
export type SupplierPaymentResult = {id:string;paymentNumber:string;supplierId:string;currency:string;amount:string;paymentMethod:string;paidAt:string}
export type ReceiptSerial = {id:string;imei1?:string;imei2?:string;serialNumber?:string;status:string}
export type ReceiptLineView = {id:string;variantId:string;description:string;tracking:'SERIALIZED'|'QUANTITY';quantity:number;returnedQuantity:number;netTotal:string;serials:ReceiptSerial[]}
export type ReceiptDetail = {id:string;receiptNumber:string;draftId:string;supplierId:string;supplierName:string;warehouseId:string;warehouseName:string;total:string;currency:string;lines:ReceiptLineView[]}
export type PurchaseReturnResult = {id:string;returnNumber:string;receiptId:string;total:string;currency:string;status:string}
