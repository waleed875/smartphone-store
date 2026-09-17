package com.smartphonestore.finance;

import com.smartphonestore.catalog.CatalogDtos.Page;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

import static com.smartphonestore.finance.FinanceDtos.*;
import static com.smartphonestore.finance.FinanceSupport.*;

@Service
@Transactional(readOnly = true)
public class AccountingQueryService {
 private static final Set<String> SOURCES=Set.of("OPENING_STOCK","PURCHASE_RECEIPT","SUPPLIER_PAYMENT","PURCHASE_RETURN","SALE","CUSTOMER_PAYMENT","SALE_RETURN","EXPENSE","CASH_ADJUSTMENT","CASH_VARIANCE");
 private final JdbcTemplate db;
 public AccountingQueryService(JdbcTemplate db){this.db=db;}

 public Page<JournalView> journals(int page,int size,String sourceType,LocalDate from,LocalDate to){
  page(page,size);
  String source=sourceType==null?"":sourceType.strip().toUpperCase(Locale.ROOT);
  if(!source.isEmpty()&&!SOURCES.contains(source))throw invalid("INVALID_JOURNAL_SOURCE");
  if(from!=null&&to!=null&&from.isAfter(to))throw invalid("INVALID_DATE_RANGE");

  StringBuilder where=new StringBuilder(" WHERE 1=1");
  List<Object> args=new ArrayList<>();
  if(!source.isEmpty()){where.append(" AND j.source_type=?");args.add(source);}
  if(from!=null){where.append(" AND j.created_at>=?");args.add(Timestamp.from(from.atStartOfDay().toInstant(ZoneOffset.UTC)));}
  if(to!=null){where.append(" AND j.created_at<?");args.add(Timestamp.from(to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC)));}

  Long count=db.queryForObject("SELECT count(*) FROM journal_entries j"+where,Long.class,args.toArray());
  List<Object> rowArgs=new ArrayList<>(args);rowArgs.add(size);rowArgs.add(page*size);
  var rows=db.query("SELECT j.id,j.source_type,j.source_id,coalesce(sum(l.debit),0),coalesce(sum(l.credit),0),j.created_at FROM journal_entries j LEFT JOIN journal_entry_lines l ON l.entry_id=j.id"+where+" GROUP BY j.id,j.source_type,j.source_id,j.created_at ORDER BY j.created_at DESC,j.id LIMIT ? OFFSET ?",
      (r,n)->new JournalView(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,UUID.class),r.getBigDecimal(4).toPlainString(),r.getBigDecimal(5).toPlainString(),r.getTimestamp(6).toInstant()),rowArgs.toArray());
  return new Page<>(rows,count==null?0:count,page,size);
 }

 public JournalDetailView journal(UUID id){
  var rows=db.queryForList("SELECT j.id,j.source_type,j.source_id,u.display_name,j.created_at,coalesce(sum(l.debit),0) debit,coalesce(sum(l.credit),0) credit FROM journal_entries j JOIN app_users u ON u.id=j.created_by LEFT JOIN journal_entry_lines l ON l.entry_id=j.id WHERE j.id=? GROUP BY j.id,j.source_type,j.source_id,u.display_name,j.created_at",id);
  if(rows.isEmpty())throw missing();
  var row=rows.getFirst();
  var lines=db.query("SELECT l.account_code,a.name,l.debit,l.credit FROM journal_entry_lines l JOIN accounts a ON a.code=l.account_code WHERE l.entry_id=? ORDER BY l.id",
      (r,n)->new JournalLineView(r.getString(1),r.getString(2),r.getBigDecimal(3).toPlainString(),r.getBigDecimal(4).toPlainString()),id);
  return new JournalDetailView((UUID)row.get("id"),(String)row.get("source_type"),(UUID)row.get("source_id"),(String)row.get("display_name"),((Timestamp)row.get("created_at")).toInstant(),((java.math.BigDecimal)row.get("debit")).toPlainString(),((java.math.BigDecimal)row.get("credit")).toPlainString(),lines);
 }

 private void page(int page,int size){if(page<0||page>100000||size<1||size>100)throw invalid("INVALID_PAGE");}
}
