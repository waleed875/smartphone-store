export type CashSession={id:string;sessionNumber:string;currency:string;openingBalance:string;status:'OPEN'|'CLOSED';expectedBalance:string;countedBalance?:string;variance?:string;openingNotes:string;closingNotes?:string;openedBy:string;openedAt:string;closedBy?:string;closedAt?:string}
export type ExpenseCategory={id:string;code:string;name:string;accountCode:string;active:boolean}
export type Expense={id:string;expenseNumber:string;category:string;paymentMethod:string;currency:string;amount:string;description:string;reference:string;spentAt:string}
export type Account={code:string;name:string;kind:string}
export type TrialBalanceLine={code:string;name:string;kind:string;totalDebit:string;totalCredit:string;debitBalance:string;creditBalance:string}
export type Journal={id:string;sourceType:string;sourceId:string;debit:string;credit:string;createdAt:string}
export type LedgerLine={entryId:string;sourceType:string;sourceId:string;debit:string;credit:string;runningBalance:string;createdAt:string}
