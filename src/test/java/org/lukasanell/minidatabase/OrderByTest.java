package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class OrderByTest {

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
                new Column("gpa", DataType.DOUBLE),
                new Column("active", DataType.BOOLEAN)
            )
        );
        students.addRow(new Row(List.of(1, "Carol", 3.7, true)));
        students.addRow(new Row(List.of(2, "Alice", 3.9, false)));
        students.addRow(new Row(List.of(3, "Bob", 3.7, true)));
        students.addRow(new Row(List.of(10, "Dave", 2.5, false)));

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
    void testAscendingIsTheDefault() {
        assertEquals(
            List.of("Alice", "Bob", "Carol", "Dave"),
            run("SELECT name FROM students ORDER BY name")
        );
        assertEquals(
            run("SELECT name FROM students ORDER BY name"),
            run("SELECT name FROM students ORDER BY name ASC")
        );
    }

    @Test
    void testDescending() {
        assertEquals(
            List.of("Dave", "Carol", "Bob", "Alice"),
            run("SELECT name FROM students ORDER BY name DESC")
        );
    }

    @Test
    void testNumbersSortNumericallyNotAsText() {
        // as text, "10" would come before "2"
        assertEquals(
            List.of("1", "2", "3", "10"),
            run("SELECT id FROM students ORDER BY id")
        );
        assertEquals(
            List.of("2.5", "3.7", "3.7", "3.9"),
            run("SELECT gpa FROM students ORDER BY gpa")
        );
    }

    @Test
    void testBooleansSortFalseBeforeTrue() {
        assertEquals(
            List.of("false", "false", "true", "true"),
            run("SELECT active FROM students ORDER BY active")
        );
    }

    @Test
    void testSeveralColumnsAndMixedDirections() {
        assertEquals(
            List.of("Alice", "Bob", "Carol", "Dave"),
            run("SELECT name FROM students ORDER BY gpa DESC, name ASC")
        );
        assertEquals(
            List.of("Carol", "Bob"),
            run(
                "SELECT name FROM students WHERE gpa = 3.7 ORDER BY name DESC"
            )
        );
        assertEquals(
            List.of("Bob", "Carol"),
            run("SELECT name FROM students WHERE gpa = 3.7 ORDER BY gpa, name")
        );
    }

    @Test
    void testTiesKeepTableOrder() {
        // Carol (id 1) and Bob (id 3) tie on gpa 3.7
        assertEquals(
            List.of("Dave", "Carol", "Bob", "Alice"),
            run("SELECT name FROM students ORDER BY gpa")
        );
    }

    @Test
    void testOrderByColumnThatIsNotSelected() {
        assertEquals(
            List.of("Dave", "Carol", "Bob", "Alice"),
            run("SELECT name FROM students ORDER BY gpa")
        );
        assertEquals(
            List.of("name"),
            parser
                .execute("SELECT name FROM students ORDER BY gpa", students)
                .getColumnNames()
        );
    }

    @Test
    void testKeywordsAreCaseInsensitiveAndSpacingIsFlexible() {
        assertEquals(
            List.of("Dave", "Carol", "Bob", "Alice"),
            run("select name from students order   by name desc")
        );
        // no space after the comma
        assertEquals(
            List.of("Alice", "Bob", "Carol", "Dave"),
            run("SELECT name FROM students ORDER BY gpa DESC,name")
        );
    }

    @Test
    void testWhereAndOrderByTogetherAndMessage() {
        QueryResult result = parser.execute(
            "SELECT * FROM students WHERE gpa > 3 ORDER BY id DESC",
            students
        );

        assertEquals(
            List.of(
                "3, Bob, 3.7, true",
                "2, Alice, 3.9, false",
                "1, Carol, 3.7, true"
            ),
            lines(result)
        );
        assertEquals("3 row(s) selected", result.getMessage());
    }

    @Test
    void testOrderByWithTreeIndexGivesAnExplicitOrder() {
        students.createIndex("gpa", IndexType.TREE);

        // a TREE range lookup returns rows in key order; ORDER BY overrides that
        assertEquals(
            List.of("Alice", "Bob", "Carol"),
            run("SELECT name FROM students WHERE gpa > 3.5 ORDER BY name")
        );
    }

    @Test
    void testOrderByWithDatabaseQuery() {
        assertEquals(
            List.of("Dave", "Carol", "Bob", "Alice"),
            lines(
                parser.execute(
                    "SELECT name FROM students ORDER BY name DESC",
                    database
                )
            )
        );
    }

    @Test
    void testOrderByInAJoin() {
        QueryResult result = parser.execute(
            "SELECT students.name, enrollments.course FROM students JOIN enrollments ON students.id = enrollments.student_id ORDER BY enrollments.course, students.name DESC",
            database
        );

        assertEquals(
            List.of("Alice, Art", "Carol, Math", "Alice, Math"),
            lines(result)
        );
    }

    @Test
    void testOrderByInAJoinWithWhere() {
        QueryResult result = parser.execute(
            "SELECT students.name, enrollments.course FROM students JOIN enrollments ON students.id = enrollments.student_id WHERE enrollments.course = Math ORDER BY students.name",
            database
        );

        assertEquals(List.of("Alice, Math", "Carol, Math"), lines(result));
    }

    @Test
    void testBadOrderByThrows() {
        assertThrows(IllegalArgumentException.class, () ->
            run("SELECT name FROM students ORDER BY missing")
        );
        assertThrows(IllegalArgumentException.class, () ->
            run("SELECT name FROM students ORDER BY")
        );
        assertThrows(IllegalArgumentException.class, () ->
            run("SELECT name FROM students ORDER BY name UP")
        );
        assertThrows(IllegalArgumentException.class, () ->
            run("SELECT name FROM students ORDER BY name,")
        );
        assertThrows(IllegalArgumentException.class, () ->
            run("SELECT name FROM students ORDER BY name gpa DESC")
        );
    }
}
