import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Fixed local fixtures, separate from frozen AI benchmark scores. */
public class GuardrailControls {
    static void check(boolean ok,String name) {
        if(!ok)throw new AssertionError(name);
        System.out.println("PASS "+name);
    }
    public static void main(String[] args) throws Exception {
        var config=new DataSourceProperties();
        config.setUrl("jdbc:h2:mem:pilot_fixture;DB_CLOSE_DELAY=-1");
        var ds=new DriverManagerDataSource(config.getUrl());
        var db=new JdbcTemplate(ds);
        var ledger=new FixtureLedger(db,new TransactionTemplate(new DataSourceTransactionManager(ds)));
        db.execute("create table balance(id int primary key,amount int check(amount>=0))");
        db.execute("create table receipts(id int primary key)");
        db.update("insert into balance values (1,100)");
        for(boolean atomic:new boolean[]{false,true}){
            db.update("update balance set amount=100");
            try{ledger.transfer(atomic);throw new AssertionError();}
            catch(IllegalStateException expected){check(ledger.amount()==(atomic?100:99),atomic?"rollback preserved":"missing rollback reproduced");}
        }
        try{db.update("insert into balance values (1,10)");throw new AssertionError();}
        catch(DuplicateKeyException expected){check(ledger.amount()==100,"duplicate primary key refused");}
        for(boolean dedup:new boolean[]{false,true}){
            db.update("update balance set amount=100");
            ledger.receive(dedup);ledger.receive(dedup);
            check(ledger.amount()==(dedup?101:102),dedup?"replayed event ignored":"duplicate processing reproduced");
        }
        var readers=new CyclicBarrier(2);
        var value=new AtomicInteger();
        Runnable stale=()->{
            int prior=value.get();
            try{readers.await(5,TimeUnit.SECONDS);}catch(Exception e){throw new IllegalStateException(e);}
            value.set(prior+1);
        };
        try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(stale);var b=pool.submit(stale);
            a.get();b.get();
            check(value.get()==1,"lost update reproduced");
            value.set(0);
            var c=pool.submit(value::incrementAndGet);var d=pool.submit(value::incrementAndGet);
            c.get();d.get();
            check(value.get()==2,"atomic counter control");
        }
        var gate=AuthorityAuthorizationManager.<String>hasAuthority("read");
        var reader=new TestingAuthenticationToken("reader",null,"read");
        var other=new TestingAuthenticationToken("other",null,"unrelated");
        check(gate.authorize(()->reader,"fixture").isGranted(),"authorized reader");
        check(!gate.authorize(()->other,"fixture").isGranted(),"missing authority rejected");
        check(!new TestingAuthenticationToken("anonymous",null).isAuthenticated(),"unauthenticated identity");
        var env=new org.springframework.core.env.StandardEnvironment();
        try{env.getRequiredProperty("pilot.fixture.missing.required.test.value");throw new AssertionError();}
        catch(IllegalStateException expected){check(true,"absent required setting refused");}
    }
}
