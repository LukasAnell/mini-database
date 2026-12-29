package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class IndexQueryTest {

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
        parser = new QueryParser();
    }

    @Test
    void testCreateHashIndex() {
        QueryResult result = parser.execute(
            "CREATE INDEX ON id USING HASH",
            students
        );

        assertEquals(IndexType.HASH, students.getIndexDefinitions().get("id"));
        assertEquals(1, students.getHashIndex("id").lookup(2).size());
        assertEquals("HASH index created on id", result.getMessage());
        assertTrue(result.getRows().isEmpty());
    }

    @Test
    void testCreateTreeIndexIsCaseInsensitiveForKeywords() {
        parser.execute("create index on gpa using tree", students);

        assertEquals(IndexType.TREE, students.getIndexDefinitions().get("gpa"));
        assertEquals(1, students.getTreeIndex("gpa").lookup(3.9).size());
    }

    @Test
    void testCreateIndexAgainReplacesIt() {
        parser.execute("CREATE INDEX ON id USING HASH", students);
        parser.execute("CREATE INDEX ON id USING TREE", students);

        assertEquals(IndexType.TREE, students.getIndexDefinitions().get("id"));
        assertNull(students.getHashIndex("id"));
    }

    @Test
    void testCreateIndexErrors() {
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("CREATE INDEX ON missing USING HASH", students)
        );
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("CREATE INDEX ON id USING BTREE", students)
        );
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("CREATE INDEX ON id", students)
        );
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("CREATE TABLE foo", students)
        );
        assertTrue(students.getIndexDefinitions().isEmpty());
    }

    @Test
    void testDropIndex() {
        parser.execute("CREATE INDEX ON id USING HASH", students);

        QueryResult result = parser.execute("DROP INDEX ON id", students);

        assertTrue(students.getIndexDefinitions().isEmpty());
        assertNull(students.getHashIndex("id"));
        assertEquals("Index dropped on id", result.getMessage());
    }

    @Test
    void testDropIndexErrors() {
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("DROP INDEX ON id", students)
        );
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("DROP INDEX id", students)
        );
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("DROP TABLE students", students)
        );
    }

    @Test
    void testIndexCreatedByQueryIsUsedBySelect() {
        parser.execute("CREATE INDEX ON gpa USING TREE", students);

        assertEquals(
            1,
            parser.execute("SELECT name FROM students WHERE gpa > 3.5", students)
                .getRows()
                .size()
        );
    }
}
