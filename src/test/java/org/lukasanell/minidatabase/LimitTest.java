package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class LimitTest {

    private Database database;
    private Table students;
    private QueryParser parser;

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
        students.addRow(new Row(List.of(1, "Carol", 3.7)));
        students.addRow(new Row(List.of(2, "Alice", 3.9)));
        students.addRow(new Row(List.of(3, "Bob", 3.7)));
        students.addRow(new Row(List.of(10, "Dave", 2.5)));

        Table enrollments = new Table(
            "enrollments",
            List.of(
                new Column("student_id", DataType.INTEGER),
                new Column("course", DataType.STRING)
            )
        );
        enrollments.addRow(new Row(List.of(1, "Math")));
        enrollments.addRow(new Row(List.of(2, "Art")));
        enrollments.addRow(new Row(List.of(2, "Math")));

        database = new Database();
        database.addTable(students);
        database.addTable(enrollments);
        parser = new QueryParser();
    }

    private List<String> lines(QueryResult result) {
        List<String> out = new ArrayList<>();
        for (Row row : result.getRows()) {
            out.add(row.toString());
        }
        return out;
    }

    private List<String> run(String query) {
        return lines(parser.execute(query, students));
    }

    @Test
    void testLimitKeepsTheFirstRows() {
        assertEquals(
            List.of("Carol", "Alice"),
            run("SELECT name FROM students LIMIT 2")
        );
    }

    @Test
    void testLimitZeroGivesNoRows() {
        assertEquals(List.of(), run("SELECT name FROM students LIMIT 0"));
    }

    @Test
    void testLimitLargerThanTheTable() {
        assertEquals(4, run("SELECT name FROM students LIMIT 100").size());
    }

    @Test
    void testOffsetSkipsRows() {
        assertEquals(
            List.of("Bob", "Dave"),
            run("SELECT name FROM students LIMIT 5 OFFSET 2")
        );
    }

    @Test
    void testOffsetPastTheEndGivesNoRows() {
        assertEquals(
            List.of(),
            run("SELECT name FROM students LIMIT 2 OFFSET 10")
        );
    }

    @Test
    void testKeywordsAreCaseInsensitive() {
        assertEquals(
            List.of("Alice"),
            run("SELECT name FROM students limit 1 offset 1")
        );
    }

    @Test
    void testAppliesAfterWhereAndOrderBy() {
        assertEquals(
            List.of("Bob", "Carol"),
            run(
                "SELECT name FROM students WHERE gpa > 3 ORDER BY name LIMIT 2 OFFSET 1"
            )
        );
        assertEquals(
            List.of("Alice", "Bob"),
            run("SELECT name FROM students ORDER BY name LIMIT 2")
        );
    }

    @Test
    void testMessageCountsTheLimitedRows() {
        assertEquals(
            "2 row(s) selected",
            parser.execute("SELECT * FROM students LIMIT 2", students).getMessage()
        );
    }

    @Test
    void testJoinWithLimit() {
        QueryResult result = parser.execute(
            "SELECT students.name, enrollments.course FROM students JOIN enrollments " +
                "ON students.id = enrollments.student_id ORDER BY enrollments.course, students.name LIMIT 2 OFFSET 1",
            database
        );
        assertEquals(List.of("Alice, Math", "Carol, Math"), lines(result));
    }

    @Test
    void testWithoutNumberIsNotALimit() {
        assertThrows(IllegalArgumentException.class, () ->
            run("SELECT name FROM students LIMIT")
        );
        assertThrows(IllegalArgumentException.class, () ->
            run("SELECT name FROM students LIMIT two")
        );
    }

    @Test
    void testNegativeLimitIsRejected() {
        assertThrows(IllegalArgumentException.class, () ->
            run("SELECT name FROM students LIMIT -1")
        );
    }

    @Test
    void testNumberTooLargeIsRejected() {
        assertThrows(IllegalArgumentException.class, () ->
            run("SELECT name FROM students LIMIT 99999999999")
        );
    }
}
