package org.lukasanell.minidatabase;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A class that parses and executes SQL-like queries on a given Table object
 *
 * Use the execute method to run a query on a Table.
 * The execute method returns a QueryResult object, which contains the rows resulting from the query and a message about the query execution.
 *
 * Supported query formats:
 * - SELECT column1, column2 FROM tableName WHERE column3 > 5
 * - SELECT * FROM tableName
 * - SELECT columns FROM tableName [WHERE condition] ORDER BY column1 [ASC|DESC], column2 [ASC|DESC]
 * - INSERT INTO tableName VALUES value1, value2, value3
 * - DELETE FROM tableName
 * - DELETE FROM tableName WHERE column1 = 'value'
 * - UPDATE column1 SET value1 WHERE column2 = value2
 * - CREATE INDEX ON column1 USING HASH (or TREE)
 * - DROP INDEX ON column1
 *
 * With a Database, queries name their table (INSERT INTO t, DELETE FROM t, UPDATE t SET ...), index queries use table.column,
 * and SELECT can join two tables:
 * - SELECT a.col1, b.col2 FROM a JOIN b ON a.col3 = b.col4 WHERE a.col1 {@literal >} 5
 *
 * Example usage:
 * {@snippet :
 * // Assume `table` is an instance of Table, and is already created and populated
 * QueryParser parser = new QueryParser();
 * QueryResult result = parser.execute("SELECT name, price FROM products WHERE price > 10", table);
 *
 * System.out.println(result.getMessage());
 * }
 *
 * @author LukasAnell
 * @version 1.0
 * @since 2026.05.07
 */
public class QueryParser {

    /**
     * Create a QueryParser object.
     * This constructor is intentionally empty because there is no initialization needed for this class.
     */
    public QueryParser() {
        // intentionally empty
    }

    /**
     * Parse the query string and execute it on the given Table object, returning a QueryResult with the results and a message.
     *
     * @param query The SQL-like query string to be executed
     * @param table The Table object the query is executed on
     * @return a QueryResult object containing the resulting rows and a message about the query execution
     */
    public QueryResult execute(String query, Table table) {
        switch (query.split(" ")[0].toUpperCase()) {
            case "SELECT":
                return caseSelect(query, table);
            case "INSERT":
                return caseInsert(query, table);
            case "DELETE":
                return caseDelete(query, table);
            case "UPDATE":
                return caseUpdate(query, table);
            case "CREATE":
                return caseCreateIndex(query, table);
            case "DROP":
                return caseDropIndex(query, table);
            default:
                // malformed query
                throw new IllegalArgumentException(
                    "Unrecognized query type: " + query
                );
        }
    }

    /**
     * Parse the query string and execute it on the Table it names, looked up in the given Database.
     * Supports everything execute(String, Table) does, plus SELECT ... FROM a JOIN b ON a.col = b.col.
     * In this form index queries name the column as table.column (CREATE INDEX ON students.gpa USING TREE).
     *
     * @param query The SQL-like query string to be executed
     * @param database The Database whose tables the query refers to
     * @return a QueryResult object containing the resulting rows and a message about the query execution
     */
    public QueryResult execute(String query, Database database) {
        String trimmed = query.trim();
        String queryUpper = trimmed.toUpperCase();

        switch (trimmed.split("\\s+")[0].toUpperCase()) {
            case "SELECT":
                if (indexOfKeyword(queryUpper, "JOIN") != -1) {
                    return caseSelectJoin(trimmed, database);
                }

                return caseSelect(
                    trimmed,
                    database.getTable(tableNameAfter(trimmed, "FROM"))
                );
            case "INSERT":
                return caseInsert(
                    trimmed,
                    database.getTable(tableNameAfter(trimmed, "INTO"))
                );
            case "DELETE":
                return caseDelete(
                    trimmed,
                    database.getTable(tableNameAfter(trimmed, "FROM"))
                );
            case "UPDATE":
                return caseUpdate(
                    trimmed,
                    database.getTable(tableNameAfter(trimmed, "UPDATE"))
                );
            case "CREATE":
            case "DROP":
                return executeIndexQuery(trimmed, database);
            default:
                throw new IllegalArgumentException(
                    "Unrecognized query type: " + query
                );
        }
    }

    /**
     * Run CREATE INDEX / DROP INDEX when the column is written as table.column, by finding the table
     * and handing the query on with the plain column name.
     */
    private QueryResult executeIndexQuery(String query, Database database) {
        Matcher matcher = Pattern.compile(
            "^(CREATE|DROP)\\s+INDEX\\s+ON\\s+([^\\s.]+)\\.(\\S+)(.*)$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL
        ).matcher(query);

        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                "Malformed index query, expected 'CREATE INDEX ON table.column USING HASH|TREE' or 'DROP INDEX ON table.column': " +
                    query
            );
        }

        Table table = database.getTable(matcher.group(2));
        String plainQuery =
            matcher.group(1) +
            " INDEX ON " +
            matcher.group(3) +
            matcher.group(4);

        if (matcher.group(1).equalsIgnoreCase("CREATE")) {
            return caseCreateIndex(plainQuery, table);
        }

        return caseDropIndex(plainQuery, table);
    }

    /**
     * Get the word that follows a whole-word keyword (the table name in "FROM students WHERE ...").
     */
    private String tableNameAfter(String query, String keyword) {
        int at = indexOfKeyword(query.toUpperCase(), keyword);

        if (at != -1) {
            String[] words = query
                .substring(at + keyword.length())
                .trim()
                .split("\\s+");

            if (!words[0].isEmpty()) {
                return words[0];
            }
        }

        throw new IllegalArgumentException(
            "Query is missing a table name after " + keyword + ": " + query
        );
    }

    /**
     * Handle SELECT queries that JOIN two tables:
     * SELECT columns FROM a JOIN b ON a.col = b.col [WHERE condition] [ORDER BY table.column [ASC|DESC], ...].
     * The tables are joined into a temporary Table whose columns are named table.column,
     * then the SELECT runs on that, so columns and WHERE conditions must be written as table.column.
     * Only inner joins on one equality are supported.
     *
     * @param query The full SELECT ... JOIN query string to be executed
     * @param database The Database holding both tables
     * @return a QueryResult object
     */
    private QueryResult caseSelectJoin(String fullQuery, Database database) {
        // LIMIT and ORDER BY are split off first so they can't be read as part of the ON or WHERE text
        String[] limitSplit = splitLimit(fullQuery);
        String[] orderSplit = splitOrderBy(limitSplit[0]);
        String query = orderSplit[0];
        String orderBy = orderSplit[1];

        Matcher matcher = Pattern.compile(
            "^SELECT\\s+(.+?)\\s+FROM\\s+(\\S+)\\s+JOIN\\s+(\\S+)\\s+ON\\s+([^\\s=]+)\\s*=\\s*([^\\s=]+)(?:\\s+WHERE\\s+(.+))?$",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL
        ).matcher(query);

        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                "Malformed JOIN, expected 'SELECT columns FROM a JOIN b ON a.col = b.col [WHERE ...]': " +
                    query
            );
        }

        String leftName = matcher.group(2);
        String rightName = matcher.group(3);
        if (leftName.equals(rightName)) {
            throw new IllegalArgumentException(
                "Joining a table to itself is not supported: " + leftName
            );
        }

        Table left = database.getTable(leftName);
        Table right = database.getTable(rightName);

        // work out which side of the ON equality belongs to which table (either order is fine)
        String[] first = splitQualified(matcher.group(4));
        String[] second = splitQualified(matcher.group(5));
        String[] leftRef;
        String[] rightRef;
        if (first[0].equals(leftName) && second[0].equals(rightName)) {
            leftRef = first;
            rightRef = second;
        } else if (first[0].equals(rightName) && second[0].equals(leftName)) {
            leftRef = second;
            rightRef = first;
        } else {
            throw new IllegalArgumentException(
                "ON must compare one column of " +
                    leftName +
                    " with one column of " +
                    rightName
            );
        }

        int leftColumn = columnPosition(left, leftRef[1]);
        int rightColumn = columnPosition(right, rightRef[1]);
        DataType joinType = left.getColumns().get(leftColumn).getType();
        if (joinType != right.getColumns().get(rightColumn).getType()) {
            throw new IllegalArgumentException(
                "ON columns have different types: " +
                    matcher.group(4) +
                    " and " +
                    matcher.group(5)
            );
        }

        // the joined table's columns: every column of left, then every column of right
        List<Column> joinedColumns = new ArrayList<>();
        for (Column column : left.getColumns()) {
            joinedColumns.add(
                new Column(leftName + "." + column.getName(), column.getType())
            );
        }
        for (Column column : right.getColumns()) {
            joinedColumns.add(
                new Column(rightName + "." + column.getName(), column.getType())
            );
        }

        // every requested column has to exist, otherwise a typo (or a missing table name) would just vanish
        String columnListStr = matcher.group(1).trim();
        if (!columnListStr.equals("*")) {
            for (String requested : columnListStr.split(", ")) {
                boolean found = false;
                for (Column column : joinedColumns) {
                    found = found || column.getName().equals(requested.trim());
                }

                if (!found) {
                    throw new IllegalArgumentException(
                        "Column not found: " +
                            requested.trim() +
                            " (in a JOIN, write table.column)"
                    );
                }
            }
        }

        // hash join: bucket the right table's rows by join value, then look up each left row
        Map<Object, List<Row>> rightByKey = new HashMap<>();
        for (Row row : right.getRows()) {
            rightByKey
                .computeIfAbsent(
                    Table.indexKey(row.getValue(rightColumn), joinType),
                    k -> new ArrayList<>()
                )
                .add(row);
        }

        Table joined = new Table(leftName + " JOIN " + rightName, joinedColumns);
        for (Row leftRow : left.getRows()) {
            Object key = Table.indexKey(leftRow.getValue(leftColumn), joinType);

            for (Row rightRow : rightByKey.getOrDefault(key, List.of())) {
                List<Object> values = new ArrayList<>(leftRow.getValues());
                values.addAll(rightRow.getValues());
                joined.addRow(new Row(values));
            }
        }

        // run an ordinary SELECT on the joined table
        String where = matcher.group(6);
        return caseSelect(
            "SELECT " +
                columnListStr +
                " FROM " +
                joined.getName() +
                (where == null ? "" : " WHERE " + where) +
                (orderBy == null ? "" : " ORDER BY " + orderBy) +
                (limitSplit[1] == null ? "" : " " + limitSplit[1]),
            joined
        );
    }

    /**
     * Split "table.column" into its two parts.
     */
    private String[] splitQualified(String reference) {
        int dot = reference.indexOf('.');

        if (dot <= 0 || dot == reference.length() - 1) {
            throw new IllegalArgumentException(
                "Expected table.column but got: " + reference
            );
        }

        return new String[] {
            reference.substring(0, dot),
            reference.substring(dot + 1),
        };
    }

    /**
     * Split a trailing "LIMIT n [OFFSET m]" clause off a query. Only a clause at the very end counts, so
     * a value earlier in the query that contains those words is left alone (a quoted value can't be part of the clause).
     * A trailing LIMIT that isn't
     * followed by whole numbers is an error.
     *
     * @param query The full query string
     * @return a two-element array: the query without its LIMIT clause, and the clause text (null if there is none)
     */
    private String[] splitLimit(String query) {
        // loose match first, so "LIMIT" with a missing or bad number is reported instead of ignored
        Matcher matcher = Pattern.compile(
            "\\s+(LIMIT(?:\\s+\\S+)?(?:\\s+OFFSET(?:\\s+\\S+)?)?)\\s*$",
            Pattern.CASE_INSENSITIVE
        ).matcher(maskQuoted(query)); // quoted values can't be part of the clause

        if (!matcher.find()) {
            return new String[] { query, null };
        }

        String clause = query.substring(matcher.start(1), matcher.end(1));
        if (
            !clause.matches("(?i)LIMIT\\s+\\d+(?:\\s+OFFSET\\s+\\d+)?")
        ) {
            throw new IllegalArgumentException(
                "Malformed LIMIT, expected 'LIMIT n [OFFSET m]' with whole numbers: " +
                    clause
            );
        }

        return new String[] {
            query.substring(0, matcher.start()).trim(),
            clause,
        };
    }

    /**
     * Drop the first OFFSET rows and keep at most LIMIT of the rest.
     *
     * @param rows The rows, already sorted if the query had an ORDER BY
     * @param clause The text produced by {@link #splitLimit}, such as "LIMIT 5 OFFSET 10"
     * @return the selected rows (a new list)
     * @throws IllegalArgumentException if a number is too large for an int
     */
    private List<Row> applyLimit(List<Row> rows, String clause) {
        String[] words = clause.trim().split("\\s+");

        try {
            int limit = Integer.parseInt(words[1]);
            int offset = words.length > 3 ? Integer.parseInt(words[3]) : 0;
            int from = Math.min(offset, rows.size());
            int to = (int) Math.min((long) from + limit, rows.size());
            return new ArrayList<>(rows.subList(from, to));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                "LIMIT/OFFSET number is too large: " + clause
            );
        }
    }

    /**
     * Split a trailing ORDER BY clause off a query. The last whole-word "ORDER BY" counts, so a value
     * earlier in the query that happens to contain those words is left alone.
     *
     * @param query The full query string
     * @return a two-element array: the query without its ORDER BY clause, and the text after ORDER BY (null if there is none)
     */
    private String[] splitOrderBy(String query) {
        Matcher matcher = Pattern.compile(
            "\\bORDER\\s+BY\\b",
            Pattern.CASE_INSENSITIVE
        ).matcher(maskQuoted(query)); // ORDER BY inside a quoted value doesn't count

        int start = -1;
        int end = -1;
        while (matcher.find()) {
            start = matcher.start();
            end = matcher.end();
        }

        if (start == -1) {
            return new String[] { query, null };
        }

        return new String[] {
            query.substring(0, start).trim(),
            query.substring(end).trim(),
        };
    }

    /**
     * Sort rows in place by an ORDER BY list such as "gpa DESC, name". Each column defaults to ascending.
     * Numbers compare numerically, strings case-sensitively, and false sorts before true. The sort is stable,
     * so rows that tie keep their current order.
     *
     * @param rows The rows to sort (modified in place)
     * @param orderBy The text after ORDER BY
     * @param table The Table whose columns the names refer to
     * @throws IllegalArgumentException if the list is empty or malformed, or names a column the table doesn't have
     */
    private void sortRows(List<Row> rows, String orderBy, Table table) {
        List<Integer> positions = new ArrayList<>();
        List<Boolean> descending = new ArrayList<>();

        for (String item : orderBy.split(",", -1)) {
            String[] words = item.trim().split("\\s+");

            if (words[0].isEmpty() || words.length > 2) {
                throw new IllegalArgumentException(
                    "Malformed ORDER BY, expected 'ORDER BY column [ASC|DESC], ...': " +
                        orderBy
                );
            }

            boolean desc = false;
            if (words.length == 2) {
                if (words[1].equalsIgnoreCase("DESC")) {
                    desc = true;
                } else if (!words[1].equalsIgnoreCase("ASC")) {
                    throw new IllegalArgumentException(
                        "Expected ASC or DESC after " +
                            words[0] +
                            " but got: " +
                            words[1]
                    );
                }
            }

            positions.add(columnPosition(table, words[0]));
            descending.add(desc);
        }

        rows.sort((a, b) -> {
            for (int i = 0; i < positions.size(); i++) {
                int result = compareValues(
                    a.getValue(positions.get(i)),
                    b.getValue(positions.get(i))
                );

                if (result != 0) {
                    return descending.get(i) ? -result : result;
                }
            }

            return 0;
        });
    }

    /**
     * Compare two values from the same column: numerically for numbers, otherwise by their natural order.
     */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private int compareValues(Object a, Object b) {
        if (a instanceof Number x && b instanceof Number y) {
            return Double.compare(x.doubleValue(), y.doubleValue());
        }

        return ((Comparable) a).compareTo(b);
    }

    /**
     * Find the position of a named column in a table, or throw if it has no such column.
     */
    private int columnPosition(Table table, String columnName) {
        for (int i = 0; i < table.getColumns().size(); i++) {
            if (table.getColumns().get(i).getName().equals(columnName)) {
                return i;
            }
        }

        throw new IllegalArgumentException(
            "Column not found: " + table.getName() + "." + columnName
        );
    }

    /**
     * Handle SELECT queries, with or without WHERE, ORDER BY and LIMIT/OFFSET.
     *
     * @param fullQuery The full SELECT query string to be executed
     * @param table The Table object the query is executed on
     * @return a QueryResult object
     */
    private QueryResult caseSelect(String fullQuery, Table table) {
        // split off LIMIT, then ORDER BY, so they aren't read as part of the WHERE clause
        String[] limitSplit = splitLimit(fullQuery);
        String[] orderSplit = splitOrderBy(limitSplit[0]);
        String query = orderSplit[0];
        String orderBy = orderSplit[1];

        // save for keyword parsing
        String queryUpper = query.toUpperCase();

        // does WHERE exist?
        boolean hasWhere = indexOfKeyword(queryUpper, "WHERE") != -1;

        if (indexOfKeyword(queryUpper, "FROM") == -1) {
            throw new IllegalArgumentException(
                "SELECT query missing FROM clause: " + query
            );
        }

        // get column list
        // (between SELECT and FROM)
        String columnListStr = query
            .substring(6, indexOfKeyword(queryUpper, "FROM") - 1)
            .trim();

        String[] columnList = { "*" };
        if (!columnListStr.equals("*")) {
            columnList = columnListStr.split(", ");
        }

        // if hasWhere, turn it into a condition object
        WhereClause whereCondition = null;
        if (hasWhere) {
            whereCondition = getWhereCondition(query);
        }

        // find the matching rows (uses an index when one fits the WHERE clause)
        List<Row> matchingRows = table.findRows(whereCondition);

        // sort before picking the columns, so ORDER BY can use a column that isn't selected
        if (orderBy != null) {
            sortRows(matchingRows, orderBy, table);
        }

        // LIMIT/OFFSET apply after sorting
        if (limitSplit[1] != null) {
            matchingRows = applyLimit(matchingRows, limitSplit[1]);
        }

        // list of collected rows
        List<Row> collectedRows = new ArrayList<>();
        for (Row row : matchingRows) {
            // build a new Row with the requested columns' values
            Row collectedRow = getRequestedColumns(
                columnList,
                row,
                table.getColumns()
            );
            collectedRows.add(collectedRow);
        }

        // return QueryResult object
        String message = String.format(
            "%d row(s) selected",
            collectedRows.size()
        );
        return new QueryResult(
            collectedRows,
            message,
            getRequestedColumnNames(columnList, table.getColumns())
        );
    }

    /**
     * Handle INSERT queries
     *
     * @param query The full INSERT query string to be executed
     * @param table The Table object the query is executed on
     * @return a QueryResult object
     */
    private QueryResult caseInsert(String query, Table table) {
        String queryUpper = query.toUpperCase();

        // find where VALUES keyword is, take everything after it as arguments
        int valuesIndex = queryUpper.indexOf("VALUES");

        // split by ", " for each raw String value, trim whitespace
        String[] rowValues = query
            .substring(valuesIndex + 6)
            .trim()
            .split(", ");

        // use table.getColumns() to find DataType for each column,
        // then cast each value to DataType
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < rowValues.length; i++) {
            DataType type = table.getColumns().get(i).getType();

            // a quoted value loses its quotes; anything else is used as written
            String unquoted = unquote(rowValues[i].trim());
            String value = unquoted.equals(rowValues[i].trim())
                ? rowValues[i]
                : unquoted;

            // convert value to be type
            Object convertedValue = switch (type) {
                case STRING -> value;
                case INTEGER -> {
                    try {
                        yield Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        throw new TypeMismatchException(
                            table.getColumns().get(i).getName(),
                            type,
                            value
                        );
                    }
                }
                case DOUBLE -> {
                    try {
                        yield Double.parseDouble(value);
                    } catch (NumberFormatException e) {
                        throw new TypeMismatchException(
                            table.getColumns().get(i).getName(),
                            type,
                            value
                        );
                    }
                }
                case BOOLEAN -> {
                    if (
                        value.equalsIgnoreCase("true") ||
                        value.equalsIgnoreCase("false")
                    ) {
                        yield Boolean.parseBoolean(value);
                    } else {
                        throw new TypeMismatchException(
                            table.getColumns().get(i).getName(),
                            type,
                            value
                        );
                    }
                }
            };

            values.add(convertedValue);
        }

        // build row from converted values
        // add to table
        table.addRow(new Row(values));

        // return QueryResult with an empty row list and the insert message
        String message = "1 row(s) inserted";
        return new QueryResult(new ArrayList<>(), message);
    }

    /**
     * Handle DELETE queries, both with or without WHERE conditions.
     *
     * @param query The full DELETE query string to be executed
     * @param table The Table object the query is executed on
     * @return a QueryResult object
     */
    private QueryResult caseDelete(String query, Table table) {
        String queryUpper = query.toUpperCase();

        // does WHERE exist?
        boolean hasWhere = indexOfKeyword(queryUpper, "WHERE") != -1;

        // if hasWhere, turn it into a condition object
        WhereClause whereCondition = null;
        if (hasWhere) {
            whereCondition = getWhereCondition(query);
        }

        // find the rows to delete (uses an index when one fits the WHERE clause);
        // Rows are compared by identity, so rows with equal values are told apart
        Set<Row> matching = Collections.newSetFromMap(new IdentityHashMap<>());
        matching.addAll(table.findRows(whereCondition));

        // keep every row that didn't match, in table order
        List<Row> collectedRows = new ArrayList<>();
        for (Row row : table.getRows()) {
            if (!matching.contains(row)) {
                collectedRows.add(row);
            }
        }

        int deletedCount = table.getRows().size() - collectedRows.size();

        // remove matching rows from the table
        table.setRows(collectedRows);

        // return QueryResult object with empty row list and message saying how many removed
        String message = String.format("%d row(s) deleted", deletedCount);
        return new QueryResult(new ArrayList<>(), message);
    }

    /**
     * Handle UPDATE queries, both with or without WHERE conditions.
     *
     * @param query The full UPDATE query string to be executed
     * @param table The Table object the query is executed on
     * @return a QueryResult object
     */
    private QueryResult caseUpdate(String query, Table table) {
        String queryUpper = query.toUpperCase();

        boolean hasWhere = indexOfKeyword(queryUpper, "WHERE") != -1;

        WhereClause whereCondition = null;
        if (hasWhere) {
            whereCondition = getWhereCondition(query);
        }

        List<Row> rows = table.getRows();

        // get column name and value to set from query
        // (between SET and WHERE, or between SET and end of query if no WHERE)
        String setStr = hasWhere
            ? query
                  .substring(
                      indexOfKeyword(queryUpper, "SET") + 3,
                      indexOfKeyword(queryUpper, "WHERE")
                  )
                  .trim()
            : query.substring(indexOfKeyword(queryUpper, "SET") + 3).trim();

        // exactly one = outside quotes: a quoted value may contain more
        String maskedSet = maskQuoted(setStr);
        int equalsAt = maskedSet.indexOf('=');
        if (
            equalsAt == -1 ||
            maskedSet.indexOf('=', equalsAt + 1) != -1 ||
            setStr.substring(equalsAt + 1).isBlank()
        ) {
            throw new IllegalArgumentException(
                "Malformed SET clause, expected 'column = value': " + setStr
            );
        }

        String setColumnName = setStr.substring(0, equalsAt).trim();
        String setValueStr = unquote(setStr.substring(equalsAt + 1).trim());

        // find column index and type for setColumnName
        int setColumnIndex = -1;
        DataType setColumnType = null;
        for (int i = 0; i < table.getColumns().size(); i++) {
            if (table.getColumns().get(i).getName().equals(setColumnName)) {
                setColumnIndex = i;
                setColumnType = table.getColumns().get(i).getType();

                break;
            }
        }

        if (setColumnIndex == -1) {
            throw new IllegalArgumentException(
                "Column not found: " + setColumnName
            );
        }

        // convert setValueStr to setColumnType
        Object setValue = switch (setColumnType) {
            case STRING -> setValueStr;
            case INTEGER -> {
                try {
                    yield Integer.parseInt(setValueStr);
                } catch (NumberFormatException e) {
                    throw new TypeMismatchException(
                        setColumnName,
                        setColumnType,
                        setValueStr
                    );
                }
            }
            case DOUBLE -> {
                try {
                    yield Double.parseDouble(setValueStr);
                } catch (NumberFormatException e) {
                    throw new TypeMismatchException(
                        setColumnName,
                        setColumnType,
                        setValueStr
                    );
                }
            }
            case BOOLEAN -> {
                if (
                    setValueStr.equalsIgnoreCase("true") ||
                    setValueStr.equalsIgnoreCase("false")
                ) {
                    yield Boolean.parseBoolean(setValueStr);
                } else {
                    throw new TypeMismatchException(
                        setColumnName,
                        setColumnType,
                        setValueStr
                    );
                }
            }
        };

        // find the rows to update (uses an index when one fits the WHERE clause)
        Set<Row> matching = Collections.newSetFromMap(new IdentityHashMap<>());
        matching.addAll(table.findRows(whereCondition));

        List<Row> updatedRows = new ArrayList<>();
        for (Row row : rows) {
            if (matching.contains(row)) {
                // build new row with value at setColumnIndex changed to setValue
                List<Object> newValues = new ArrayList<>(row.getValues());
                newValues.set(setColumnIndex, setValue);

                updatedRows.add(new Row(newValues));
            } else {
                updatedRows.add(row);
            }
        }

        int updatedCount = 0;
        for (int i = 0; i < rows.size(); i++) {
            if (!rows.get(i).equals(updatedRows.get(i))) {
                updatedCount++;
            }

            rows.set(i, updatedRows.get(i));
        }

        // rows were replaced in place, which the table can't see
        table.rebuildIndexes();

        String message = String.format("%d row(s) updated", updatedCount);

        return new QueryResult(new ArrayList<>(), message);
    }

    /**
     * Handle CREATE INDEX queries: CREATE INDEX ON column USING HASH|TREE.
     * A column has at most one index, so creating a second one replaces the first.
     *
     * @param query The full CREATE INDEX query string to be executed
     * @param table The Table object the query is executed on
     * @return a QueryResult object
     */
    private QueryResult caseCreateIndex(String query, Table table) {
        Matcher matcher = Pattern.compile(
            "^CREATE\\s+INDEX\\s+ON\\s+(\\S+)\\s+USING\\s+(\\S+)$",
            Pattern.CASE_INSENSITIVE
        ).matcher(query.trim());

        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                "Malformed CREATE INDEX, expected 'CREATE INDEX ON column USING HASH|TREE': " +
                    query
            );
        }

        String columnName = matcher.group(1);

        IndexType type;
        try {
            type = IndexType.valueOf(matcher.group(2).toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                "Unknown index type, expected HASH or TREE: " + matcher.group(2)
            );
        }

        // throws "No such column" for an unknown column
        table.createIndex(columnName, type);

        return new QueryResult(
            new ArrayList<>(),
            String.format("%s index created on %s", type, columnName)
        );
    }

    /**
     * Handle DROP INDEX queries: DROP INDEX ON column.
     *
     * @param query The full DROP INDEX query string to be executed
     * @param table The Table object the query is executed on
     * @return a QueryResult object
     */
    private QueryResult caseDropIndex(String query, Table table) {
        Matcher matcher = Pattern.compile(
            "^DROP\\s+INDEX\\s+ON\\s+(\\S+)$",
            Pattern.CASE_INSENSITIVE
        ).matcher(query.trim());

        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                "Malformed DROP INDEX, expected 'DROP INDEX ON column': " +
                    query
            );
        }

        String columnName = matcher.group(1);

        if (!table.getIndexDefinitions().containsKey(columnName)) {
            throw new IllegalArgumentException(
                "No index on column: " + columnName
            );
        }

        table.dropIndex(columnName);

        return new QueryResult(
            new ArrayList<>(),
            String.format("Index dropped on %s", columnName)
        );
    }

    /**
     * Find the quote that closes a quoted value. Two quotes in a row inside the value stand for one literal quote.
     *
     * @param text The text containing the value
     * @param open The index of the opening quote
     * @return the index of the closing quote, or -1 if the value is never closed
     */
    private static int closingQuote(String text, int open) {
        for (int j = open + 1; j < text.length(); j++) {
            if (text.charAt(j) == '\'') {
                if (j + 1 < text.length() && text.charAt(j + 1) == '\'') {
                    j++; // doubled quote, part of the value
                    continue;
                }

                return j;
            }
        }

        return -1;
    }

    /**
     * Replace every quoted value (quotes included) with '#', keeping the text the same length, so that keywords,
     * parentheses and operators can be searched for without finding ones inside a quoted value.
     * A quote only opens a value when it doesn't follow a letter or digit and is closed later, so a plain
     * apostrophe (name = O'Brien) and an unclosed quote are left alone as ordinary characters.
     *
     * @param text The text to mask
     * @return the masked text, same length as text
     */
    private static String maskQuoted(String text) {
        char[] chars = text.toCharArray();
        int i = 0;
        while (i < chars.length) {
            if (
                chars[i] == '\'' &&
                (i == 0 || !Character.isLetterOrDigit(chars[i - 1]))
            ) {
                int close = closingQuote(text, i);
                if (close != -1) {
                    for (int j = i; j <= close; j++) {
                        chars[j] = '#';
                    }
                    i = close + 1;
                    continue;
                }
            }
            i++;
        }

        return new String(chars);
    }

    /**
     * Turn a value as written in a query into the value it stands for: a value wrapped in single quotes loses the
     * quotes (and a doubled quote inside becomes one quote); anything else is returned unchanged.
     *
     * @param value The value text, already trimmed
     * @return the value without its surrounding quotes
     */
    private static String unquote(String value) {
        if (
            value.length() >= 2 &&
            value.charAt(0) == '\'' &&
            closingQuote(value, 0) == value.length() - 1
        ) {
            return value.substring(1, value.length() - 1).replace("''", "'");
        }

        return value;
    }

    /**
     * Find the index of the first whole-word occurrence of a keyword in a string.
     * Regex word boundaries are used so a keyword embedded inside a longer word is not mistaken for the keyword.
     * Text inside single quotes is skipped, so a quoted value can contain a keyword.
     *
     * @param textUpper The (uppercased) text to search
     * @param keyword The keyword to search for (also uppercased)
     * @return the index of the first whole-word match, or -1 if the keyword is not present as a whole word
     */
    private int indexOfKeyword(String textUpper, String keyword) {
        Matcher matcher = Pattern.compile("\\b" + keyword + "\\b").matcher(
            maskQuoted(textUpper)
        );

        return matcher.find() ? matcher.start() : -1;
    }

    /**
     * Parse the WHERE clause of a query into a WhereClause object, which can be a Condition, NotCondition, or CompoundCondition.
     * Precedence from tightest to loosest is NOT, AND, OR; parentheses override it.
     *
     * @param query The full query string containing the WHERE clause
     * @return a WhereClause object representing the parsed WHERE condition
     */
    private WhereClause getWhereCondition(String query) {
        String whereStr = query
            .substring(indexOfKeyword(query.toUpperCase(), "WHERE") + 5)
            .trim();

        List<String> tokens = tokenizeWhere(whereStr);
        int[] pos = { 0 };

        WhereClause result = parseOrExpression(tokens, pos);

        if (pos[0] < tokens.size()) {
            throw new IllegalArgumentException(
                "Unexpected '" + tokens.get(pos[0]) + "' in WHERE clause"
            );
        }

        return result;
    }

    /**
     * Split a WHERE clause into tokens: parentheses, the keywords AND / OR / NOT, and the plain comparison
     * segments between them (e.g. "gpa > 3.5"). NOT is only treated as a keyword at the start of an operand
     * (at the start, or right after "(", AND, OR or NOT), so it can't be mistaken for part of a value.
     *
     * @param whereStr The text after the WHERE keyword
     * @return the tokens in order; keyword tokens are uppercased, comparison segments are trimmed but otherwise unchanged
     */
    private List<String> tokenizeWhere(String whereStr) {
        List<String> tokens = new ArrayList<>();
        Matcher matcher = Pattern.compile(
            "\\(|\\)|\\bAND\\b|\\bOR\\b|\\bNOT\\b",
            Pattern.CASE_INSENSITIVE
        ).matcher(maskQuoted(whereStr)); // keywords inside a quoted value are part of the value

        int segmentStart = 0;
        while (matcher.find()) {
            String found = matcher.group().toUpperCase();
            String pending = whereStr
                .substring(segmentStart, matcher.start())
                .trim();

            if (found.equals("NOT")) {
                String last = tokens.isEmpty()
                    ? null
                    : tokens.get(tokens.size() - 1);
                boolean startsOperand =
                    pending.isEmpty() &&
                    (last == null ||
                        last.equals("(") ||
                        last.equals("AND") ||
                        last.equals("OR") ||
                        last.equals("NOT"));

                if (!startsOperand) {
                    continue; // part of a column name or value
                }
            }

            if (!pending.isEmpty()) {
                tokens.add(pending);
            }
            tokens.add(found);
            segmentStart = matcher.end();
        }

        String tail = whereStr.substring(segmentStart).trim();
        if (!tail.isEmpty()) {
            tokens.add(tail);
        }

        return tokens;
    }

    /**
     * Parse "a OR b OR ..." (lowest precedence). Chains are left-associative.
     */
    private WhereClause parseOrExpression(List<String> tokens, int[] pos) {
        WhereClause left = parseAndExpression(tokens, pos);

        while (pos[0] < tokens.size() && tokens.get(pos[0]).equals("OR")) {
            pos[0]++;
            left = new CompoundCondition(
                left,
                "OR",
                parseAndExpression(tokens, pos)
            );
        }

        return left;
    }

    /**
     * Parse "a AND b AND ..." (binds tighter than OR). Chains are left-associative.
     */
    private WhereClause parseAndExpression(List<String> tokens, int[] pos) {
        WhereClause left = parseNotExpression(tokens, pos);

        while (pos[0] < tokens.size() && tokens.get(pos[0]).equals("AND")) {
            pos[0]++;
            left = new CompoundCondition(
                left,
                "AND",
                parseNotExpression(tokens, pos)
            );
        }

        return left;
    }

    /**
     * Parse an optional NOT (binds tighter than AND) applied to a parenthesised group or a single comparison.
     */
    private WhereClause parseNotExpression(List<String> tokens, int[] pos) {
        if (pos[0] < tokens.size() && tokens.get(pos[0]).equals("NOT")) {
            pos[0]++;
            return new NotCondition(parseNotExpression(tokens, pos));
        }

        return parsePrimaryExpression(tokens, pos);
    }

    /**
     * Parse a parenthesised sub-expression or a single comparison such as "gpa > 3.5".
     */
    private WhereClause parsePrimaryExpression(List<String> tokens, int[] pos) {
        if (pos[0] >= tokens.size()) {
            throw new IllegalArgumentException(
                "Incomplete WHERE clause: expected a condition"
            );
        }

        String token = tokens.get(pos[0]);

        if (token.equals("(")) {
            pos[0]++;
            WhereClause inner = parseOrExpression(tokens, pos);

            if (pos[0] >= tokens.size() || !tokens.get(pos[0]).equals(")")) {
                throw new IllegalArgumentException(
                    "Missing closing parenthesis in WHERE clause"
                );
            }
            pos[0]++;

            return inner;
        }

        if (
            token.equals(")") ||
            token.equals("AND") ||
            token.equals("OR") ||
            token.equals("NOT")
        ) {
            throw new IllegalArgumentException(
                "Unexpected '" + token + "' in WHERE clause: expected a condition"
            );
        }

        pos[0]++;
        return parseCondition(token);
    }

    /**
     * Parse a condition segment (e.g., "column1 > 5") into a Condition object, handling NOT conditions as well.
     *
     * @param segment The condition segment string to be parsed
     * @return a WhereClause object representing the parsed condition, which can be a Condition or NotCondition
     */
    private WhereClause parseCondition(String segment) {
        String conditionStr = segment.trim();

        // check for NOT
        boolean isNot = false;
        if (conditionStr.toUpperCase().startsWith("NOT ")) {
            // parse the inner condition after NOT
            conditionStr = conditionStr.substring(3).trim();
            isNot = true;
        }

        // check which operator there is (ignoring any inside a quoted value)
        String maskedStr = maskQuoted(conditionStr);
        String operator;
        if (maskedStr.contains("=")) {
            operator = "=";
        } else if (maskedStr.contains(">")) {
            operator = ">";
        } else if (maskedStr.contains("<")) {
            operator = "<";
        } else {
            throw new IllegalArgumentException(
                "Invalid operator in condition: " + conditionStr
            );
        }

        // get colName and value: split at the first operator, the value may contain more of them
        int operatorAt = maskedStr.indexOf(operator);
        String columnName = conditionStr.substring(0, operatorAt).strip();
        String value = conditionStr.substring(operatorAt + 1).strip();
        if (columnName.isEmpty() || value.isEmpty()) {
            throw new IllegalArgumentException(
                "Malformed condition, expected 'column " +
                    operator +
                    " value': " +
                    conditionStr
            );
        }

        Condition condition = new Condition(
            columnName,
            operator,
            unquote(value)
        );

        // if isNot, wrap the condition in a NotCondition
        if (isNot) {
            return new NotCondition(condition);
        } else {
            return condition;
        }
    }

    /**
     * Get the names of the columns getRequestedColumns would return values for, in the same order.
     *
     * @param requestedColumns The requested column names, or just "*" for all of them
     * @param columns The Table's column definitions
     * @return the matching column names
     */
    private List<String> getRequestedColumnNames(
        String[] requestedColumns,
        List<Column> columns
    ) {
        List<String> names = new ArrayList<>();

        if (requestedColumns.length == 1 && requestedColumns[0].equals("*")) {
            for (Column column : columns) {
                names.add(column.getName());
            }

            return names;
        }

        for (String requestedColumn : requestedColumns) {
            for (Column column : columns) {
                if (requestedColumn.trim().equals(column.getName())) {
                    names.add(column.getName());
                }
            }
        }

        return names;
    }

    /**
     * Given a Row and a list of requested column names, return a new Row containing only the values of the requested columns.
     *
     * @param requestedColumns An array of column names that were requested in the SELECT query (or "*" for all columns)
     * @param row The Row object from which to extract the requested column values
     * @param columns The list of Column objects representing the table's column definitions (used to determine column indices)
     * @return a new Row object containing only the values of the requested columns from the input Row
     */
    private Row getRequestedColumns(
        String[] requestedColumns,
        Row row,
        List<Column> columns
    ) {
        List<Object> values = new ArrayList<>();

        // if *, return all columns
        if (requestedColumns.length == 1 && requestedColumns[0].equals("*")) {
            for (int i = 0; i < row.size(); i++) {
                values.add(row.getValue(i));
            }

            return new Row(values);
        }

        // for each requested column name, find its index in the table's column list
        for (String requestedColumn : requestedColumns) {
            for (int i = 0; i < columns.size(); i++) {
                if (requestedColumn.trim().equals(columns.get(i).getName())) {
                    values.add(row.getValue(i));
                }
            }
        }

        return new Row(values);
    }
}
