package org.lukasanell.minidatabase;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A DatabaseTransaction lets a group of queries on any of a Database's tables be undone together.
 * Creating one takes a snapshot of every table's rows; rollback puts the snapshot back (which also rebuilds the indexes),
 * and commit keeps the changes made since.
 *
 * Run the queries yourself with QueryParser.execute(query, database) between creating the transaction and ending it.
 * Index definitions are not part of the snapshot: CREATE INDEX / DROP INDEX are not undone by a rollback.
 *
 * Example usage:
 * {@snippet :
 * DatabaseTransaction tx = new DatabaseTransaction(database);
 * parser.execute("DELETE FROM students WHERE id = 1", database);
 * tx.rollback(); // the deleted row is back
 * }
 *
 * @author LukasAnell
 * @version 1.0
 * @since 2026.12.29
 */
public class DatabaseTransaction {

    private Database database;
    private Map<String, List<Row>> snapshots = new LinkedHashMap<>();
    private boolean isFinished = false;

    /**
     * Start a transaction by taking a snapshot of every table in the Database
     *
     * @param database The Database whose tables the transaction covers
     */
    public DatabaseTransaction(Database database) {
        this.database = database;

        for (Table table : database.getTables().values()) {
            snapshots.put(table.getName(), new ArrayList<>(table.getRows()));
        }
    }

    /**
     * Keep the changes made since the transaction started
     *
     * @throws IllegalStateException if the transaction has already been committed or rolled back
     */
    public void commit() {
        checkNotFinished();
        isFinished = true;
        snapshots.clear();
    }

    /**
     * Restore every table's rows to what they were when the transaction started
     *
     * @throws IllegalStateException if the transaction has already been committed or rolled back
     */
    public void rollback() {
        checkNotFinished();
        isFinished = true;

        for (Map.Entry<String, List<Row>> entry : snapshots.entrySet()) {
            database.getTable(entry.getKey()).setRows(entry.getValue());
        }

        snapshots.clear();
    }

    /**
     * Check whether the transaction has been committed or rolled back
     *
     * @return true if the transaction is over
     */
    public boolean isFinished() {
        return isFinished;
    }

    private void checkNotFinished() {
        if (isFinished) {
            throw new IllegalStateException(
                "Transaction already committed or rolled back"
            );
        }
    }
}
