package com.tsdlanm.documentreader.docx;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.tsdlanm.documentreader.TestFiles;
import com.tsdlanm.documentreader.docx.DocModel.Block;
import com.tsdlanm.documentreader.docx.DocModel.Image;
import com.tsdlanm.documentreader.docx.DocModel.Paragraph;
import com.tsdlanm.documentreader.docx.DocModel.Run;
import com.tsdlanm.documentreader.docx.DocModel.Table;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;

public class DocxParserTest {

    private static List<Paragraph> paragraphs(DocModel.Document doc) {
        List<Paragraph> out = new ArrayList<>();
        for (Block b : doc.blocks) if (b instanceof Paragraph) out.add((Paragraph) b);
        return out;
    }

    private static Paragraph find(DocModel.Document doc, String text) {
        for (Paragraph p : paragraphs(doc)) if (p.plainText().contains(text)) return p;
        throw new AssertionError("No paragraph with " + text);
    }

    @Test
    public void pageModeConsumesTheLastSectionEvenWithTinyBatches() throws Exception {
        try (ZipFile zip = TestFiles.zip("sample.docx")) {
            DocModel.Document expected = DocxParser.parse(zip, TestFiles.XML);
            DocModel.Document actual = DocxParser.readForPages(zip, TestFiles.XML, 1);
            assertTrue(actual.blocks.size() > 1);
            assertEquals(expected.blocks.size(), actual.blocks.size());
            assertEquals(expected.lastSection.pageWidth, actual.lastSection.pageWidth);
            assertEquals(expected.lastSection.pageHeight, actual.lastSection.pageHeight);
            assertEquals(expected.evenAndOddHeaders, actual.evenAndOddHeaders);
            List<Paragraph> a = paragraphs(actual), b = paragraphs(expected);
            assertEquals(b.size(), a.size());
            for (int i = 0; i < a.size(); i++) {
                assertEquals(b.get(i).plainText(), a.get(i).plainText());
                assertEquals(b.get(i).listPrefix, a.get(i).listPrefix);
            }
        }
    }

    @Test
    public void readingRowsStayStableAcrossBatchBoundaries() throws Exception {
        try (ZipFile zip = TestFiles.zip("sample.docx");
             DocxParser reader = DocxParser.open(zip, TestFiles.XML)) {
            int read = 0, expected = 0;
            for (Block b : DocxParser.parse(zip, TestFiles.XML).blocks) {
                if (b instanceof Image) {
                    Image image = (Image) b;
                    if (image.part != null) expected++;
                    expected += image.beside.size();
                } else if (b instanceof DocModel.TextBox) expected += ((DocModel.TextBox) b).blocks.size();
                else if (b instanceof Paragraph || b instanceof Table) expected++;
            }
            while (reader.hasMore()) {
                for (Block b : reader.next(2).blocks) read += DocModel.readingRows(b);
            }
            assertTrue(read > 0);
            assertEquals(expected, read);
        }
    }

    @Test
    public void resumeBodyPreservesNumberingOrderAndFinalSection() throws Exception {
        try (ZipFile zip = TestFiles.zip("sample.docx");
             DocxParser reader = DocxParser.open(zip, TestFiles.XML)) {
            DocModel.Document partial = reader.next(1);
            assertTrue(reader.hasMore());
            while (reader.hasMore()) partial.append(reader.next(1), false);
            DocModel.Document complete = DocxParser.parse(zip, TestFiles.XML);
            assertEquals(complete.blocks.size(), partial.blocks.size());
            assertEquals(complete.lastSection.pageWidth, partial.lastSection.pageWidth);
            List<Paragraph> expected = paragraphs(complete);
            List<Paragraph> actual = paragraphs(partial);
            assertEquals(expected.size(), actual.size());
            for (int i = 0; i < expected.size(); i++) {
                assertEquals(expected.get(i).plainText(), actual.get(i).plainText());
                assertEquals(expected.get(i).listPrefix, actual.get(i).listPrefix);
            }
        }
    }

    @Test
    public void parsesSampleDocument() throws Exception {
        try (ZipFile zip = TestFiles.zip("sample.docx")) {
            assertTrue(DocxParser.isDocx(zip));
            DocModel.Document doc = DocxParser.parse(zip, TestFiles.XML);

            Paragraph title = find(doc, "Judul Dokumen");
            assertEquals(1, title.heading);

            Paragraph body = find(doc, "Teks biasa");
            Run bold = null, red = null;
            for (Run r : body.runs) {
                if (r.text.toString().equals("tebal")) bold = r;
                if (r.text.toString().equals("miring merah")) red = r;
            }
            assertNotNull(bold);
            assertTrue(bold.bold);
            assertNotNull(red);
            assertTrue(red.italic);
            assertEquals(0xFFFF0000, red.color);

            assertEquals(DocModel.ALIGN_CENTER, find(doc, "Tengah").align);
            assertEquals("•", find(doc, "Butir satu").listPrefix);
            assertEquals("1.", find(doc, "Nomor satu").listPrefix);
            assertEquals("2.", find(doc, "Nomor dua").listPrefix);
            assertEquals(44, find(doc, "Besar").runs.get(0).halfPoints);

            Table table = null;
            Image image = null;
            for (Block b : doc.blocks) {
                if (b instanceof Table) table = (Table) b;
                if (b instanceof Image) image = (Image) b;
            }
            assertNotNull(table);
            assertEquals(2, table.rows.size());
            assertEquals(3, table.columnCount());
            Paragraph cell = (Paragraph) table.rows.get(1).cells.get(2).blocks.get(0);
            assertEquals("R1C2", cell.plainText());

            assertNotNull(image);
            assertNotNull(zip.getEntry(image.part));
            assertEquals(2 * 914400L, image.widthEmu);
        }
    }

    @Test
    public void bodyTextIsNotHeading() throws Exception {
        try (ZipFile zip = TestFiles.zip("sample.docx")) {
            DocModel.Document doc = DocxParser.parse(zip, TestFiles.XML);
            Paragraph body = find(doc, "Teks biasa");
            assertEquals(0, body.heading);
            assertFalse(body.isEmpty());
            assertEquals(22, doc.defaultHalfPoints);
        }
    }

    @Test
    public void numberFormats() {
        assertEquals("iv", Numbering.format(4, "lowerRoman"));
        assertEquals("XIV", Numbering.format(14, "upperRoman"));
        assertEquals("b", Numbering.format(2, "lowerLetter"));
        assertEquals("AA", Numbering.format(27, "upperLetter"));
        assertEquals("07", Numbering.format(7, "decimalZero"));
    }
}
