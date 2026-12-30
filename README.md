# mini-database

---

## Project Summary

This is a small project that has served as practice implementing a relational database engine in Java. My goal with this was to support a few simple types, data persistence with CSV files, a few simple SQL-like queries, hash and tree indexing, and transaction management with rollbacks.

---

## Documentation
Javadoc is available at [lukasanell.github.io/mini-database](https://lukasanell.github.io/mini-database)

---

## Features

- Typed columns (`INTEGER`, `DOUBLE`, `STRING`, `BOOLEAN`)
- CSV saving and loading
- SQL-like queries including: `SELECT`, `INSERT`, `DELETE`, `UPDATE`, with optional `WHERE` clauses (including `AND`/`OR`/`NOT` and parentheses), `ORDER BY` and `LIMIT`/`OFFSET`
- A `Database` of named tables, with inner `JOIN` queries
- Hash indexing for fast equality lookups (`CREATE INDEX ON column USING HASH`)
- Tree indexing for sorted and range-based lookups (`CREATE INDEX ON column USING TREE`)
- Transactions that support commits and rollbacks
- Type enforcement on INSERT
- Interactive REPL for querying tables directly from the command line, with `BEGIN`/`COMMIT`/`ROLLBACK` and `SAVE`/`LOAD`

## Project Structure

```
❯ tree --dirsfirst --gitignore
.
├── lib
│   └── junit-platform-console-standalone-1.10.2.jar
├── src
│   ├── main
│   │   ├── java
│   │   │   └── org
│   │   │       └── lukasanell
│   │   │           └── minidatabase
│   │   │               ├── Column.java
│   │   │               ├── CompoundCondition.java
│   │   │               ├── Condition.java
│   │   │               ├── CsvStorage.java
│   │   │               ├── DataType.java
│   │   │               ├── Database.java
│   │   │               ├── HashIndex.java
│   │   │               ├── Main.java
│   │   │               ├── NotCondition.java
│   │   │               ├── QueryParser.java
│   │   │               ├── QueryResult.java
│   │   │               ├── Row.java
│   │   │               ├── Table.java
│   │   │               ├── Transaction.java
│   │   │               ├── TreeIndex.java
│   │   │               ├── TypeMismatchException.java
│   │   │               └── WhereClause.java
│   │   └── resources
│   └── test
│       ├── java
│       │   └── org
│       │       └── lukasanell
│       │           └── minidatabase
│       │               ├── CsvStorageTest.java
│       │               ├── IndexTest.java
│       │               ├── QueryParserTest.java
│       │               ├── TableTest.java
│       │               ├── TransactionTest.java
│       │               ├── TypeEnforcementTest.java
│       │               ├── UpdateQueryTest.java
│       │               └── WhereClauseTest.java
│       └── resources
│           └── test_students.csv
├── LICENSE
├── README.md
└── pom.xml
```

---

## How to Build and Run

### Manual

**Compile sources:**
```bash
javac -cp lib/junit-platform-console-standalone-1.10.2.jar src/main/java/org/lukasanell/minidatabase/*.java -d bin/
```

**Compile tests:**
```bash
javac -cp lib/junit-platform-console-standalone-1.10.2.jar:bin/ src/test/java/org/lukasanell/minidatabase/*.java -d bin/
```

**Run the interactive REPL:**
```bash
java -cp bin/ org.lukasanell.minidatabase.Main
```

**Run tests:**
```bash
java -jar lib/junit-platform-console-standalone-1.10.2.jar --class-path bin/ --scan-class-path
```

---

### With Maven (recommended)

**Compile sources:**
```bash
mvn compile
```

**Run the interactive REPL:**
```bash
mvn exec:java -Dexec.mainClass="org.lukasanell.minidatabase.Main"
```
This starts a prompt where you can type queries directly (`SELECT`, `INSERT`, `DELETE`, `UPDATE`, `CREATE INDEX`, `DROP INDEX`) against an in-memory `Database` with two empty tables, `students (id, name, gpa)` and `enrollments (student_id, course)`; queries must name one of them. Type `exit` or `quit` to end the session. The tables start empty, so `INSERT` some rows first. Malformed queries print an error and don't end the session. The demo tables are hardcoded in `Main.java`. Besides queries, the REPL understands these commands (handled by `Session`):

```
BEGIN
COMMIT
ROLLBACK
SAVE tableName path/to/file.csv
LOAD tableName path/to/file.csv
```

`BEGIN` snapshots every table's rows and index definitions so `ROLLBACK` can restore them all (including undoing `CREATE INDEX` / `DROP INDEX`); `COMMIT` keeps the changes. `SAVE` writes a table and its index definitions; `LOAD` reads a CSV into a table with that name, replacing any table that already has it. The path is everything after the table name, so it may contain spaces.

**Run tests:**
```bash
mvn test
```

---

## Query Syntax

### SELECT
```sql
SELECT * FROM tableName
SELECT col1, col2 FROM tableName
SELECT * FROM tableName WHERE column = value
SELECT * FROM tableName WHERE column > value
SELECT * FROM tableName WHERE column < value
SELECT * FROM tableName WHERE column1 = value1 AND column2 = value2
SELECT * FROM tableName WHERE column1 = value1 OR column2 = value2
SELECT * FROM tableName WHERE NOT column = value
SELECT * FROM tableName WHERE column1 = value1 AND (column2 = value2 OR column3 = value3)
SELECT * FROM tableName ORDER BY column
SELECT * FROM tableName WHERE column > value ORDER BY column1 DESC, column2 ASC
SELECT * FROM tableName ORDER BY column LIMIT 10 OFFSET 20
```

`ORDER BY` goes last, takes one or more columns, and each defaults to `ASC`. Numbers sort numerically, strings case-sensitively, and `false` before `true`; rows that tie keep their table order. You can order by a column you didn't select. In a `JOIN` query, write the columns as `table.column`.

`LIMIT n [OFFSET m]` goes after `ORDER BY` (at the very end), skips the first `m` rows (default 0) and keeps at most `n`. It works on `SELECT` and `JOIN` queries and is applied after `WHERE` and `ORDER BY`; without `ORDER BY` the rows come back in table order (or index key order for an indexed range). Both numbers must be whole numbers.

`WHERE` clauses also work the same way for `DELETE` and `UPDATE` (see below).

`AND` and `OR` chains can be any length (`a = 1 AND b = 2 AND c = 3`), and `NOT` can prefix a single condition or a parenthesised group (`NOT a = 1 AND b = 2`, `NOT (a = 1 OR b = 2)`). `AND` and `OR` can be mixed: `NOT` binds tightest, then `AND`, then `OR`, so `a = 1 OR b = 2 AND c = 3` means `a = 1 OR (b = 2 AND c = 3)`. Use parentheses to change the grouping. Unbalanced parentheses or a dangling operator throw an `IllegalArgumentException`.

**Quoted values:** wrap a value in single quotes when it contains a word the parser would read as part of the query, such as `join`, `order by`, `limit`, `and`, `or`, `not`, `where`, parentheses, or `=`/`<`/`>`: `WHERE name = 'order by'`, `SET note = 'a=b'`, `INSERT INTO students VALUES 1, 'x or y', 3.5`. The quotes are not part of the value, and two quotes in a row inside a quoted value stand for one quote (`'it''s'`). Unquoted values work as before, including an ordinary apostrophe (`name = O'Brien`). Quoting does not allow commas in values: `INSERT` still splits on `, ` and CSV files have no escaping.

### JOIN
```sql
SELECT * FROM a JOIN b ON a.col = b.col
SELECT a.col1, b.col2 FROM a JOIN b ON a.col = b.col WHERE b.col2 = value
```
Needs a `Database` (`parser.execute(query, database)`), which holds tables by name. Only an inner join of two different tables on one equality is supported; the two `ON` columns must have the same type. Write columns as `table.column` in the column list and in `WHERE`. Result rows are in the left table's order. With a `Database`, `CREATE INDEX` / `DROP INDEX` name the column as `table.column` (`CREATE INDEX ON students.gpa USING TREE`).

### INSERT
```sql
INSERT INTO tableName VALUES val1, val2, val3
```

### DELETE
```sql
DELETE FROM tableName
DELETE FROM tableName WHERE column = value
```

### CREATE INDEX / DROP INDEX
```sql
CREATE INDEX ON column USING HASH
CREATE INDEX ON column USING TREE
DROP INDEX ON column
```

A column has one index; creating another replaces it. Index definitions are saved with the table (see below).

### UPDATE
```sql
UPDATE tableName SET column = value
UPDATE tableName SET column = value WHERE column2 = value2
```
(Note: Right now, the table name in the query isn't validated against the target `Table` object. The query is always executed against whichever `Table` is passed to `execute(query, table)`. With `execute(query, database)` the table is looked up by name.)

**Notes:**
- Keywords are case-insensitive, but values are case-sensitive
- `WHERE` supports `=`, `<`, `>`
    - `<` and `>` can be used for `INTEGER` and `DOUBLE` (numeric order) and `STRING` (alphabetical, case-sensitive)
    - For `BOOLEAN`, only `=` can be used; `<` and `>` give an error
- `WHERE` supports chaining conditions with `AND` and `OR` (precedence `NOT` > `AND` > `OR`), grouping with parentheses, and negating with `NOT`
- Column values must not contain commas

---

## Design Decisions

**Word-boundary-safe keyword parsing** \
`QueryParser` originally detected keywords like `WHERE`, `FROM`, and `SET` with plain `String.contains()`/`indexOf()`, which breaks the moment a table or column name contains the keyword as a substring (e.g. a table named `nowhere` would be misread as having a `WHERE` clause). I added a small `indexOfKeyword()` helper using a `\bKEYWORD\b` regex and use it everywhere a keyword's position needs to be found, so keywords are only ever matched as whole words.

**Snapshot-based undo log for Transaction** \
Initially, I had logic to store inverse queries as Strings or some other operation that would reverse the given operation. However, my implementation was way too complex (in my opinion), so the current implementation simply captures a snapshot of the table's row list before a given change as a `Runnable` lambda. When a rollback is called, they're replayed in reverse order. I think this simpler, but much more memory intensive implementation is much easier for now and doesn't rely on the query parser.

**Two index types for quick access** \
`HashIndex` uses a `HashMap`, so it should ideally be used for exact-match lookups in O(1) average time. `TreeIndex` uses a `TreeMap` with a `Comparable` based comparator, which keeps key entries in it sorted. Using TreeMap as an index type allows for range queries on the data with `subMap`. Both index types are built eagerly at construction time. A `Table` can own indexes via `createIndex(column, IndexType.HASH | IndexType.TREE)` (one per column) and keeps them in sync on `INSERT`, `DELETE`, `UPDATE` and rollback; fetch them with `getHashIndex(column)` / `getTreeIndex(column)`. `SELECT`, `DELETE` and `UPDATE` use them to find the rows for `WHERE`: `=` with either type, `>`/`<` on numbers and strings with a `TreeIndex` (a `SELECT`'s rows come back in key order), and `AND` when one side is indexed; `OR` and `NOT` scan every row. `JOIN` queries don't use indexes yet. `CREATE INDEX` / `DROP INDEX` queries manage them. After editing the list returned by `getRows()` directly, call `rebuildIndexes()`. `CsvStorage.saveTable` writes the index definitions to a `.idx` file next to the CSV and `loadTable` rebuilds them.

**`QueryParser` is stateless** \
`QueryParser` doesn't retain any data about a Table or its data. Its `execute` method takes in both the query string and the target table as arguments, which means it's safe to reuse a single Parser object across multiple tables and transactions.

**CSV for persistent storage** \
I thought a CSV would be the best for this because it's a simple plaintext representation of the database. The first line of each CSV file encodes the column names and types (e.g. `id:INTEGER,name:STRING`), which means the in-memory database schema can be easily reconstructed on load without having to store any other metadata.

---

## Limitations

- `WHERE` clauses support `AND`, `OR`, `NOT` and parentheses. Precedence is `NOT`, then `AND`, then `OR`; use parentheses to override it. An unquoted value cannot contain parentheses or the standalone words `AND`/`OR`/`NOT`, and a trailing unquoted value that reads as `ORDER BY` or `LIMIT` text, or a bare `join` in a `Database` query, is misread; wrap such values in single quotes (see *Quoted values*).
- Values in queries and in CSV files cannot contain commas
- Only index *definitions* are saved (to `<file>.csv.idx`, one `column:TYPE` line each); the indexes themselves are rebuilt from the rows on load. Editing the CSV by hand is fine, but removing a column that an index file names makes `loadTable` throw an `IOException`
- No support for `NULL` values
- The REPL's two starting tables are hardcoded and start empty (use `LOAD` to bring in others)
- A REPL transaction snapshots every table at `BEGIN`, and `LOAD` isn't allowed inside a transaction
- `JOIN` supports only an inner join of two different tables on one `=`; columns and `WHERE` conditions in a join must be written `table.column`

---

## (Possible) Future Updates

- Wire `LOAD`/`SAVE` (via `CsvStorage`) and `BEGIN`/`COMMIT`/`ROLLBACK` (via `Transaction`) into the REPL. Currently, the REPL only supports direct queries against a single in-memory table
- Support multiple tables with `JOIN` queries
