import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

record FixtureLedger(JdbcTemplate db, TransactionTemplate tx) {
    void transfer(boolean atomic) {
        Runnable work=()->{
            db.update("update balance set amount=amount-1 where id=1");
            throw new IllegalStateException("simulated interruption");
        };
        if(atomic)tx.executeWithoutResult(status->work.run()); else work.run();
    }

    int amount() {return db.queryForObject("select amount from balance where id=1", Integer.class);}

    void receive(boolean deduplicate) {
        if(deduplicate && db.update("insert into receipts select 42 where not exists (select 1 from receipts where id=42)")==0)
            return;
        db.update("update balance set amount=amount+1 where id=1");
    }
}
