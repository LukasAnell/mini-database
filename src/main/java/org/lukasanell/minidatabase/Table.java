package org.lukasanell.minidatabase;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Represents a table: a title for the table, a list of columns, and a list of rows
 *
 * Use this class to store information about a whole table
 *
 * Example usage:
 * {@snippet :
 * List<Column> columns = Arrays.asList(
 *     new Column("id", DataType.INTEGER),
 *     new Column("name", DataType.STRING),
 *     new Column("price", DataType.DOUBLE)
 * );
 *
 * // Create the table
 * Table table = new Table("products", columns);
 *
 * // Add rows (each Row must have the same number of values as columns)
 * table.addRow(new Row(Arrays.asList(1, "Widget", 9.99)));
 * table.addRow(new Row(Arrays.asList(2, "Gadget", 14.50)));
 *
 * // Print the table
 * table.printTable();
 * }
 *
 * @author LukasAnell
 * @version 1.0
 * @since 2026.05.06
 */
public class Table {

    private String name;
    private List<Column> columns;
    private List<Row> rows = new ArrayList<>();

    // at most one index per column; the type map is the source of truth for which columns are indexed
    private Map<String, IndexType> indexTypes = new LinkedHashMap<>();
    private Map<String, HashIndex> hashIndexes = new LinkedHashMap<>();
    private Map<String, TreeIndex> treeIndexes = new LinkedHashMap<>();

    /**
     * Create a Table with the given name and columns
     *
     * @param name The title of the table
     * @param columns The list of columns in Table
     */
    public Table(String name, List<Column> columns) {
        this.name = name;
        this.columns = columns;
    }

    /**
     * Get the Table's name
     *
     * @return the Table name
     */
    public String getName() {
        return name;
    }

    /**
     * Get the list of Columns in the Table
     *
     * @return the list of Columns in the Table
     */
    public List<Column> getColumns() {
        return columns;
    }

    /**
     * Add a new Row of data to the list of Rows in the Table. Each element in the Row corresponds to a Column in the Table
     *
     * @param row The row that will be added to the Table's list of Rows
     */
    public void addRow(Row row) {
        if (row.size() != columns.size()) {
            throw new IllegalArgumentException(
                "Row size (" +
                    row.size() +
                    ") does not match number of columns (" +
                    columns.size() +
                    ")"
            );
        }

        for (int i = 0; i < row.size(); i++) {
            Object rowValue = row.getValue(i);
            Column currentColumn = columns.get(i);

            if (!isValidType(rowValue, currentColumn.getType())) {
                throw new TypeMismatchException(
                    currentColumn.getName(),
                    currentColumn.getType(),
                    rowValue.toString()
                );
            }
        }

        // keep indexes in sync; done before rows.add so a failing index insert leaves the row out
        for (Map.Entry<String, IndexType> entry : indexTypes.entrySet()) {
            int keyColumn = columnIndexOf(entry.getKey());
            Object key = indexKey(
                row.getValue(keyColumn),
                columns.get(keyColumn).getType()
            );

            if (entry.getValue() == IndexType.HASH) {
                hashIndexes.get(entry.getKey()).insert(key, row);
            } else {
                treeIndexes.get(entry.getKey()).insert(key, row);
            }
        }

        rows.add(row);
    }

    /**
     * Create an index on a column, built from the Table's current rows.
     * The Table keeps the index in sync when rows are added or replaced. A column has at most one index,
     * so creating a second index on the same column replaces the first.
     *
     * @param columnName The name of the column to index
     * @param type The kind of index to build
     * @throws IllegalArgumentException if the Table has no column with that name
     */
    public void createIndex(String columnName, IndexType type) {
        columnIndexOf(columnName); // validates the column exists

        dropIndex(columnName);
        indexTypes.put(columnName, type);
        buildIndex(columnName, type);
    }

    /**
     * Remove the index on a column, if there is one.
     *
     * @param columnName The name of the column whose index should be removed
     */
    public void dropIndex(String columnName) {
        indexTypes.remove(columnName);
        hashIndexes.remove(columnName);
        treeIndexes.remove(columnName);
    }

    /**
     * Get the HashIndex on a column.
     *
     * @param columnName The name of the indexed column
     * @return the HashIndex, or null if that column has no HASH index
     */
    public HashIndex getHashIndex(String columnName) {
        return hashIndexes.get(columnName);
    }

    /**
     * Get the TreeIndex on a column.
     *
     * @param columnName The name of the indexed column
     * @return the TreeIndex, or null if that column has no TREE index
     */
    public TreeIndex getTreeIndex(String columnName) {
        return treeIndexes.get(columnName);
    }

    /**
     * Get which columns are indexed and with what kind of index (column name to index type, in creation order).
     *
     * @return a read-only view of the Table's index definitions
     */
    public Map<String, IndexType> getIndexDefinitions() {
        return Collections.unmodifiableMap(indexTypes);
    }

    /**
     * Rebuild every index from the Table's current rows.
     * Call this after changing rows through the list returned by getRows(), which the Table can't see.
     */
    public void rebuildIndexes() {
        for (Map.Entry<String, IndexType> entry : indexTypes.entrySet()) {
            buildIndex(entry.getKey(), entry.getValue());
        }
    }

    /**
     * Find the Rows that satisfy a WHERE clause, using an index when one can narrow the search.
     * A single condition on an indexed column (= with either index type, or numeric {@literal >} and {@literal <} with a TREE index)
     * is answered from the index, and so is an AND when one side is. Everything else scans all rows.
     * Every candidate is re-tested against the full clause, so the result is the same as a full scan,
     * except that rows found through a TREE range come in key order instead of table order.
     *
     * @param where The WHERE clause to match, or null to match every row
     * @return the matching Rows
     */
    public List<Row> findRows(WhereClause where) {
        if (where == null) {
            return new ArrayList<>(rows);
        }

        List<Row> candidates = candidateRows(where);
        if (candidates == null) {
            candidates = rows;
        }

        List<Row> matches = new ArrayList<>();
        for (Row row : candidates) {
            if (where.test(row, columns)) {
                matches.add(row);
            }
        }

        return matches;
    }

    /**
     * Get a superset of the rows matching a clause from an index, or null if no index can help.
     */
    private List<Row> candidateRows(WhereClause where) {
        if (where instanceof Condition condition) {
            return indexedRows(condition);
        }

        if (
            where instanceof CompoundCondition compound &&
            compound.getOperator().equals("AND")
        ) {
            List<Row> left = candidateRows(compound.getLeft());
            List<Row> right = candidateRows(compound.getRight());

            if (left == null) {
                return right;
            }

            if (right == null) {
                return left;
            }

            return left.size() <= right.size() ? left : right;
        }

        // OR and NOT can't be narrowed by a single index
        return null;
    }

    private List<Row> indexedRows(Condition condition) {
        String columnName = condition.getColumnName();
        IndexType indexType = indexTypes.get(columnName);
        if (indexType == null) {
            return null;
        }

        DataType type = columns.get(columnIndexOf(columnName)).getType();
        Object key;
        try {
            key = condition.castValue(type);
        } catch (NumberFormatException e) {
            return null; // let the scan report it the way it always has
        }

        String operator = condition.getOperator();
        if (operator.equals("=")) {
            return indexType == IndexType.HASH
                ? hashIndexes.get(columnName).lookup(key)
                : treeIndexes.get(columnName).lookup(key);
        }

        // Condition only treats > and < as ordering for numbers; for other types they act like =
        boolean numeric = type == DataType.INTEGER || type == DataType.DOUBLE;
        if (!numeric || indexType != IndexType.TREE) {
            return null;
        }

        TreeIndex tree = treeIndexes.get(columnName);
        return operator.equals(">")
            ? tree.lookupGreaterThan(key)
            : tree.lookupLessThan(key);
    }

    /**
     * Convert a column value to the form used as an index key: an Integer stored in a DOUBLE column becomes a Double,
     * so it matches the Doubles that queries produce and compares cleanly with other keys.
     */
    static Object indexKey(Object value, DataType type) {
        if (type == DataType.DOUBLE && value instanceof Integer i) {
            return i.doubleValue();
        }

        return value;
    }

    private void buildIndex(String columnName, IndexType type) {
        if (type == IndexType.HASH) {
            hashIndexes.put(columnName, new HashIndex(columnName, this));
        } else {
            treeIndexes.put(columnName, new TreeIndex(columnName, this));
        }
    }

    private int columnIndexOf(String columnName) {
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).getName().equals(columnName)) {
                return i;
            }
        }

        throw new IllegalArgumentException("No such column: " + columnName);
    }

    /**
     * Get the list of Rows in the Table
     *
     * @return the list of Rows in the Table
     */
    public List<Row> getRows() {
        return rows;
    }

    /**
     * Set the list of Rows in the Table to a different list of Rows
     *
     * @param rows The new list of Rows that will be stored in Table
     */
    public void setRows(List<Row> rows) {
        this.rows = new ArrayList<>(rows);
        rebuildIndexes();
    }

    /**
     * Print a string representation of the Table.
     * Formatted to show the title, the name and type of the columns, and the values stored in the list of rows.
     */
    public void printTable() {
        System.out.printf("Table: %s\n", name);

        StringBuilder columnHeader = new StringBuilder();
        for (Column col : columns) {
            columnHeader.append(col.toString()).append(" | ");
        }
        // trim last separator
        columnHeader.setLength(columnHeader.length() - 3);
        System.out.println(columnHeader);

        System.out.println("-".repeat(columnHeader.length() + 2));

        for (int i = 0; i < rows.size(); i++) {
            StringBuilder rowString = new StringBuilder();

            Row currentRow = rows.get(i);
            for (int j = 0; j < currentRow.size(); j++) {
                Object currentValue = currentRow.getValue(j);

                // length of current column's header
                // so we can add spaces to entry, so it lines up
                int headerLength = columns.get(j).toString().length();
                StringBuilder spaces = new StringBuilder();
                for (
                    int k = 0;
                    k < headerLength - currentValue.toString().length();
                    k++
                ) {
                    spaces.append(" ");
                }

                rowString
                    .append(currentValue.toString())
                    .append(spaces)
                    .append(" | ");
            }

            System.out.println(rowString.substring(0, rowString.length() - 3));
        }
    }

    /**
     * Helper method to check if a given value is of the correct type for a column.
     * This is used in addRow to enforce type safety when adding new rows to the table.
     *
     * @param value The value to check
     * @param type The expected DataType for the column
     * @return true if the value is of the correct type for the column, false otherwise
     */
    private static boolean isValidType(Object value, DataType type) {
        return switch (type) {
            case INTEGER -> value instanceof Integer;
            case DOUBLE -> value instanceof Double || value instanceof Integer;
            case STRING -> value instanceof String;
            case BOOLEAN -> value instanceof Boolean;
        };
    }
}
