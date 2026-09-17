package com.smartphonestore.finance;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import static com.smartphonestore.finance.AccountingDtos.*;
import static com.smartphonestore.finance.FinanceSupport.missing;

@Service
@Transactional(readOnly=true)
public class AccountingQueryService {
 private final JdbcTemplate db;
 public AccountingQueryService(JdbcTemplate db){this.db=db;}

 public JournalDetailView journal(UUID id){
  var rows=db.queryForList("SELECT id,source_type,source_id,created_at FROM journal_entries WHERE id=?",id);
  if(rows.isEmpty())throw missing();
  var row=rows.getFirst();
  var lines=db.query("SELECT l.account_code,a.name,l.debit,l.credit FROM journal_entry_lines l JOIN accounts a ON a.code=l.account_code WHERE l.entry_id=? ORDER BY l.id",(r,n)->new JournalLineView(r.getString(1),r.getString(2),r.getBigDecimal(3).toPlainString(),r.getBigDecimal(4).toPlainString()),id);
  var totals=db.queryForMap("SELECT coalesce(sum(debit),0) debit,coalesce(sum(credit),0) credit FROM journal_entry_lines WHERE entry_id=?",id);
  return new JournalDetailView((UUID)row.get("id"),(String)row.get("source_type"),(UUID)row.get("source_id"),((java.math.BigDecimal)totals.get("debit")).toPlainString(),((java.math.BigDecimal)totals.get("credit")).toPlainString(),((java.sql.Timestamp)row.get("created_at")).toInstant(),lines);
 }
}
