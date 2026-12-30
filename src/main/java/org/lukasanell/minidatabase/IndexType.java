package org.lukasanell.minidatabase;

/**
 * The kinds of index a Table can maintain on a column.
 *
 * HASH gives fast equality lookups (see {@link HashIndex}).
 * TREE keeps keys sorted and supports range lookups (see {@link TreeIndex}).
 *
 * @author LukasAnell
 * @version 1.0
 * @since 2026.12.29
 */
public enum IndexType {
    /** Hash index: fast equality lookups. */
    HASH,
    /** Tree index: sorted keys, supports range lookups. */
    TREE,
}
