package org.lukasanell.minidatabase;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A Database is a named collection of Tables, so queries can refer to a table by name
 * (and JOIN two of them).
 *
 * Use this class together with QueryParser.execute(String, Database).
 *
 * Example usage:
 * {@snippet :
 * Database db = new Database();
 * db.addTable(students);
 * db.addTable(enrollments);
 *
 * QueryParser parser = new QueryParser();
 * QueryResult result = parser.execute(
 *     "SELECT students.name, enrollments.course FROM students JOIN enrollments ON students.id = enrollments.student_id",
 *     db
 * );
 * }
 *
 * @author LukasAnell
 * @version 1.0
 * @since 2026.12.29
 */
public class Database {

    private Map<String, Table> tables = new LinkedHashMap<>();

    /**
     * Create an empty Database
     */
    public Database() {
        // intentionally empty
    }

    /**
     * Add a Table to the Database, under the Table's own name
     *
     * @param table The Table to add
     * @throws IllegalArgumentException if the Database already has a table with that name
     */
    public void addTable(Table table) {
        if (tables.containsKey(table.getName())) {
            throw new IllegalArgumentException(
                "Table already exists: " + table.getName()
            );
        }

        tables.put(table.getName(), table);
    }

    /**
     * Put a Table in the Database under the Table's own name, replacing any table that already has that name
     *
     * @param table The Table to add or replace
     */
    public void putTable(Table table) {
        tables.put(table.getName(), table);
    }

    /**
     * Get a Table by name (names are case-sensitive)
     *
     * @param name The name of the Table
     * @return the Table with that name
     * @throws IllegalArgumentException if there is no such table
     */
    public Table getTable(String name) {
        Table table = tables.get(name);

        if (table == null) {
            throw new IllegalArgumentException("No such table: " + name);
        }

        return table;
    }

    /**
     * Get all Tables, keyed by name, in the order they were added
     *
     * @return a read-only view of the Database's tables
     */
    public Map<String, Table> getTables() {
        return Collections.unmodifiableMap(tables);
    }
}
