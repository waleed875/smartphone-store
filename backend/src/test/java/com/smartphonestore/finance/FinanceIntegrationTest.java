package com.smartphonestore.finance;

import com.smartphonestore.auth.AuthenticatedUser;
import com.smartphonestore.common.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static com.smartphonestore.finance.FinanceDtos.*;
import static com.smartphonestore.finance.AccountingManagementDtos.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
class FinanceIntegrationTest {
 @DynamicPropertySource static void db(DynamicPropertyRegistry r){r.add("spring.datasource.url",()->System.getenv("TEST_DB_URL"));r.add("spring.datasource.username",()->System.getenv().getOrDefault("TEST_DB_USERNAME","postgres"));r.add("spring.datasource.password",()->System.getenv().getOrDefault("TEST_DB_PASSWORD","postgres"));}
 @Autowired com.smartphonestore.reports.ReportService reports; @Autowired com.smartphonestore.settings.StoreSettingsService storeSettings; @Autowired FinanceService finance; @Autowired AccountingQueryService accountingQuery; @Autowired AccountingManagementService accountingManagement; @Autowired JdbcTemplate jdbc;
 AuthenticatedUser actor; UUID cash,category;
 @BeforeEach void setup(){UUID preferredId=UUID.nameUUIDFromBytes("finance-test-actor".getBytes(StandardCharsets.UTF_8));jdbc.update("INSERT INTO app_users(id,username,display_name,password_hash,active) VALUES (?,?,?,?,true) ON CONFLICT (username) DO NOTHING",preferredId,"finance-test-actor","Finance Test Actor","test-only");UUID userId=jdbc.queryForObject("SELECT id FROM app_users WHERE username='finance-test-actor'",UUID.class);actor=new AuthenticatedUser(userId,"finance-test-actor","Finance Test Actor",Set.of());cash=jdbc.queryForObject("SELECT id FROM payment_methods WHERE code='CASH'",UUID.class);category=jdbc.queryForObject("SELECT id FROM expense_categories WHERE code='GENERAL'",UUID.class);}
 String currency(){String letters="ABCDEFGHIJKLMNOPQRSTUVWXYZ";for(int tries=0;tries<100;tries++){String c=""+letters.charAt(ThreadLocalRandom.current().nextInt(26))+letters.charAt(ThreadLocalRandom.current().nextInt(26))+letters.charAt(ThreadLocalRandom.current().nextInt(26));if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM cash_sessions WHERE currency=? AND status='OPEN')",Boolean.class,c)))return c;}throw new IllegalStateException();}
 LocalDate unusedDate(){for(int i=0;i<100;i++){LocalDate d=LocalDate.of(2100+ThreadLocalRandom.current().nextInt(500),1,1).plusDays(ThreadLocalRandom.current().nextInt(300));if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM fiscal_periods WHERE ? BETWEEN start_date AND end_date)",Boolean.class,d)))return d;}throw new IllegalStateException();}

 @Test void expenseOnlyPeriodReportsNegativeProfitAfterExpenses(){
  String c=currency();Instant start=Instant.now().minus(1,ChronoUnit.MINUTES);
  finance.open(UUID.randomUUID(),new OpenSessionRequest(c,new BigDecimal("100"),""),actor);
  finance.createExpense(UUID.randomUUID(),new ExpenseRequest(category,cash,c,new BigDecimal("17.2500"),"Verified expense",""),actor);
  var result=reports.profit(start,Instant.now().plus(1,ChronoUnit.MINUTES)).stream()
      .filter(x->c.equals(x.currency())).findFirst().orElseThrow();
  assertEquals(0,new BigDecimal("17.2500").compareTo(new BigDecimal(result.operatingExpenses())));
  assertEquals(0,new BigDecimal("-17.2500").compareTo(new BigDecimal(result.profitAfterExpenses())));
  assertEquals(0,new BigDecimal(result.grossProfit()).compareTo(BigDecimal.ZERO));
 }

 @Test void postedEntriesLockStoreBaseCurrency(){
  var original=storeSettings.get();
  String next="USD".equals(original.currency())?"EUR":"USD";
  String c=currency();
  finance.open(UUID.randomUUID(),new OpenSessionRequest(c,new BigDecimal("100"),""),actor);
  finance.createExpense(UUID.randomUUID(),new ExpenseRequest(category,cash,c,new BigDecimal("5"),"Currency lock case",""),actor);
  var proposed=new com.smartphonestore.settings.StoreSettingsDtos.UpdateStoreSettingsRequest(
      original.storeName(),original.storePhone(),original.storeAddress(),next,
      original.receiptFooter(),original.receiptPaperWidth(),original.autoPrintReceipt(),
      original.defaultWarehouseId(),original.defaultWarrantyDays(),original.allowCreditSales(),
      original.backupRetentionDays());
  var err=assertThrows(ApiException.class,()->storeSettings.update(proposed,actor.id(),null));
  assertEquals("STORE_CURRENCY_LOCKED",err.getCode());
  assertEquals(original.currency(),storeSettings.get().currency());
 }

 @Test void cashExpenseRequiresOpenSession(){String c=currency();var e=assertThrows(ApiException.class,()->finance.createExpense(UUID.randomUUID(),new ExpenseRequest(category,cash,c,new BigDecimal("20"),"Rent",""),actor));assertEquals("CASH_SESSION_REQUIRED",e.getCode());}

 @Test void sessionExpenseAdjustmentAndCloseReconcile(){String c=currency();UUID openKey=UUID.randomUUID();var session=finance.open(openKey,new OpenSessionRequest(c,new BigDecimal("100"),"start"),actor);assertEquals("100.0000",session.expectedBalance());assertEquals(session.id(),finance.open(openKey,new OpenSessionRequest(c,new BigDecimal("100"),"start"),actor).id());
  var expense=finance.createExpense(UUID.randomUUID(),new ExpenseRequest(category,cash,c,new BigDecimal("20"),"Utilities","R-1"),actor);assertEquals("20.0000",expense.amount());assertEquals("80.0000",finance.openSession(c).expectedBalance());
  var add=finance.adjust(session.id(),UUID.randomUUID(),new CashAdjustmentRequest("IN",new BigDecimal("10"),"owner float"),actor);assertEquals("10.0000",add.amount());finance.adjust(session.id(),UUID.randomUUID(),new CashAdjustmentRequest("OUT",new BigDecimal("5"),"owner draw"),actor);assertEquals("85.0000",finance.openSession(c).expectedBalance());
  var closed=finance.close(session.id(),new CloseSessionRequest(new BigDecimal("84"),"counted"),actor);assertEquals("CLOSED",closed.status());assertEquals("85.0000",closed.expectedBalance());assertEquals("-1.0000",closed.variance());assertNull(finance.openSession(c));
  var ex=assertThrows(ApiException.class,()->finance.adjust(session.id(),UUID.randomUUID(),new CashAdjustmentRequest("IN",BigDecimal.ONE,"late"),actor));assertEquals("CASH_SESSION_NOT_OPEN",ex.getCode());}

 @Test void expenseAndCashAdjustmentJournalsAreBalanced(){String c=currency();var s=finance.open(UUID.randomUUID(),new OpenSessionRequest(c,new BigDecimal("50"),""),actor);var e=finance.createExpense(UUID.randomUUID(),new ExpenseRequest(category,cash,c,new BigDecimal("12.5"),"Cleaning",""),actor);var a=finance.adjust(s.id(),UUID.randomUUID(),new CashAdjustmentRequest("IN",new BigDecimal("7.5"),"float"),actor);for(UUID source:List.of(e.id(),a.id())){UUID j=jdbc.queryForObject("SELECT id FROM journal_entries WHERE source_id=?",UUID.class,source);assertEquals(0,jdbc.queryForObject("SELECT sum(debit)-sum(credit) FROM journal_entry_lines WHERE entry_id=?",BigDecimal.class,j).signum());}}

 @Test void journalDetailReturnsBalancedLines(){String c=currency();finance.open(UUID.randomUUID(),new OpenSessionRequest(c,new BigDecimal("100"),""),actor);var expense=finance.createExpense(UUID.randomUUID(),new ExpenseRequest(category,cash,c,new BigDecimal("15"),"Detail test",""),actor);UUID journalId=jdbc.queryForObject("SELECT id FROM journal_entries WHERE source_id=?",UUID.class,expense.id());var detail=accountingQuery.journal(journalId);assertEquals("EXPENSE",detail.sourceType());assertEquals(expense.id(),detail.sourceId());assertEquals(2,detail.lines().size());assertEquals(new BigDecimal(detail.debit()),new BigDecimal(detail.credit()));}

 @Test void expenseIdempotencyRejectsDifferentPayload(){String c=currency();finance.open(UUID.randomUUID(),new OpenSessionRequest(c,new BigDecimal("100"),""),actor);UUID key=UUID.randomUUID();var one=finance.createExpense(key,new ExpenseRequest(category,cash,c,new BigDecimal("10"),"One",""),actor);var same=finance.createExpense(key,new ExpenseRequest(category,cash,c,new BigDecimal("10"),"One",""),actor);assertEquals(one.id(),same.id());var err=assertThrows(ApiException.class,()->finance.createExpense(key,new ExpenseRequest(category,cash,c,new BigDecimal("11"),"Other",""),actor));assertEquals("IDEMPOTENCY_CONFLICT",err.getCode());}

 @Test void manualJournalPostsBalancedEntryAndIsIdempotent(){LocalDate date=unusedDate();var request=new ManualJournalRequest(date,"Manual balance",List.of(new ManualJournalLineRequest("1000","25.0000","0"),new ManualJournalLineRequest("3010","0","25.0000")));UUID key=UUID.randomUUID();var one=accountingManagement.createManual(key,request,actor);var same=accountingManagement.createManual(key,request,actor);assertEquals(one.id(),same.id());var detail=accountingQuery.journal(one.entryId());assertEquals("MANUAL_JOURNAL",detail.sourceType());assertEquals(new BigDecimal(detail.debit()),new BigDecimal(detail.credit()));assertEquals(date,jdbc.queryForObject("SELECT accounting_date FROM journal_entries WHERE id=?",LocalDate.class,one.entryId()));}

 @Test void manualJournalRejectsUnbalancedEntry(){LocalDate date=unusedDate();var request=new ManualJournalRequest(date,"Bad balance",List.of(new ManualJournalLineRequest("1000","25.0000","0"),new ManualJournalLineRequest("3010","0","20.0000")));var error=assertThrows(ApiException.class,()->accountingManagement.createManual(UUID.randomUUID(),request,actor));assertEquals("UNBALANCED_JOURNAL",error.getCode());}

 @Test void closedFiscalPeriodBlocksManualPosting(){LocalDate date=unusedDate();var period=accountingManagement.createPeriod(new FiscalPeriodCreateRequest("Closed test "+UUID.randomUUID(),date,date.plusDays(5)),actor);accountingManagement.closePeriod(period.id(),actor);var request=new ManualJournalRequest(date.plusDays(1),"Blocked",List.of(new ManualJournalLineRequest("1000","10.0000","0"),new ManualJournalLineRequest("3010","0","10.0000")));var error=assertThrows(ApiException.class,()->accountingManagement.createManual(UUID.randomUUID(),request,actor));assertEquals("FISCAL_PERIOD_CLOSED",error.getCode());}

 @Test void trialBalanceStaysBalanced(){var lines=finance.trialBalance();BigDecimal dr=lines.stream().map(x->new BigDecimal(x.totalDebit())).reduce(BigDecimal.ZERO,BigDecimal::add);BigDecimal cr=lines.stream().map(x->new BigDecimal(x.totalCredit())).reduce(BigDecimal.ZERO,BigDecimal::add);assertEquals(0,dr.compareTo(cr));}
}
