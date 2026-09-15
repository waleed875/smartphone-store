export type Customer={id:string;code:string;name:string;phone:string;whatsapp:string;address:string;notes:string;active:boolean;version:number}
export type CustomerInput={name:string;phone:string;whatsapp:string;address:string;notes:string}
export type PaymentMethod={id:string;code:string;name:string;accountCode:string}
export type SaleLineInput={variantId:string;quantity:number;unitPrice:string;serialItemIds:string[]}
export type SalePaymentInput={paymentMethodId:string;amount:string;reference:string}
export type SaleRequest={warehouseId:string;customerId?:string;currency:string;discount:string;notes:string;lines:SaleLineInput[];payments:SalePaymentInput[]}
export type SaleResult={id:string;documentNumber:string;customerId?:string;currency:string;subtotal:string;discount:string;total:string;paid:string;balance:string;status:string}
