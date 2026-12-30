package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Checks that DELETE ... WHERE and UPDATE ... WHERE leave the table in the same
 * state with and without an index, and that the indexes stay in sync afterwards.
 */
public class IndexedWriteTest {

    private final QueryParser parser = new QueryParser();

    private Table newStudents(IndexType type, String indexedColumn) {
        Table students = new Table(
            "students",
            List.of(
                new Column("id", DataType.INTEGER),
                new Column("name", DataType.STRING),
                new Column("gpa", DataType.DOUBLE)
            )
        );
        students.addRow(new Row(List.of(1, "Alice", 3.9)));
        students.addRow(new Row(List.of(2, "Bob", 3.4)));
        students.addRow(new Row(List.of(3, "Carol", 3.7)));
        students.addRow(new Row(List.of(4, "Bob", 2.8)));
        students.addRow(new Row(List.of(5, "Eve", 3.4)));
        if (type != null) {
            students.createIndex(indexedColumn, type);
        }
        return students;
    }

    private List<List<Object>> contents(Table table) {
        List<List<Object>> result = new ArrayList<>();
        for (Row row : table.getRows()) {
            result.add(new ArrayList<>(row.getValues()));
        }
        return result;
    }

    // run the query on an unindexed table and on tables with each index type;
    // all must end up identical, and the message must match
    private void assertSameWithAndWithoutIndex(
        String query,
        String indexedColumn
    ) {
        Table plain = newStudents(null, null);
        String expectedMessage = parser.execute(query, plain).getMessage();

        for (IndexType type : IndexType.values()) {
            Table indexed = newStudents(type, indexedColumn);
            assertEquals(
                expectedMessage,
                parser.execute(query, indexed).getMessage(),
                type + " index, " + query
            );
            assertEquals(
                contents(plain),
                contents(indexed),
                type + " index, " + query
            );
        }
    }

    @Test
    void testDeleteEqualsMatchesScan() {
        assertSameWithAndWithoutIndex("DELETE FROM students WHERE id = 3", "id");
        assertSameWithAndWithoutIndex(
            "DELETE FROM students WHERE name = Bob",
            "name"
        );
    }

    @Test
    void testDeleteRangeMatchesScan() {
        assertSameWithAndWithoutIndex(
            "DELETE FROM students WHERE gpa > 3.4",
            "gpa"
        );
        assertSameWithAndWithoutIndex("DELETE FROM students WHERE id < 3", "id");
    }

    @Test
    void testDeleteWithAndOrNotMatchesScan() {
        assertSameWithAndWithoutIndex(
            "DELETE FROM students WHERE name = Bob AND gpa < 3.0",
            "name"
        );
        assertSameWithAndWithoutIndex(
            "DELETE FROM students WHERE id = 1 OR id = 5",
            "id"
        );
        assertSameWithAndWithoutIndex(
            "DELETE FROM students WHERE NOT id = 2",
            "id"
        );
    }

    @Test
    void testDeleteKeepsTableOrderForTreeRange() {
        Table students = newStudents(IndexType.TREE, "gpa");

        parser.execute("DELETE FROM students WHERE gpa > 3.5", students);

        // the TREE range comes back in key order, but the table keeps its own
        assertEquals(
            List.of(
                List.<Object>of(2, "Bob", 3.4),
                List.<Object>of(4, "Bob", 2.8),
                List.<Object>of(5, "Eve", 3.4)
            ),
            contents(students)
        );
    }

    @Test
    void testDeleteOnlyRemovesMatchingRowsAmongEqualOnes() {
        Table students = newStudents(IndexType.HASH, "name");
        students.addRow(new Row(List.of(2, "Bob", 3.4))); // equal to row 2

        QueryResult result = parser.execute(
            "DELETE FROM students WHERE id = 2 AND gpa = 3.4",
            students
        );

        assertEquals("2 row(s) deleted", result.getMessage());
        assertEquals(4, students.getRows().size());
    }

    @Test
    void testDeleteWithoutWhereAndWithNoMatch() {
        Table students = newStudents(IndexType.HASH, "id");
        assertEquals(
            "0 row(s) deleted",
            parser.execute("DELETE FROM students WHERE id = 99", students)
                .getMessage()
        );
        assertEquals(5, students.getRows().size());

        assertEquals(
            "5 row(s) deleted",
            parser.execute("DELETE FROM students", students).getMessage()
        );
        assertTrue(students.getRows().isEmpty());
    }

    @Test
    void testDeleteKeepsIndexInSync() {
        Table students = newStudents(IndexType.HASH, "id");

        parser.execute("DELETE FROM students WHERE id = 3", students);

        assertEquals(0, students.getHashIndex("id").lookup(3).size());
        assertEquals(1, students.getHashIndex("id").lookup(4).size());
    }

    @Test
    void testUpdateEqualsMatchesScan() {
        assertSameWithAndWithoutIndex(
            "UPDATE students SET gpa = 1.0 WHERE id = 3",
            "id"
        );
        assertSameWithAndWithoutIndex(
            "UPDATE students SET gpa = 4.0 WHERE name = Bob",
            "name"
        );
    }

    @Test
    void testUpdateRangeAndCompoundMatchesScan() {
        assertSameWithAndWithoutIndex(
            "UPDATE students SET name = Zed WHERE gpa > 3.4",
            "gpa"
        );
        assertSameWithAndWithoutIndex(
            "UPDATE students SET name = Zed WHERE id = 1 OR id = 5",
            "id"
        );
        assertSameWithAndWithoutIndex(
            "UPDATE students SET name = Zed WHERE NOT id = 2",
            "id"
        );
    }

    @Test
    void testUpdateWithoutWhereUpdatesEveryRow() {
        assertSameWithAndWithoutIndex("UPDATE students SET gpa = 4.0", "id");
    }

    @Test
    void testUpdateOfIndexedColumnKeepsIndexInSync() {
        Table students = newStudents(IndexType.HASH, "name");

        parser.execute("UPDATE students SET name = Zed WHERE id = 3", students);

        assertEquals(0, students.getHashIndex("name").lookup("Carol").size());
        assertEquals(1, students.getHashIndex("name").lookup("Zed").size());
        assertEquals(
            List.of(1),
            names(students, "SELECT id FROM students WHERE name = Alice")
        );
    }

    private List<Object> names(Table table, String query) {
        List<Object> result = new ArrayList<>();
        for (Row row : parser.execute(query, table).getRows()) {
            result.add(row.getValue(0));
        }
        return result;
    }
}
