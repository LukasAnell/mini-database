package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Checks that SELECT ... WHERE gives the same rows with and without an index,
 * and that Table.findRows really uses the index when it can.
 */
public class IndexedWhereTest {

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
        students.addRow(new Row(List.of(4, "Diana", 2.8)));
        students.addRow(new Row(List.of(5, "Eve", 3.4)));
        parser = new QueryParser();
    }

    private List<String> names(String query) {
        List<String> result = new ArrayList<>();
        for (Row row : parser.execute(query, students).getRows()) {
            result.add((String) row.getValue(0));
        }
        return result;
    }

    @Test
    void testHashIndexEqualsMatchesScan() {
        String query = "SELECT name FROM students WHERE id = 3";
        List<String> scan = names(query);

        students.createIndex("id", IndexType.HASH);

        assertEquals(scan, names(query));
        assertEquals(List.of("Carol"), names(query));
    }

    @Test
    void testTreeIndexRangesMatchScan() {
        String greater = "SELECT name FROM students WHERE gpa > 3.4";
        String less = "SELECT name FROM students WHERE gpa < 3.4";
        String equal = "SELECT name FROM students WHERE gpa = 3.4";
        List<String> scanGreater = names(greater);
        List<String> scanLess = names(less);
        List<String> scanEqual = names(equal);

        students.createIndex("gpa", IndexType.TREE);

        // the bounds are strict: 3.4 itself is not in > or <
        assertEquals(List.of("Alice", "Carol"), scanGreater);
        assertEquals(List.of("Diana"), scanLess);
        // TREE range results come in key order (3.7 before 3.9), scan in table order
        assertEquals(List.of("Carol", "Alice"), names(greater));
        assertEquals(scanLess, names(less));
        assertEquals(scanEqual, names(equal));
    }

    @Test
    void testAndWithIndexedSideStillAppliesOtherSide() {
        students.createIndex("gpa", IndexType.TREE);

        assertEquals(
            List.of("Carol"),
            names("SELECT name FROM students WHERE gpa > 3.4 AND id = 3")
        );
        assertEquals(
            List.of(),
            names("SELECT name FROM students WHERE gpa > 3.4 AND name = Bob")
        );
    }

    @Test
    void testOrAndNotFallBackToScan() {
        students.createIndex("id", IndexType.HASH);

        assertEquals(
            List.of("Alice", "Bob"),
            names("SELECT name FROM students WHERE id = 1 OR id = 2")
        );
        assertEquals(
            List.of("Alice", "Bob", "Diana", "Eve"),
            names("SELECT name FROM students WHERE NOT id = 3")
        );
    }

    @Test
    void testHashIndexIgnoredForRange() {
        students.createIndex("id", IndexType.HASH);

        assertEquals(
            List.of("Diana", "Eve"),
            names("SELECT name FROM students WHERE id > 3")
        );
    }

    @Test
    void testIndexActuallyUsed() {
        students.createIndex("id", IndexType.HASH);

        // change the row list behind the table's back without rebuilding: a scan would see
        // the extra row, the (now stale) index does not
        students.getRows().add(new Row(List.of(3, "Ghost", 1.0)));

        assertEquals(
            List.of("Carol"),
            names("SELECT name FROM students WHERE id = 3")
        );

        students.rebuildIndexes();
        assertEquals(
            List.of("Carol", "Ghost"),
            names("SELECT name FROM students WHERE id = 3")
        );
    }

    @Test
    void testIndexStaysCorrectAfterInsertUpdateDelete() {
        students.createIndex("id", IndexType.HASH);
        students.createIndex("gpa", IndexType.TREE);

        parser.execute("INSERT INTO students VALUES 6, Frank, 3.95", students);
        parser.execute("UPDATE students SET gpa = 1.0 WHERE id = 1", students);
        parser.execute("DELETE FROM students WHERE id = 3", students);

        assertEquals(
            List.of("Frank"),
            names("SELECT name FROM students WHERE gpa > 3.5")
        );
        assertEquals(
            List.of("Alice"),
            names("SELECT name FROM students WHERE gpa < 2")
        );
        assertEquals(
            List.of(),
            names("SELECT name FROM students WHERE id = 3")
        );
    }

    @Test
    void testIntegerInDoubleColumnIndexesAsDouble() {
        Table prices = new Table(
            "prices",
            List.of(
                new Column("item", DataType.STRING),
                new Column("cost", DataType.DOUBLE)
            )
        );
        prices.addRow(new Row(List.of("a", 3)));
        prices.addRow(new Row(List.of("b", 2.5)));

        prices.createIndex("cost", IndexType.TREE);
        // used to throw ClassCastException (Integer vs Double)
        prices.addRow(new Row(List.of("c", 4)));
        prices.rebuildIndexes();

        assertEquals(
            2,
            parser.execute("SELECT item FROM prices WHERE cost > 2.9", prices)
                .getRows()
                .size()
        );

        prices.createIndex("cost", IndexType.HASH);
        assertEquals(
            1,
            parser.execute("SELECT item FROM prices WHERE cost = 3", prices)
                .getRows()
                .size()
        );
    }

    @Test
    void testBadNumberStillReportedWithIndex() {
        students.createIndex("id", IndexType.HASH);

        assertThrows(NumberFormatException.class, () ->
            parser.execute("SELECT name FROM students WHERE id = abc", students)
        );
    }
}
