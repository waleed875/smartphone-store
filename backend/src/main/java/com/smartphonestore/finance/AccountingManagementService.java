package com.smartphonestore.finance;

import com.smartphonestore.audit.AuditService;
import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.*;
import java.time.*;
import java.util.*;

import static com.smartphonestore.finance.AccountingManagementDtos.*;

@Service
@Transactional(readOnly=true)
public class AccountingManagementService {
 private final JdbcTemplate db; private final AuditService audit;
 public AccountingManagementService(JdbcTemplate db,AuditService audit){this.db=db;this.audit=audit;}

 public List<ManagedAccountView> accounts(){return db.query("SELECT code,name,kind,active,system_account FROM accounts ORDER BY code",(r,n)->new ManagedAccountView(r.getString(1),r.getString(2),r.getString(3),r.getBoolean(4),r.getBoolean(5)));}

 @Transactional public ManagedAccountView createAccount(AccountCreateRequest in,AuthenticatedUser actor){
  String code=in.code().trim().toUpperCase(Locale.ROOT),name=in.name().trim(),kind=in.kind().trim().toUpperCase(Locale.ROOT);
  if(Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM accounts WHERE code=?)",Boolean.class,code)))throw conflict("ACCOUNT_EXISTS","رمز الحساب مستخدم مسبقًا.");
  db.update("INSERT INTO accounts(code,name,kind,active,system_account) VALUES (?,?,?,true,false)",code,name,kind);
  audit.log(actor.id(),"ACCOUNT_CREATE","ACCOUNT",code,null,"name="+name+";kind="+kind,null);return account(code);
 }

 @Transactional public ManagedAccountView status(String raw,AccountStatusRequest in,AuthenticatedUser actor){
  String code=raw.trim().toUpperCase(Locale.ROOT);var rows=db.queryForList("SELECT system_account FROM accounts WHERE code=? FOR UPDATE",code);if(rows.isEmpty())throw missing();
  if(Boolean.TRUE.equals(rows.getFirst().get("system_account"))&&!in.active())throw conflict("SYSTEM_ACCOUNT","لا يمكن تعطيل حساب نظام أساسي.");
  db.update("UPDATE accounts SET active=? WHERE code=?",in.active(),code);audit.log(actor.id(),"ACCOUNT_STATUS","ACCOUNT",code,null,"active="+in.active(),null);return account(code);
 }

 public List<FiscalPeriodView> periods(){return db.query("SELECT id,name,start_date,end_date,status,created_at,closed_at FROM fiscal_periods ORDER BY start_date DESC,id",(r,n)->new FiscalPeriodView(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,LocalDate.class),r.getObject(4,LocalDate.class),r.getString(5),r.getTimestamp(6).toInstant(),r.getTimestamp(7)==null?null:r.getTimestamp(7).toInstant()));}

 @Transactional public FiscalPeriodView createPeriod(FiscalPeriodCreateRequest in,AuthenticatedUser actor){
  if(in.endDate().isBefore(in.startDate()))throw invalid("INVALID_PERIOD","تاريخ نهاية الفترة يجب ألا يسبق تاريخ البداية.");
  FinanceSupport.lockText(db,"fiscal-period");Boolean overlaps=db.queryForObject("SELECT EXISTS(SELECT 1 FROM fiscal_periods WHERE start_date<=? AND end_date>=?)",Boolean.class,in.endDate(),in.startDate());if(Boolean.TRUE.equals(overlaps))throw conflict("PERIOD_OVERLAP","الفترة تتداخل مع فترة مالية موجودة.");
  UUID id=UUID.randomUUID();db.update("INSERT INTO fiscal_periods(id,name,start_date,end_date,created_by) VALUES (?,?,?,?,?)",id,in.name().trim(),in.startDate(),in.endDate(),actor.id());audit.log(actor.id(),"FISCAL_PERIOD_CREATE","FISCAL_PERIOD",id.toString(),null,in.startDate()+".."+in.endDate(),null);return period(id);
 }

 @Transactional public FiscalPeriodView closePeriod(UUID id,AuthenticatedUser actor){
  var rows=db.queryForList("SELECT status FROM fiscal_periods WHERE id=? FOR UPDATE",id);if(rows.isEmpty())throw missing();if(!"OPEN".equals(rows.getFirst().get("status")))throw conflict("PERIOD_CLOSED","الفترة مغلقة مسبقًا.");
  db.update("UPDATE fiscal_periods SET status='CLOSED',closed_by=?,closed_at=now() WHERE id=?",actor.id(),id);audit.log(actor.id(),"FISCAL_PERIOD_CLOSE","FISCAL_PERIOD",id.toString(),"OPEN","CLOSED",null);return period(id);
 }

 @Transactional public ManualJournalView createManual(UUID key,ManualJournalRequest in,AuthenticatedUser actor){
  if(key==null)throw invalid("IDEMPOTENCY_KEY_REQUIRED","مفتاح العملية مطلوب.");FinanceSupport.lock(db,"manual-journal",key);var previous=db.queryForList("SELECT id,request_hash,created_by FROM manual_journals WHERE idempotency_key=?",key);
  String hash=fingerprint(in);if(!previous.isEmpty()){var p=previous.getFirst();if(!hash.equals(p.get("request_hash"))||!actor.id().equals(p.get("created_by")))throw conflict("IDEMPOTENCY_CONFLICT","مفتاح العملية مستخدم بطلب مختلف.");return manual((UUID)p.get("id"));}
  if(Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM fiscal_periods WHERE status='CLOSED' AND ? BETWEEN start_date AND end_date)",Boolean.class,in.entryDate())))throw conflict("FISCAL_PERIOD_CLOSED","لا يمكن الترحيل داخل فترة مالية مغلقة.");
  BigDecimal dr=BigDecimal.ZERO,cr=BigDecimal.ZERO;Set<String> distinct=new HashSet<>();List<Line> lines=new ArrayList<>();
  for(var x:in.lines()){String code=x.accountCode().trim().toUpperCase(Locale.ROOT);BigDecimal d=money(x.debit()),c=money(x.credit());if((d.signum()>0)==(c.signum()>0))throw invalid("INVALID_JOURNAL_LINE","كل سطر يجب أن يحتوي مدينًا أو دائنًا فقط.");var accountRows=db.queryForList("SELECT active FROM accounts WHERE code=?",code);if(accountRows.isEmpty())throw missing();if(!Boolean.TRUE.equals(accountRows.getFirst().get("active")))throw conflict("INACTIVE_ACCOUNT","لا يمكن استخدام حساب غير نشط.");distinct.add(code);lines.add(new Line(code,d,c));dr=dr.add(d);cr=cr.add(c);}
  if(distinct.size()<2||dr.signum()<=0||dr.compareTo(cr)!=0)throw invalid("UNBALANCED_JOURNAL","إجمالي المدين يجب أن يساوي إجمالي الدائن.");
  UUID manualId=UUID.randomUUID(),entryId=UUID.randomUUID();long seq=db.queryForObject("SELECT nextval('manual_journal_number_seq')",Long.class);String number="MJ-"+String.format(Locale.ROOT,"%06d",seq);
  db.update("INSERT INTO journal_entries(id,source_type,source_id,created_by,accounting_date) VALUES (?,'MANUAL_JOURNAL',?,?,?)",entryId,manualId,actor.id(),in.entryDate());
  for(Line x:lines)db.update("INSERT INTO journal_entry_lines(id,entry_id,account_code,debit,credit) VALUES (?,?,?,?,?)",UUID.randomUUID(),entryId,x.code,x.debit,x.credit);
  db.update("INSERT INTO manual_journals(id,document_number,entry_id,entry_date,description,idempotency_key,request_hash,created_by) VALUES (?,?,?,?,?,?,?,?)",manualId,number,entryId,in.entryDate(),in.description().trim(),key,hash,actor.id());
  audit.log(actor.id(),"MANUAL_JOURNAL_CREATE","MANUAL_JOURNAL",manualId.toString(),null,"document="+number+";debit="+dr,null);return manual(manualId);
 }

 private ManagedAccountView account(String code){return db.queryForObject("SELECT code,name,kind,active,system_account FROM accounts WHERE code=?",(r,n)->new ManagedAccountView(r.getString(1),r.getString(2),r.getString(3),r.getBoolean(4),r.getBoolean(5)),code);}
 private FiscalPeriodView period(UUID id){return db.queryForObject("SELECT id,name,start_date,end_date,status,created_at,closed_at FROM fiscal_periods WHERE id=?",(r,n)->new FiscalPeriodView(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,LocalDate.class),r.getObject(4,LocalDate.class),r.getString(5),r.getTimestamp(6).toInstant(),r.getTimestamp(7)==null?null:r.getTimestamp(7).toInstant()),id);}
 private ManualJournalView manual(UUID id){return db.queryForObject("SELECT id,document_number,entry_id,entry_date,description,created_at FROM manual_journals WHERE id=?",(r,n)->new ManualJournalView(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,UUID.class),r.getObject(4,LocalDate.class),r.getString(5),r.getTimestamp(6).toInstant()),id);}
 private BigDecimal money(String raw){try{BigDecimal x=new BigDecimal(raw).setScale(4,RoundingMode.UNNECESSARY);if(x.signum()<0)throw new NumberFormatException();return x;}catch(Exception e){throw invalid("INVALID_AMOUNT","المبلغ غير صالح أو يحتوي أكثر من 4 منازل عشرية.");}}
 private String fingerprint(ManualJournalRequest in){List<String> values=new ArrayList<>();values.add(in.entryDate().toString());values.add(in.description().trim());for(var x:in.lines()){values.add(x.accountCode().trim().toUpperCase(Locale.ROOT));values.add(money(x.debit()).toPlainString());values.add(money(x.credit()).toPlainString());}return FinanceSupport.fingerprint(values.toArray(String[]::new));}
 private ApiException invalid(String code,String message){return new ApiException(HttpStatus.BAD_REQUEST,code,message);} private ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);} private ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","السجل غير موجود.");}
 private record Line(String code,BigDecimal debit,BigDecimal credit){}
}
