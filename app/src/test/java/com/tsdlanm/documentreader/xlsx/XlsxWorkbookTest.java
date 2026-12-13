package com.tsdlanm.documentreader.xlsx;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.tsdlanm.documentreader.TestFiles;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.util.zip.ZipFile;

public class XlsxWorkbookTest {
    private Locale saved;

    @Before
    public void setUp() {
        saved = Locale.getDefault();
        Locale.setDefault(Locale.US);
    }

    @After
    public void tearDown() {
        Locale.setDefault(saved);
    }

    @Test
    public void searchFindsTextAndFormattedNumbers() throws Exception {
        try (ZipFile zip = TestFiles.zip("sample.xlsx")) {
            SheetData s = XlsxWorkbook.open(zip, TestFiles.XML).loadSheet(0, 1_000_000);
            java.util.concurrent.atomic.AtomicBoolean no = new java.util.concurrent.atomic.AtomicBoolean();
            // Ignores case, and reports row and column.
            assertArrayEquals(new int[]{0, 0}, s.search("nAMa", no));
            // Numbers are searched as shown, not as stored.
            assertArrayEquals(new int[]{1, 1}, s.search("1,234.5", no));
            assertArrayEquals(new int[]{7, 3}, s.search("gabung", no));
            assertEquals(0, s.search("tidak-ada-ini", no).length);
            assertEquals(0, s.search("", no).length);
            no.set(true);
            assertNull(s.search("a", no));
        }
    }

    @Test
    public void readsSheetsAndCells() throws Exception {
        try (ZipFile zip = TestFiles.zip("sample.xlsx")) {
            assertTrue(XlsxWorkbook.isXlsx(zip));
            XlsxWorkbook wb = XlsxWorkbook.open(zip, TestFiles.XML);
            // The hidden sheet is left out.
            assertEquals(2, wb.sheets.size());
            assertEquals("Data", wb.sheets.get(0).name);
            assertEquals("Kosong", wb.sheets.get(1).name);

            SheetData s = wb.loadSheet(0, 1_000_000);
            assertFalse(s.truncated);
            assertEquals("Nama", s.text(0, 0));
            assertTrue(s.style(0, 0).bold);
            assertEquals(0xFFFFFF00, s.style(0, 0).fillColor);
            assertEquals("1,234.50", s.text(1, 1));
            assertTrue(s.isNumber(1, 1));
            assertEquals("25.6%", s.text(2, 1));
            assertEquals("Mar 15, 2024", s.text(3, 1));
            assertEquals("TRUE", s.text(4, 1));
            assertEquals("0.3", s.text(1, 2));
            assertEquals("Gabung", s.text(7, 3));
            assertNull(s.text(0, 5));
            assertEquals(1, s.merges.size());
            assertArrayEquals(new int[]{7, 3, 8, 5}, s.merges.get(0));
            assertEquals(9, s.rowCount);
            assertEquals(6, s.colCount);
            // Column A was widened to 20 characters.
            assertTrue(s.colWidths[0] > s.colWidths[1]);

            assertTrue(wb.loadSheet(1, 1_000_000).isEmpty());
        }
    }

    @Test
    public void truncatesAtCellLimit() throws Exception {
        try (ZipFile zip = TestFiles.zip("sample.xlsx")) {
            XlsxWorkbook wb = XlsxWorkbook.open(zip, TestFiles.XML);
            SheetData s = wb.loadSheet(0, 3);
            assertTrue(s.truncated);
        }
    }

    private static void put(ZipOutputStream zip, String name, String xml) throws Exception {
        zip.putNextEntry(new ZipEntry("xl/" + name));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    @Test
    public void sparseSharedTextAndFilteringSurviveCancelledSheetChanges() throws Exception {
        File file = File.createTempFile("sparse", ".xlsx");
        try {
            try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
                put(out, "workbook.xml", "<workbook><sheets><sheet id='a'/></sheets></workbook>");
                put(out, "_rels/workbook.xml.rels", "<Relationships><Relationship Id='a' Type='r/worksheet'"
                        + " Target='sheet.xml'/></Relationships>");
                put(out, "sharedStrings.xml", "<sst><si><t>First</t></si><si><t>Unused</t></si>"
                        + "<si><r><rPr><b/></rPr><t>Last</t></r></si></sst>");
                put(out, "sheet.xml", "<worksheet><sheetData>"
                        + "<row r='1'><c r='A1' t='s'><v>2</v></c></row>"
                        + "<row r='2'><c r='A2' t='s'><v>0</v></c></row>"
                        + "<row r='3'><c r='A3' t='s'><v>2</v></c></row>"
                        + "<row r='4'><c r='A4'><v>5</v></c></row>"
                        + "</sheetData><autoFilter ref='A1:A4'/></worksheet>");
            }
            try (ZipFile zip = new ZipFile(file)) {
                XlsxWorkbook book = XlsxWorkbook.open(zip, TestFiles.XML);
                AtomicBoolean stop = new AtomicBoolean(true);
                org.junit.Assert.assertThrows(java.io.InterruptedIOException.class, () -> book.loadSheet(0, 3, stop));
                stop.set(false);
                for (int n = 0; n < 2; n++) {
                    SheetData data = book.loadSheet(0, 3, stop);
                    assertEquals(3, data.rowCount);
                    assertTrue(data.truncated);
                    assertEquals("Last", data.text(0, 0));
                    assertTrue(data.style(0, 0).bold);
                    assertEquals("First", data.text(1, 0));
                    assertEquals("Last", data.text(2, 0));
                    assertEquals(2, data.filterValues(0).size());
                    RowAxis filtered = data.filteredHeights(java.util.Collections.singletonMap(0,
                            java.util.Collections.singleton("Last")), stop);
                    assertEquals(0f, filtered.height(1), 0f);
                    assertTrue(data.rowHeights.height(1) > 0);
                    assertTrue(filtered.height(2) > 0);
                    assertNull(data.filterValues(0, new AtomicBoolean(true)));
                }
            }
        } finally {
            file.delete();
        }
    }

    @Test
    public void lastExcelRowDoesNotAllocateTheGap() throws Exception {
        File file = File.createTempFile("gap", ".xlsx");
        try {
            try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
                put(out, "workbook.xml", "<workbook><sheets><sheet id='a'/></sheets></workbook>");
                put(out, "_rels/workbook.xml.rels", "<Relationships><Relationship Id='a' Type='r/worksheet'"
                        + " Target='sheet.xml'/></Relationships>");
                put(out, "sheet.xml", "<worksheet><sheetData>"
                        + "<row r='1'><c r='A1' t='str'><v>Name</v></c></row>"
                        + "<row r='50'/>"
                        + "<row r='1048576' customHeight='1' ht='30'><c r='A1048576' t='str'><v>Bottom</v></c></row>"
                        + "</sheetData><autoFilter ref='A1:A1048576'/></worksheet>");
            }
            try (ZipFile zip = new ZipFile(file)) {
                SheetData sheet = XlsxWorkbook.open(zip, TestFiles.XML).loadSheet(0, 100);
                assertEquals(1048576, sheet.rowCount);
                assertEquals(2, sheet.storedRowCount());
                assertEquals(2, sheet.rowHeights.runCount());
                assertNull(sheet.text(500000, 0));
                assertEquals("Bottom", sheet.text(1048575, 0));
                assertArrayEquals(new int[]{1048575, 0}, sheet.search("Bottom", new AtomicBoolean()));
                assertEquals(2, sheet.filterValues(0).size());
                RowAxis axis = sheet.rowHeights.pixels(2f, 10, 30);
                assertEquals(1048575, axis.find(axis.at(1048575)));
                assertEquals(60f, axis.height(1048575), 0f);
                sheet.filters.put(0, java.util.Collections.singleton("Bottom"));
                sheet.applyFilter();
                assertEquals(1048575, sheet.rowHeights.next(0));
                assertEquals(1048575, sheet.rowHeights.find(15));
                assertEquals(45f, sheet.rowHeights.at(1048576), 0f);
                sheet.filters.clear();
                sheet.applyFilter();
                assertEquals(15f, sheet.rowHeights.height(500000), 0f);
            }
        } finally {
            file.delete();
        }
    }

    @Test
    public void cellReferences() {
        assertEquals(0, XlsxWorkbook.parseColumn("A1"));
        assertEquals(27, XlsxWorkbook.parseColumn("AB12"));
        assertEquals(2, XlsxWorkbook.parseColumn("$C$3"));
        assertArrayEquals(new int[]{0, 0, 1, 2}, XlsxWorkbook.parseRange("A1:C2"));
        assertEquals("A", SheetData.columnName(0));
        assertEquals("AA", SheetData.columnName(26));
        assertEquals("XFD", SheetData.columnName(16383));
    }

    @Test
    public void numberFormats() {
        assertEquals("1234.5", NumberFormat.general(1234.5));
        assertEquals("0.3", NumberFormat.general(0.1 + 0.2));
        assertEquals("1.23457E+11", NumberFormat.general(123456789012.0));
        assertEquals("1,000", NumberFormat.builtin(3).format(1000, false));
        assertEquals("12%", NumberFormat.builtin(9).format(0.12, false));
        assertEquals("Rp1,500", NumberFormat.parse("[$Rp-421]#,##0").format(1500, false));
        assertEquals("5 kg", NumberFormat.parse("0 \"kg\"").format(5, false));
        assertTrue(NumberFormat.parse("dd/mm/yyyy").isDate());
        assertEquals(NumberFormat.TIME, NumberFormat.parse("h:mm").kind);
        assertEquals(NumberFormat.TIME, NumberFormat.parse("mm:ss").kind);
        assertEquals(NumberFormat.DATE, NumberFormat.parse("mmm-yy").kind);
        assertEquals(NumberFormat.GENERAL, NumberFormat.parse("General").kind);
    }
}
