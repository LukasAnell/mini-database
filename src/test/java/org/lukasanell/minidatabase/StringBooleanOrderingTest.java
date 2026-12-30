package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class StringBooleanOrderingTest {

    private Table students;
    private QueryParser parser;

    @BeforeEach
    void setUp() {
        List<Column> columns = List.of(
            new Column("name", DataType.STRING),
            new Column("enrolled", DataType.BOOLEAN)
        );
        students = new Table("students", columns);
        students.addRow(new Row(List.of("Alice", true)));
        students.addRow(new Row(List.of("Bob", false)));
        students.addRow(new Row(List.of("Carol", true)));
        students.addRow(new Row(List.of("Diana", false)));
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
    void testStringGreaterThanIsAlphabetical() {
        assertEquals(
            List.of("Carol", "Diana"),
            names("SELECT name FROM students WHERE name > Bob")
        );
    }

    @Test
    void testStringLessThanIsAlphabetical() {
        assertEquals(
            List.of("Alice"),
            names("SELECT name FROM students WHERE name < Bob")
        );
    }

    @Test
    void testStringEqualsStillWorks() {
        assertEquals(
            List.of("Bob"),
            names("SELECT name FROM students WHERE name = Bob")
        );
    }

    @Test
    void testTreeIndexOnStringMatchesScan() {
        String greater = "SELECT name FROM students WHERE name > Bob";
        String less = "SELECT name FROM students WHERE name < Carol";
        List<String> scanGreater = names(greater);
        List<String> scanLess = names(less);

        students.createIndex("name", IndexType.TREE);

        assertEquals(scanGreater, names(greater));
        assertEquals(scanLess, names(less));
        assertEquals(List.of("Carol", "Diana"), names(greater));
        assertEquals(List.of("Alice", "Bob"), names(less));
    }

    @Test
    void testBooleanOrderingIsRejected() {
        assertThrows(IllegalArgumentException.class, () ->
            names("SELECT name FROM students WHERE enrolled > false")
        );
        assertThrows(IllegalArgumentException.class, () ->
            names("SELECT name FROM students WHERE enrolled < true")
        );
    }

    @Test
    void testBooleanOrderingIsRejectedWithTreeIndex() {
        students.createIndex("enrolled", IndexType.TREE);

        assertThrows(IllegalArgumentException.class, () ->
            names("SELECT name FROM students WHERE enrolled > false")
        );
    }

    @Test
    void testBooleanEqualsStillWorks() {
        assertEquals(
            List.of("Alice", "Carol"),
            names("SELECT name FROM students WHERE enrolled = true")
        );
    }
}
