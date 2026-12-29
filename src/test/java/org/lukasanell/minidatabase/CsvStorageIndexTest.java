package org.lukasanell.minidatabase;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class CsvStorageIndexTest {

    @TempDir
    Path tempDir;

    private String csvPath;
    private Path idxPath;
    private Table original;

    @BeforeEach
    void setUp() {
        csvPath = tempDir.resolve("students.csv").toString();
        idxPath = Path.of(CsvStorage.indexFilePath(csvPath));

        List<Column> columns = List.of(
            new Column("id", DataType.INTEGER),
            new Column("name", DataType.STRING),
            new Column("gpa", DataType.DOUBLE)
        );
        original = new Table("students", columns);
        original.addRow(new Row(List.of(1, "Alice", 3.9)));
        original.addRow(new Row(List.of(2, "Bob", 3.4)));
        original.addRow(new Row(List.of(3, "Carol", 3.7)));
    }

    @Test
    void testIndexFilePathAppendsIdx() {
        assertEquals("data/p.csv.idx", CsvStorage.indexFilePath("data/p.csv"));
    }

    @Test
    void testSaveWritesDefinitionsOnly() throws IOException {
        original.createIndex("id", IndexType.HASH);
        original.createIndex("gpa", IndexType.TREE);
        CsvStorage.saveTable(original, csvPath);

        assertEquals(List.of("id:HASH", "gpa:TREE"), Files.readAllLines(idxPath));
    }

    @Test
    void testSaveWithoutIndexesWritesNoIndexFile() throws IOException {
        CsvStorage.saveTable(original, csvPath);
        assertFalse(Files.exists(idxPath));
    }

    @Test
    void testLoadRebuildsIndexesFromRows() throws IOException {
        original.createIndex("id", IndexType.HASH);
        original.createIndex("gpa", IndexType.TREE);
        CsvStorage.saveTable(original, csvPath);

        Table loaded = CsvStorage.loadTable("students", csvPath);

        assertEquals(
            Map.of("id", IndexType.HASH, "gpa", IndexType.TREE),
            loaded.getIndexDefinitions()
        );
        assertEquals(1, loaded.getHashIndex("id").lookup(2).size());
        assertEquals(2, loaded.getTreeIndex("gpa").lookupRange(3.5, 4.0).size());
    }

    @Test
    void testLoadedIndexPointsAtLoadedRows() throws IOException {
        original.createIndex("id", IndexType.HASH);
        CsvStorage.saveTable(original, csvPath);

        Table loaded = CsvStorage.loadTable("students", csvPath);

        assertSame(
            loaded.getRows().get(0),
            loaded.getHashIndex("id").lookup(1).get(0)
        );
    }

    @Test
    void testLoadWithoutIndexFileHasNoIndexes() throws IOException {
        CsvStorage.saveTable(original, csvPath);
        Table loaded = CsvStorage.loadTable("students", csvPath);
        assertTrue(loaded.getIndexDefinitions().isEmpty());
    }

    @Test
    void testSavingAfterDroppingAllIndexesRemovesIndexFile()
        throws IOException {
        original.createIndex("id", IndexType.HASH);
        CsvStorage.saveTable(original, csvPath);
        assertTrue(Files.exists(idxPath));

        original.dropIndex("id");
        CsvStorage.saveTable(original, csvPath);
        assertFalse(Files.exists(idxPath));
        assertTrue(
            CsvStorage.loadTable("students", csvPath)
                .getIndexDefinitions()
                .isEmpty()
        );
    }

    @Test
    void testSavingAfterDroppingOneIndexKeepsTheOther() throws IOException {
        original.createIndex("id", IndexType.HASH);
        original.createIndex("gpa", IndexType.TREE);
        original.dropIndex("id");
        CsvStorage.saveTable(original, csvPath);

        Table loaded = CsvStorage.loadTable("students", csvPath);
        assertEquals(
            Map.of("gpa", IndexType.TREE),
            loaded.getIndexDefinitions()
        );
    }

    @Test
    void testRoundTripKeepsIndexesWorkingForQueries() throws IOException {
        original.createIndex("id", IndexType.HASH);
        CsvStorage.saveTable(original, csvPath);
        Table loaded = CsvStorage.loadTable("students", csvPath);

        new QueryParser().execute(
            "DELETE FROM students WHERE id = 2",
            loaded
        );
        assertEquals(0, loaded.getHashIndex("id").lookup(2).size());
    }

    // --- bad index files ---

    @Test
    void testLoadWithUnknownColumnInIndexFileThrows() throws IOException {
        CsvStorage.saveTable(original, csvPath);
        Files.writeString(idxPath, "missing:HASH\n");
        assertThrows(IOException.class, () ->
            CsvStorage.loadTable("students", csvPath)
        );
    }

    @Test
    void testLoadWithUnknownIndexTypeThrows() throws IOException {
        CsvStorage.saveTable(original, csvPath);
        Files.writeString(idxPath, "id:BITMAP\n");
        assertThrows(IOException.class, () ->
            CsvStorage.loadTable("students", csvPath)
        );
    }

    @Test
    void testLoadWithMalformedIndexLineThrows() throws IOException {
        CsvStorage.saveTable(original, csvPath);
        Files.writeString(idxPath, "just-a-column\n");
        assertThrows(IOException.class, () ->
            CsvStorage.loadTable("students", csvPath)
        );
    }

    @Test
    void testLoadIgnoresBlankLinesInIndexFile() throws IOException {
        CsvStorage.saveTable(original, csvPath);
        Files.writeString(idxPath, "\nid:HASH\n\n");
        Table loaded = CsvStorage.loadTable("students", csvPath);
        assertEquals(Map.of("id", IndexType.HASH), loaded.getIndexDefinitions());
    }
}
