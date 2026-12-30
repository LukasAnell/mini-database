package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Checks that a value wrapped in single quotes can contain words the parser
 * would otherwise read as keywords (JOIN, ORDER BY, LIMIT, AND, OR, NOT,
 * WHERE, parentheses) or operators, and that unquoted values work as before.
 */
public class QuotedValueTest {

    private Database database;
    private Table people;
    private QueryParser parser;

    @BeforeEach
    void setUp() {
        people = new Table(
            "people",
            List.of(
                new Column("id", DataType.INTEGER),
                new Column("name", DataType.STRING)
            )
        );
        Table notes = new Table(
            "notes",
            List.of(
                new Column("person_id", DataType.INTEGER),
                new Column("note", DataType.STRING)
            )
        );
        database = new Database();
        database.addTable(people);
        database.addTable(notes);
        parser = new QueryParser();

        String[] names = {
            "join",
            "order by",
            "limit",
            "limit 5",
            "a and b",
            "x or y",
            "not",
            "where",
            "(paren)",
            "a=b",
            "a>b",
            "it's",
        };
        for (int i = 0; i < names.length; i++) {
            people.addRow(new Row(List.of(i + 1, names[i])));
        }
        notes.addRow(new Row(List.of(2, "first")));
    }

    private List<Object> ids(String query) {
        List<Object> result = new ArrayList<>();
        for (Row row : parser.execute(query, database).getRows()) {
            result.add(row.getValue(0));
        }
        return result;
    }

    @Test
    void testQuotedKeywordsInSelectWhere() {
        assertEquals(List.of(1), ids("SELECT id FROM people WHERE name = 'join'"));
        assertEquals(
            List.of(2),
            ids("SELECT id FROM people WHERE name = 'order by'")
        );
        assertEquals(
            List.of(3),
            ids("SELECT id FROM people WHERE name = 'limit'")
        );
        assertEquals(
            List.of(4),
            ids("SELECT id FROM people WHERE name = 'limit 5'")
        );
        assertEquals(
            List.of(5),
            ids("SELECT id FROM people WHERE name = 'a and b'")
        );
        assertEquals(
            List.of(6),
            ids("SELECT id FROM people WHERE name = 'x or y'")
        );
        assertEquals(
            List.of(7),
            ids("SELECT id FROM people WHERE name = 'not'")
        );
        assertEquals(
            List.of(8),
            ids("SELECT id FROM people WHERE name = 'where'")
        );
        assertEquals(
            List.of(9),
            ids("SELECT id FROM people WHERE name = '(paren)'")
        );
    }

    @Test
    void testQuotedOperatorsInValue() {
        assertEquals(
            List.of(10),
            ids("SELECT id FROM people WHERE name = 'a=b'")
        );
        assertEquals(
            List.of(11),
            ids("SELECT id FROM people WHERE name = 'a>b'")
        );
    }

    @Test
    void testQuotedValueTogetherWithOrderByAndLimit() {
        assertEquals(
            List.of(2),
            ids(
                "SELECT id FROM people WHERE name = 'order by' ORDER BY id LIMIT 1"
            )
        );
        assertEquals(
            List.of(3),
            ids("SELECT id FROM people WHERE name = 'limit' LIMIT 5")
        );
        assertEquals(
            List.of(2, 3),
            ids(
                "SELECT id FROM people WHERE name = 'order by' OR name = 'limit' ORDER BY id"
            )
        );
        assertEquals(
            List.of(5),
            ids(
                "SELECT id FROM people WHERE NOT name = 'x or y' AND name = 'a and b'"
            )
        );
    }

    @Test
    void testQuotedKeywordIsNotAJoin() {
        // a bare join word used to make this a (malformed) JOIN query
        assertEquals(List.of(1), ids("SELECT id FROM people WHERE name = 'join'"));
    }

    @Test
    void testRealJoinStillWorksWithQuotedWhereValue() {
        List<Object> result = ids(
            "SELECT people.id FROM people JOIN notes ON people.id = notes.person_id WHERE notes.note = 'first'"
        );
        assertEquals(List.of(2), result);

        assertEquals(
            List.of(),
            ids(
                "SELECT people.id FROM people JOIN notes ON people.id = notes.person_id WHERE people.name = 'limit' ORDER BY people.id LIMIT 3"
            )
        );
    }

    @Test
    void testDoubledQuoteStandsForOneQuote() {
        assertEquals(
            List.of(12),
            ids("SELECT id FROM people WHERE name = 'it''s'")
        );
    }

    @Test
    void testPlainApostropheStillWorksUnquoted() {
        assertEquals(List.of(12), ids("SELECT id FROM people WHERE name = it's"));
    }

    @Test
    void testUnquotedValuesStillWork() {
        parser.execute("INSERT INTO people VALUES 13, Dana", database);
        assertEquals(List.of(13), ids("SELECT id FROM people WHERE name = Dana"));
    }

    @Test
    void testInsertQuotedValues() {
        parser.execute("INSERT INTO people VALUES 20, 'order by'", database);
        parser.execute("INSERT INTO people VALUES 21, 'it''s here'", database);

        Row last = people.getRows().get(people.getRows().size() - 1);
        assertEquals("it's here", last.getValue(1));
        assertEquals(
            "order by",
            people.getRows().get(people.getRows().size() - 2).getValue(1)
        );
    }

    @Test
    void testUpdateWithQuotedValues() {
        QueryResult result = parser.execute(
            "UPDATE people SET name = 'a=b and limit' WHERE name = 'order by'",
            database
        );

        assertEquals("1 row(s) updated", result.getMessage());
        assertEquals(
            List.of(2),
            ids("SELECT id FROM people WHERE name = 'a=b and limit'")
        );
    }

    @Test
    void testDeleteWithQuotedValue() {
        QueryResult result = parser.execute(
            "DELETE FROM people WHERE name = 'limit'",
            database
        );

        assertEquals("1 row(s) deleted", result.getMessage());
        assertEquals(11, people.getRows().size());
    }

    @Test
    void testQuotedValueWorksWithAnIndex() {
        people.createIndex("name", IndexType.HASH);

        assertEquals(
            List.of(2),
            ids("SELECT id FROM people WHERE name = 'order by'")
        );
    }

    @Test
    void testMalformedConditionsAreStillRejected() {
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("SELECT id FROM people WHERE name =", database)
        );
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("SELECT id FROM people WHERE name", database)
        );
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("UPDATE people SET name = WHERE id = 1", database)
        );
        assertThrows(IllegalArgumentException.class, () ->
            parser.execute("SELECT id FROM people LIMIT 'x'", database)
        );
    }
}
