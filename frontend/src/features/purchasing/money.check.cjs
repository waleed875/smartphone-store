// Usage: node money.check.cjs /absolute/path/to/compiled/money.js
const assert=require('node:assert/strict');
const path=require('node:path');
if(!process.argv[2])throw new Error('Pass the compiled money.js path. See docs/PHASE_3A.md.');
const {money4,quantity,format4,totals,digits}=require(path.resolve(process.argv[2]));
let count=0;
function eq(a,b){assert.deepEqual(a,b);count++;}
function bad(fn){assert.throws(fn);count++;}
eq(digits('\u0661\u0662\u066b\u0665\u0660'),'12.50');
eq(digits('\u06f1\u06f2\u06f3'),'123');
eq(money4('0.1'),1000n);
eq(money4(' 12.50 '),125000n);
eq(money4('99999999999999.9999'),999999999999999999n);
eq(money4('\u0660\u066b\u0660\u0660\u0660\u0661'),1n);
eq(format4(370367n),'37.0367');
eq(format4(10000n),'1');
eq(format4(0n),'0');
eq(quantity('\u0661\u0660'),10);
eq(quantity('1000000'),1000000);
eq(totals([{quantity:'3',unitCost:'0.1'}],'0'),{subtotal:'0.3',discount:'0',total:'0.3'});
eq(totals([{quantity:'3',unitCost:'12.3456'}],'0.0001').total,'37.0367');
eq(totals([{quantity:'1',unitCost:'10'}],'10').total,'0');
for(const value of ['-1','0.00001','1e3','NaN','Infinity','','100000000000000','1,000','  ', '1.'])bad(()=>money4(value));
bad(()=>money4('0',false));
for(const value of ['0','-1','1000001','1.5','1e2'])bad(()=>quantity(value));
bad(()=>totals([], '0'));
bad(()=>totals(Array.from({length:101},()=>({quantity:'1',unitCost:'1'})),'0'));
bad(()=>totals([{quantity:'1',unitCost:'10'}],'10.0001'));
bad(()=>totals([{quantity:'2',unitCost:'99999999999999.9999'}],'0'));
eq(totals(Array.from({length:100},()=>({quantity:'1',unitCost:'0.01'})),'0').total,'1');
console.log(`PASS: ${count} exact-money and Arabic-input checks.`);
