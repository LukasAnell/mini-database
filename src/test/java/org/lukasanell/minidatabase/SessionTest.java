package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class SessionTest {

    private Database database;
    private Table students;
    private Table enrollments;
    private Session session;

    @BeforeEach
    void setUp() {
        students = new Table(
            "students",
            List.of(
                new Column("id", DataType.INTEGER),
                new Column("name", DataType.STRING),
                new Column("gpa", DataType.DOUBLE)
            )
        );
        students.addRow(new Row(List.of(1, "Alice", 3.9)));
        students.addRow(new Row(List.of(2, "Bob", 3.4)));

        enrollments = new Table(
            "enrollments",
            List.of(
                new Column("student_id", DataType.INTEGER),
                new Column("course", DataType.STRING)
            )
        );
        enrollments.addRow(new Row(List.of(1, "Math")));

        database = new Database();
        database.addTable(students);
        database.addTable(enrollments);
        session = new Session(database);
    }

    // --- transactions ---

    @Test
    void testRollbackUndoesChangesToEveryTable() {
        session.execute("BEGIN");
        session.execute("INSERT INTO students VALUES 3, Carol, 3.7");
        session.execute("DELETE FROM enrollments");
        session.execute("UPDATE students SET gpa = 1.0 WHERE id = 1");
        assertEquals(3, students.getRows().size());
        assertEquals(0, enrollments.getRows().size());

        session.execute("ROLLBACK");

        assertEquals(2, students.getRows().size());
        assertEquals(1, enrollments.getRows().size());
        assertEquals(3.9, students.getRows().get(0).getValue(2));
        assertFalse(session.isInTransaction());
    }

    @Test
    void testCommitKeepsChanges() {
        session.execute("begin");
        session.execute("DELETE FROM students WHERE id = 1");
        session.execute("commit");

        assertEquals(1, students.getRows().size());
        assertFalse(session.isInTransaction());
        assertThrows(IllegalArgumentException.class, () ->
            session.execute("ROLLBACK")
        );
        assertEquals(1, students.getRows().size());
    }

    @Test
    void testRollbackRebuildsIndexes() {
        session.execute("CREATE INDEX ON students.id USING HASH");
        session.execute("BEGIN");
        session.execute("DELETE FROM students WHERE id = 1");
        assertEquals(0, students.getHashIndex("id").lookup(1).size());

        session.execute("ROLLBACK");

        assertEquals(1, students.getHashIndex("id").lookup(1).size());
    }

    @Test
    void testRollbackUndoesCreateIndex() {
        session.execute("BEGIN");
        session.execute("CREATE INDEX ON students.id USING HASH");
        assertNotNull(students.getHashIndex("id"));

        session.execute("ROLLBACK");

        assertNull(students.getHashIndex("id"));
    }

    @Test
    void testTransactionStateErrors() {
        assertThrows(IllegalArgumentException.class, () ->
            session.execute("COMMIT")
        );
        assertThrows(IllegalArgumentException.class, () ->
            session.execute("ROLLBACK")
        );

        session.execute("BEGIN");
        assertTrue(session.isInTransaction());
        assertThrows(IllegalArgumentException.class, () ->
            session.execute("BEGIN")
        );
        assertThrows(IllegalArgumentException.class, () ->
            session.execute("COMMIT now")
        );
    }

    @Test
    void testOrdinaryQueriesStillWork() {
        QueryResult result = session.execute(
            "SELECT * FROM students WHERE id = 2"
        );

        assertEquals(1, result.getRows().size());
        assertThrows(IllegalArgumentException.class, () ->
            session.execute("FROBNICATE")
        );
    }

    // --- SAVE / LOAD ---

    @Test
    void testSaveThenLoadRoundTrip(@TempDir Path dir) {
        String path = dir.resolve("students.csv").toString();
        session.execute("CREATE INDEX ON students.name USING HASH");

        QueryResult saved = session.execute("SAVE students " + path);
        assertEquals("Saved students to " + path + " (2 row(s))", saved.getMessage());
        assertTrue(Files.exists(Path.of(path)));

        session.execute("DELETE FROM students");
        assertEquals(0, students.getRows().size());

        QueryResult loaded = session.execute("LOAD students " + path);
        assertEquals("Loaded students from " + path + " (2 row(s))", loaded.getMessage());

        // LOAD replaced the table object, so look it up again
        Table reloaded = database.getTable("students");
        assertEquals(2, reloaded.getRows().size());
        assertEquals(IndexType.HASH, reloaded.getIndexDefinitions().get("name"));
        assertEquals(
            1,
            session.execute("SELECT * FROM students WHERE name = Bob")
                .getRows()
                .size()
        );
    }

    @Test
    void testLoadCanCreateANewTable(@TempDir Path dir) {
        String path = dir.resolve("copy.csv").toString();
        session.execute("SAVE students " + path);

        session.execute("LOAD backup " + path);

        assertEquals(2, database.getTable("backup").getRows().size());
        assertEquals(3, database.getTables().size());
    }

    @Test
    void testSaveAndLoadErrors(@TempDir Path dir) {
        String missing = dir.resolve("missing.csv").toString();

        assertThrows(IllegalArgumentException.class, () ->
            session.execute("SAVE nope " + missing)
        );
        assertThrows(IllegalArgumentException.class, () ->
            session.execute("SAVE students")
        );
        assertThrows(IllegalArgumentException.class, () ->
            session.execute("LOAD students")
        );
        assertThrows(IllegalArgumentException.class, () ->
            session.execute("LOAD students " + missing)
        );
        // the failed LOAD left the table alone
        assertSame(students, database.getTable("students"));
        assertEquals(2, students.getRows().size());
    }

    @Test
    void testLoadNotAllowedDuringTransaction(@TempDir Path dir) {
        String path = dir.resolve("students.csv").toString();
        session.execute("SAVE students " + path);

        session.execute("BEGIN");
        assertThrows(IllegalArgumentException.class, () ->
            session.execute("LOAD students " + path)
        );
        session.execute("ROLLBACK");
    }
}
