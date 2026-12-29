package org.lukasanell.minidatabase;

import java.io.IOException;
import java.util.ArrayList;

/**
 * A Session is one interactive run against a Database: it understands the session-level commands
 * (BEGIN, COMMIT, ROLLBACK, LOAD, SAVE) and hands every other query to QueryParser.
 *
 * Commands:
 * - BEGIN / COMMIT / ROLLBACK: group queries so they can be undone together
 * - SAVE table path: write a table (and its index definitions) to a CSV file
 * - LOAD table path: read a CSV file into a table with that name, replacing any table that has it (not allowed during a transaction)
 *
 * Example usage:
 * {@snippet :
 * Session session = new Session(database);
 * session.execute("BEGIN");
 * session.execute("DELETE FROM students");
 * session.execute("ROLLBACK");
 * }
 *
 * @author LukasAnell
 * @version 1.0
 * @since 2026.12.29
 */
public class Session {

    private Database database;
    private QueryParser parser = new QueryParser();
    private DatabaseTransaction transaction;

    /**
     * Create a Session on the given Database
     *
     * @param database The Database the session's queries run against
     */
    public Session(Database database) {
        this.database = database;
    }

    /**
     * Run one line of input: a session command, or a query.
     *
     * @param input The line the user typed
     * @return a QueryResult with the rows and message to show
     * @throws IllegalArgumentException if the command or query is invalid or can't be carried out
     */
    public QueryResult execute(String input) {
        String trimmed = input.trim();
        String command = trimmed.split("\\s+")[0].toUpperCase();

        switch (command) {
            case "BEGIN":
                return begin(trimmed);
            case "COMMIT":
                return commit(trimmed);
            case "ROLLBACK":
                return rollback(trimmed);
            case "SAVE":
                return save(trimmed);
            case "LOAD":
                return load(trimmed);
            default:
                return parser.execute(trimmed, database);
        }
    }

    /**
     * Check whether a transaction is open
     *
     * @return true between BEGIN and COMMIT / ROLLBACK
     */
    public boolean isInTransaction() {
        return transaction != null;
    }

    private QueryResult begin(String input) {
        requireNoArguments(input);

        if (transaction != null) {
            throw new IllegalArgumentException(
                "A transaction is already open; COMMIT or ROLLBACK first"
            );
        }

        transaction = new DatabaseTransaction(database);

        return message("Transaction started");
    }

    private QueryResult commit(String input) {
        requireNoArguments(input);
        requireTransaction();

        transaction.commit();
        transaction = null;

        return message("Transaction committed");
    }

    private QueryResult rollback(String input) {
        requireNoArguments(input);
        requireTransaction();

        transaction.rollback();
        transaction = null;

        return message(
            "Transaction rolled back (index definitions are not rolled back)"
        );
    }

    private QueryResult save(String input) {
        String[] parts = input.split("\\s+", 3);
        if (parts.length < 3) {
            throw new IllegalArgumentException(
                "Expected 'SAVE table path': " + input
            );
        }

        Table table = database.getTable(parts[1]);
        String path = parts[2].trim();

        try {
            CsvStorage.saveTable(table, path);
        } catch (IOException e) {
            throw new IllegalArgumentException(
                "Could not save " + path + ": " + e.getMessage()
            );
        }

        return message(
            String.format(
                "Saved %s to %s (%d row(s))",
                table.getName(),
                path,
                table.getRows().size()
            )
        );
    }

    private QueryResult load(String input) {
        String[] parts = input.split("\\s+", 3);
        if (parts.length < 3) {
            throw new IllegalArgumentException(
                "Expected 'LOAD table path': " + input
            );
        }

        if (transaction != null) {
            throw new IllegalArgumentException(
                "LOAD isn't allowed during a transaction; COMMIT or ROLLBACK first"
            );
        }

        String path = parts[2].trim();

        Table table;
        try {
            table = CsvStorage.loadTable(parts[1], path);
        } catch (IOException e) {
            throw new IllegalArgumentException(
                "Could not load " + path + ": " + e.getMessage()
            );
        }

        database.putTable(table);

        return message(
            String.format(
                "Loaded %s from %s (%d row(s))",
                table.getName(),
                path,
                table.getRows().size()
            )
        );
    }

    private void requireTransaction() {
        if (transaction == null) {
            throw new IllegalArgumentException("No transaction is open");
        }
    }

    private void requireNoArguments(String input) {
        if (input.split("\\s+").length > 1) {
            throw new IllegalArgumentException(
                "Unexpected text after " + input.split("\\s+")[0] + ": " + input
            );
        }
    }

    private QueryResult message(String text) {
        return new QueryResult(new ArrayList<>(), text);
    }
}
