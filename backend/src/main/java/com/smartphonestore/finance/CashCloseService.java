package com.smartphonestore.finance;

import com.smartphonestore.auth.AuthenticatedUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.UUID;
import static com.smartphonestore.finance.FinanceDtos.*;

@Service
public class CashCloseService {
 private final FinanceService finance; private final JdbcTemplate db;
 public CashCloseService(FinanceService finance,JdbcTemplate db){this.finance=finance;this.db=db;}

 @Transactional
 public CashSessionView close(UUID id,CloseSessionRequest request,AuthenticatedUser actor){
  CashSessionView closed=finance.close(id,request,actor);BigDecimal variance=new BigDecimal(closed.variance());
  if(variance.signum()!=0){
   BigDecimal amount=variance.abs();UUID journal=UUID.randomUUID();
   db.update("INSERT INTO journal_entries(id,source_type,source_id,created_by) VALUES (?,'CASH_VARIANCE',?,?)",journal,id,actor.id());
   if(variance.signum()>0){
    db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'1000',?,0)",UUID.randomUUID(),journal,amount);
    db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'4190',0,?)",UUID.randomUUID(),journal,amount);
   }else{
    db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'5190',?,0)",UUID.randomUUID(),journal,amount);
    db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,'1000',0,?)",UUID.randomUUID(),journal,amount);
   }
  }
  return closed;
 }
}
