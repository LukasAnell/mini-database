package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class JoinQueryTest {

    private Database database;
    private Table students;
    private Table enrollments;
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
        students.addRow(new Row(List.of(1, "Alice", 3.9)));
        students.addRow(new Row(List.of(2, "Bob", 3.4)));
        students.addRow(new Row(List.of(3, "Carol", 3.7)));

        enrollments = new Table(
            "enrollments",
            List.of(
                new Column("student_id", DataType.INTEGER),
                new Column("course", DataType.STRING)
            )
        );
        enrollments.addRow(new Row(List.of(1, "Math")));
        enrollments.addRow(new Row(List.of(1, "Art")));
        enrollments.addRow(new Row(List.of(3, "Math")));
        enrollments.addRow(new Row(List.of(9, "Nobody")));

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

    // --- Database ---

    @Test
    void testDatabaseLookupAndDuplicates() {
        assertSame(students, database.getTable("students"));
        assertEquals(2, database.getTables().size());
        assertThrows(IllegalArgumentException.class, () ->
            database.getTable("missing")
        );
        assertThrows(IllegalArgumentException.class, () ->
            database.addTable(students)
        );
    }

    // --- single-table queries by name ---

    @Test
    void testQueriesFindTableByName() {
        parser.execute("INSERT INTO enrollments VALUES 2, Music", database);
        assertEquals(5, enrollments.getRows().size());

        QueryResult selected = parser.execute(
            "SELECT * FROM enrollments WHERE student_id = 2",
            database
        );
        assertEquals(List.of("2, Music"), lines(selected));
        assertEquals(
            List.of("student_id", "course"),
            selected.getColumnNames()
        );

        parser.execute(
            "UPDATE enrollments SET course = Dance WHERE student_id = 2",
            database
        );
        assertEquals(
            List.of("2, Dance"),
            lines(
                parser.execute(
                    "SELECT * FROM enrollments WHERE student_id = 2",
                    database
                )
            )
        );

        parser.execute("DELETE FROM enrollments WHERE student_id = 9", database);
        assertEquals(4, enrollments.getRows().size());
        assertEquals(3, students.getRows().size());
    }

    @Test
    void testUnknownTableThrows() {
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("SELECT * FROM missing", database)
        );
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("INSERT INTO missing VALUES 1, a", database)
        );
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("DROP TABLE students", database)
        );
    }

    @Test
    void testIndexQueriesUseTableDotColumn() {
        parser.execute("CREATE INDEX ON students.gpa USING TREE", database);
        assertEquals(
            IndexType.TREE,
            students.getIndexDefinitions().get("gpa")
        );
        assertTrue(enrollments.getIndexDefinitions().isEmpty());

        parser.execute("DROP INDEX ON students.gpa", database);
        assertTrue(students.getIndexDefinitions().isEmpty());

        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("CREATE INDEX ON gpa USING TREE", database)
        );
    }

    @Test
    void testSelectResultNamesProjectedColumns() {
        QueryResult result = parser.execute(
            "SELECT name, id FROM students WHERE id = 1",
            database
        );

        assertEquals(List.of("name", "id"), result.getColumnNames());
        assertEquals(List.of("Alice, 1"), lines(result));
    }

    // --- JOIN ---

    @Test
    void testInnerJoinStar() {
        QueryResult result = parser.execute(
            "SELECT * FROM students JOIN enrollments ON students.id = enrollments.student_id",
            database
        );

        // Bob has no enrollment, student 9 doesn't exist: neither appears
        assertEquals(
            List.of(
                "1, Alice, 3.9, 1, Math",
                "1, Alice, 3.9, 1, Art",
                "3, Carol, 3.7, 3, Math"
            ),
            lines(result)
        );
        assertEquals(
            List.of(
                "students.id",
                "students.name",
                "students.gpa",
                "enrollments.student_id",
                "enrollments.course"
            ),
            result.getColumnNames()
        );
    }

    @Test
    void testJoinWithColumnsAndWhere() {
        QueryResult result = parser.execute(
            "SELECT students.name, enrollments.course FROM students JOIN enrollments ON students.id = enrollments.student_id WHERE enrollments.course = Math",
            database
        );

        assertEquals(List.of("Alice, Math", "Carol, Math"), lines(result));
    }

    @Test
    void testJoinWhereOnBothTablesAndOnWrittenBackwards() {
        QueryResult result = parser.execute(
            "SELECT students.name FROM students JOIN enrollments ON enrollments.student_id=students.id WHERE students.gpa > 3.8 AND enrollments.course = Art",
            database
        );

        assertEquals(List.of("Alice"), lines(result));
    }

    @Test
    void testJoinKeywordsAreCaseInsensitive() {
        QueryResult result = parser.execute(
            "select students.name from students join enrollments on students.id = enrollments.student_id where enrollments.course = Art",
            database
        );

        assertEquals(List.of("Alice"), lines(result));
    }

    @Test
    void testJoinMatchesIntegerWithDoubleKeys() {
        Table a = new Table("a", List.of(new Column("x", DataType.DOUBLE)));
        Table b = new Table("b", List.of(new Column("y", DataType.DOUBLE)));
        a.addRow(new Row(List.of(3)));
        b.addRow(new Row(List.of(3.0)));
        Database db = new Database();
        db.addTable(a);
        db.addTable(b);

        assertEquals(
            1,
            parser.execute("SELECT * FROM a JOIN b ON a.x = b.y", db)
                .getRows()
                .size()
        );
    }

    @Test
    void testJoinLeavesTablesUntouched() {
        parser.execute(
            "SELECT * FROM students JOIN enrollments ON students.id = enrollments.student_id",
            database
        );

        assertEquals(3, students.getRows().size());
        assertEquals(4, enrollments.getRows().size());
        assertEquals(3, students.getColumns().size());
    }

    @Test
    void testJoinErrors() {
        // unknown table
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute(
                "SELECT * FROM students JOIN missing ON students.id = missing.x",
                database
            )
        );
        // self-join
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute(
                "SELECT * FROM students JOIN students ON students.id = students.id",
                database
            )
        );
        // ON names the wrong tables
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute(
                "SELECT * FROM students JOIN enrollments ON students.id = students.id",
                database
            )
        );
        // ON column isn't written table.column
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute(
                "SELECT * FROM students JOIN enrollments ON id = student_id",
                database
            )
        );
        // unknown ON column
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute(
                "SELECT * FROM students JOIN enrollments ON students.nope = enrollments.student_id",
                database
            )
        );
        // different types (STRING vs INTEGER)
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute(
                "SELECT * FROM students JOIN enrollments ON students.name = enrollments.student_id",
                database
            )
        );
        // missing ON
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("SELECT * FROM students JOIN enrollments", database)
        );
    }

    @Test
    void testJoinUnqualifiedOrUnknownSelectColumnThrows() {
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute(
                "SELECT name FROM students JOIN enrollments ON students.id = enrollments.student_id",
                database
            )
        );
    }
}
