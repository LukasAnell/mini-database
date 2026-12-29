package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class TableIndexTest {

    private Table students;
    private QueryParser parser;

    @BeforeEach
    void setUp() {
        List<Column> columns = List.of(
            new Column("id", DataType.INTEGER),
            new Column("name", DataType.STRING),
            new Column("gpa", DataType.DOUBLE)
        );
        students = new Table("students", columns);
        students.addRow(new Row(List.of(1, "Alice", 3.9)));
        students.addRow(new Row(List.of(2, "Bob", 3.4)));
        students.addRow(new Row(List.of(3, "Carol", 3.7)));
        parser = new QueryParser();
    }

    // --- creating and dropping ---

    @Test
    void testCreateHashIndexBuildsFromExistingRows() {
        students.createIndex("id", IndexType.HASH);
        assertEquals(1, students.getHashIndex("id").lookup(2).size());
        assertNull(students.getTreeIndex("id"));
    }

    @Test
    void testCreateTreeIndexBuildsFromExistingRows() {
        students.createIndex("gpa", IndexType.TREE);
        assertEquals(2, students.getTreeIndex("gpa").lookupRange(3.5, 4.0).size());
        assertNull(students.getHashIndex("gpa"));
    }

    @Test
    void testCreateIndexOnUnknownColumnThrows() {
        assertThrows(IllegalArgumentException.class, () ->
            students.createIndex("missing", IndexType.HASH)
        );
        assertTrue(students.getIndexDefinitions().isEmpty());
    }

    @Test
    void testCreateIndexAgainReplacesTheFirst() {
        students.createIndex("id", IndexType.HASH);
        students.createIndex("id", IndexType.TREE);
        assertNull(students.getHashIndex("id"));
        assertNotNull(students.getTreeIndex("id"));
        assertEquals(
            Map.of("id", IndexType.TREE),
            students.getIndexDefinitions()
        );
    }

    @Test
    void testDropIndex() {
        students.createIndex("id", IndexType.HASH);
        students.dropIndex("id");
        assertNull(students.getHashIndex("id"));
        assertTrue(students.getIndexDefinitions().isEmpty());
    }

    @Test
    void testIndexDefinitionsKeepCreationOrder() {
        students.createIndex("name", IndexType.HASH);
        students.createIndex("id", IndexType.TREE);
        assertEquals(
            List.of("name", "id"),
            List.copyOf(students.getIndexDefinitions().keySet())
        );
    }

    // --- staying in sync ---

    @Test
    void testAddRowUpdatesIndexes() {
        students.createIndex("id", IndexType.HASH);
        students.createIndex("gpa", IndexType.TREE);
        students.addRow(new Row(List.of(4, "Dave", 2.9)));
        assertEquals(1, students.getHashIndex("id").lookup(4).size());
        assertEquals(1, students.getTreeIndex("gpa").lookup(2.9).size());
    }

    @Test
    void testInsertQueryUpdatesIndex() {
        students.createIndex("id", IndexType.HASH);
        parser.execute("INSERT INTO students VALUES 4, Dave, 2.9", students);
        assertEquals(1, students.getHashIndex("id").lookup(4).size());
    }

    @Test
    void testDeleteQueryUpdatesIndex() {
        students.createIndex("id", IndexType.HASH);
        parser.execute("DELETE FROM students WHERE id = 2", students);
        assertEquals(0, students.getHashIndex("id").lookup(2).size());
        assertEquals(1, students.getHashIndex("id").lookup(1).size());
    }

    @Test
    void testUpdateQueryUpdatesIndex() {
        students.createIndex("name", IndexType.HASH);
        parser.execute(
            "UPDATE students SET name = Zed WHERE id = 1",
            students
        );
        assertEquals(0, students.getHashIndex("name").lookup("Alice").size());
        assertEquals(1, students.getHashIndex("name").lookup("Zed").size());
        // the indexed row must be the row that is actually in the table
        assertSame(
            students.getRows().get(0),
            students.getHashIndex("name").lookup("Zed").get(0)
        );
    }

    @Test
    void testRollbackRestoresIndex() {
        students.createIndex("id", IndexType.HASH);
        Transaction tx = new Transaction(students);
        tx.executeQuery("DELETE FROM students WHERE id = 1", parser);
        assertEquals(0, students.getHashIndex("id").lookup(1).size());

        tx.rollback();
        assertEquals(1, students.getHashIndex("id").lookup(1).size());
    }

    @Test
    void testSetRowsRebuildsIndexes() {
        students.createIndex("id", IndexType.TREE);
        students.setRows(List.of(new Row(List.of(9, "Zoe", 3.0))));
        assertEquals(0, students.getTreeIndex("id").lookup(1).size());
        assertEquals(1, students.getTreeIndex("id").lookup(9).size());
    }

    @Test
    void testRebuildIndexesAfterDirectRowListChange() {
        students.createIndex("id", IndexType.HASH);
        students.getRows().remove(0);
        students.rebuildIndexes();
        assertEquals(0, students.getHashIndex("id").lookup(1).size());
    }
}
