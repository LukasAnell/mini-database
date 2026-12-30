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
    void testRollbackUndoesCreateIndex() {
        Database db = databaseWithOneRow();
        DatabaseTransaction tx = new DatabaseTransaction(db);

        new QueryParser().execute("CREATE INDEX ON t.x USING HASH", db);
        assertNotNull(db.getTable("t").getHashIndex("x"));

        tx.rollback();

        assertTrue(db.getTable("t").getIndexDefinitions().isEmpty());
        assertNull(db.getTable("t").getHashIndex("x"));
    }

    @Test
    void testRollbackUndoesDropIndex() {
        Database db = databaseWithOneRow();
        db.getTable("t").createIndex("x", IndexType.TREE);
        DatabaseTransaction tx = new DatabaseTransaction(db);

        new QueryParser().execute("DROP INDEX ON t.x", db);
        assertTrue(db.getTable("t").getIndexDefinitions().isEmpty());

        tx.rollback();

        assertEquals(
            IndexType.TREE,
            db.getTable("t").getIndexDefinitions().get("x")
        );
        assertEquals(1, db.getTable("t").getTreeIndex("x").lookup(1).size());
    }

    @Test
    void testRollbackRestoresReplacedIndexType() {
        Database db = databaseWithOneRow();
        db.getTable("t").createIndex("x", IndexType.HASH);
        DatabaseTransaction tx = new DatabaseTransaction(db);

        new QueryParser().execute("CREATE INDEX ON t.x USING TREE", db);
        assertNull(db.getTable("t").getHashIndex("x"));

        tx.rollback();

        assertNull(db.getTable("t").getTreeIndex("x"));
        assertEquals(1, db.getTable("t").getHashIndex("x").lookup(1).size());
    }

    @Test
    void testCommitKeepsIndexChanges() {
        Database db = databaseWithOneRow();
        DatabaseTransaction tx = new DatabaseTransaction(db);

        new QueryParser().execute("CREATE INDEX ON t.x USING HASH", db);
        tx.commit();

        assertNotNull(db.getTable("t").getHashIndex("x"));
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
