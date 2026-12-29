package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

public class DatabaseTransactionTest {

    private Database databaseWithOneRow() {
        Table t = new Table("t", List.of(new Column("x", DataType.INTEGER)));
        t.addRow(new Row(List.of(1)));
        Database db = new Database();
        db.addTable(t);
        return db;
    }

    @Test
    void testRollbackRestoresRows() {
        Database db = databaseWithOneRow();
        DatabaseTransaction tx = new DatabaseTransaction(db);

        new QueryParser().execute("INSERT INTO t VALUES 2", db);
        assertEquals(2, db.getTable("t").getRows().size());

        tx.rollback();
        assertEquals(1, db.getTable("t").getRows().size());
        assertTrue(tx.isFinished());
    }

    @Test
    void testCommitKeepsRowsAndEndsTransaction() {
        Database db = databaseWithOneRow();
        DatabaseTransaction tx = new DatabaseTransaction(db);

        new QueryParser().execute("INSERT INTO t VALUES 2", db);
        tx.commit();

        assertEquals(2, db.getTable("t").getRows().size());
        assertThrows(IllegalStateException.class, tx::commit);
        assertThrows(IllegalStateException.class, tx::rollback);
    }

    @Test
    void testPutTableReplaces() {
        Database db = databaseWithOneRow();
        Table replacement = new Table(
            "t",
            List.of(new Column("y", DataType.STRING))
        );

        db.putTable(replacement);

        assertSame(replacement, db.getTable("t"));
        assertEquals(1, db.getTables().size());
    }
}
