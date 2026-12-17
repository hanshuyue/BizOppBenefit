package com.example.opportunity;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class SolutionPreviewTest {
    @Test
    void officeFilesExposeTheirText() throws Exception {
        try (var doc = new XWPFDocument(); var slides = new XMLSlideShow();
             var xls = new HSSFWorkbook(); var xlsx = new XSSFWorkbook()) {
            doc.createParagraph().createRun().setText("方案正文");
            slides.createSlide().createTextBox().setText("方案演示");
            for (var workbook : new org.apache.poi.ss.usermodel.Workbook[]{xls, xlsx}) {
                workbook.createSheet("预算").createRow(0).createCell(2).setCellValue("金额");
            }

            assertText("方案.DOCX", doc::write, "方案正文");
            assertText("方案.pptx", slides::write, "第 1 页\n方案演示");
            assertText("预算.xls", xls::write, "工作表 预算\n\t\t金额");
            assertText("预算.xlsx", xlsx::write, "工作表 预算\n\t\t金额");
        }
    }

    @Test
    void imageTypesRequireMatchingSignaturesAndTextStaysPlain() {
        byte[] webp = HexFormat.of().parseHex("524946460000000057454250");
        assertEquals("image/webp", SolutionPreview.read("image.webp", webp).type().toString());
        assertThrows(ResponseStatusException.class, () -> SolutionPreview.read("image.gif", webp));
        assertThrows(ResponseStatusException.class, () -> SolutionPreview.read("broken.docx", webp));

        String xml = "<?xml version=\"1.0\"?><example>方案</example>";
        var preview = SolutionPreview.read("example.xml", xml.getBytes(StandardCharsets.UTF_8));
        assertEquals("text/plain;charset=UTF-8", preview.type().toString());
        assertEquals(xml, new String(preview.bytes(), StandardCharsets.UTF_8));
    }

    private static void assertText(String name, DocumentWriter writer, String expected) throws Exception {
        var bytes = new ByteArrayOutputStream();
        writer.write(bytes);
        var preview = SolutionPreview.read(name, bytes.toByteArray());
        assertTrue(new String(preview.bytes(), StandardCharsets.UTF_8).contains(expected));
    }

    @FunctionalInterface
    private interface DocumentWriter {
        void write(ByteArrayOutputStream output) throws Exception;
    }
}