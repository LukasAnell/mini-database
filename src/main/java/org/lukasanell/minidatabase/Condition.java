package org.lukasanell.minidatabase;

import java.util.List;

/**
 * The Condition class represents a condition used in SQL queries, such as in WHERE clauses.
 * The object represents the column name, operator, and value for a specific condition.
 *
 * Use this class to store information about a condition in a query.
 *
 * Example usage:
 * {@snippet :
 * // Example: WHERE price > 10
 * Condition condition = new Condition("price", ">", "10");
 * }
 *
 * @author LukasAnell
 * @version 1.0
 * @since 2026.05.07
 */
public class Condition implements WhereClause {

    private String columnName;
    private String operator;
    private String value;

    /**
     * Create a Condition with the given column name, operator, and value
     *
     * @param columnName The name of the column to which the condition applies (e.g. "price")
     * @param operator The operator for the condition (e.g. ">", "{@literal <}", "=", "!=")
     * @param value The value to compare against (e.g. "10")
     */
    public Condition(String columnName, String operator, String value) {
        this.columnName = columnName;
        this.operator = operator;
        this.value = value;
    }

    /**
     * Test whether the given Row satisfies this Condition
     *
     * @param row The Row to test against this Condition
     * @param columns The Table's column definitions, used to resolve the name to its index and type
     * @return true if the Row satisfies this Condition, false otherwise
     */
    @Override
    public boolean test(Row row, List<Column> columns) {
        // find which column index matches condition's colName
        int index = -1;
        for (int i = 0; i < columns.size(); i++) {
            if (this.columnName.equals(columns.get(i).getName())) {
                index = i;
                break;
            }
        }

        if (index == -1) {
            throw new IllegalArgumentException(
                "Column not found: " + this.columnName
            );
        }

        // get value from row at index
        DataType type = columns.get(index).getType();
        // an Integer stored in a DOUBLE column is compared as a Double
        Object rowValue = Table.indexKey(row.getValue(index), type);

        // convert value to DataType
        Object conditionValueCasted = castValue(type);

        // check if rowValue and conditionValueCasted can be Compared
        if (
            !(
                rowValue instanceof Comparable &&
                conditionValueCasted instanceof Comparable
            )
        ) {
            return false;
        }

        // create Comparable version of rowValue, to be used when comparing with =, >, <
        @SuppressWarnings("unchecked")
        Comparable<Object> c1 = (Comparable<Object>) rowValue;

        // compare using =, >, <
        // (STRING compares alphabetically and is case-sensitive; BOOLEAN has no ordering, so only = works)
        if (type == DataType.BOOLEAN && isOrderingOperator()) {
            throw new IllegalArgumentException(
                "Operator " +
                this.operator +
                " is not supported on BOOLEAN column: " +
                this.columnName
            );
        }

        switch (this.operator) {
            case ">":
                return c1.compareTo(conditionValueCasted) > 0;
            case "<":
                return c1.compareTo(conditionValueCasted) < 0;
        }

        // compare with =
        return c1.compareTo(conditionValueCasted) == 0;
    }

    private boolean isOrderingOperator() {
        return this.operator.equals(">") || this.operator.equals("<");
    }

    /**
     * Convert this Condition's value text to the Java type used for a column of the given DataType
     *
     * @param type The DataType of the column this Condition applies to
     * @return the value as a String, Integer, Double or Boolean
     * @throws NumberFormatException if the value is not a valid number for an INTEGER or DOUBLE column
     */
    Object castValue(DataType type) {
        return switch (type) {
            case STRING -> value;
            case INTEGER -> Integer.parseInt(value);
            case DOUBLE -> Double.parseDouble(value);
            case BOOLEAN -> Boolean.parseBoolean(value);
        };
    }

    /**
     * Get the column name for this condition
     *
     * @return the column name for this condition
     */
    public String getColumnName() {
        return columnName;
    }

    /**
     * Get the operator for this condition
     *
     * @return the operator for this condition
     */
    public String getOperator() {
        return operator;
    }

    /**
     * Get the value for this condition
     *
     * @return the value for this condition
     */
    public String getValue() {
        return value;
    }
}
