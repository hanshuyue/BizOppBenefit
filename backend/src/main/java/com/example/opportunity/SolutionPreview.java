package com.example.opportunity;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Locale;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ResponseStatusException;

final class SolutionPreview {
    private static final MediaType TEXT = new MediaType("text", "plain", StandardCharsets.UTF_8);
    private static final int MAX_TEXT_LENGTH = 100_000;

    record Content(MediaType type, byte[] bytes) {}

    private SolutionPreview() {}

    static Content read(String filename, byte[] bytes) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0) throw unavailable();
        String extension = filename.substring(dot + 1).toLowerCase(Locale.ROOT);
        MediaType imageOrPdf = switch (extension) {
            case "pdf" -> matches(bytes, 0, "255044462d") ? MediaType.APPLICATION_PDF : null;
            case "png" -> matches(bytes, 0, "89504e470d0a1a0a") ? MediaType.IMAGE_PNG : null;
            case "jpg", "jpeg" -> matches(bytes, 0, "ffd8ff") ? MediaType.IMAGE_JPEG : null;
            case "gif" -> matches(bytes, 0, "474946383761") || matches(bytes, 0, "474946383961")
                    ? MediaType.IMAGE_GIF : null;
            case "webp" -> matches(bytes, 0, "52494646") && matches(bytes, 8, "57454250")
                    ? MediaType.parseMediaType("image/webp") : null;
            case "bmp" -> bytes.length >= 26 && matches(bytes, 0, "424d")
                    ? MediaType.parseMediaType("image/bmp") : null;
            default -> null;
        };
        if (imageOrPdf != null) return new Content(imageOrPdf, bytes);

        String text;
        try (var input = new ByteArrayInputStream(bytes)) {
            text = switch (extension) {
                case "txt", "md", "csv", "tsv", "log", "json", "xml" ->
                        StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                case "docx" -> {
                    try (var document = new XWPFDocument(input);
                         var extractor = new XWPFWordExtractor(document)) {
                        yield extractor.getText();
                    }
                }
                case "xls", "xlsx" -> spreadsheetText(input);
                case "pptx" -> slideText(input);
                default -> throw unavailable();
            };
        } catch (IOException | RuntimeException e) {
            throw unavailable();
        }

        if (text.startsWith("\uFEFF")) text = text.substring(1);
        if (text.length() > MAX_TEXT_LENGTH) {
            int end = MAX_TEXT_LENGTH;
            if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
            text = text.substring(0, end) + "\n\n预览内容已截断，请下载查看完整文件。";
        }
        return new Content(TEXT, text.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean matches(byte[] bytes, int offset, String hex) {
        byte[] signature = HexFormat.of().parseHex(hex);
        if (bytes.length < offset + signature.length) return false;
        for (int i = 0; i < signature.length; i++) {
            if (bytes[offset + i] != signature[i]) return false;
        }
        return true;
    }

    private static String spreadsheetText(ByteArrayInputStream input) throws IOException {
        try (var workbook = WorkbookFactory.create(input)) {
            var text = new StringBuilder();
            var formatter = new DataFormatter();
            formatter.setUseCachedValuesForFormulaCells(true);
            for (var sheet : workbook) {
                text.append("工作表 ").append(sheet.getSheetName()).append('\n');
                for (var row : sheet) {
                    int column = 0;
                    for (var cell : row) {
                        text.append("\t".repeat(cell.getColumnIndex() - column));
                        column = cell.getColumnIndex() + 1;
                        text.append(formatter.formatCellValue(cell)).append('\t');
                        if (text.length() > MAX_TEXT_LENGTH) return text.toString();
                    }
                    text.append('\n');
                    if (text.length() > MAX_TEXT_LENGTH) return text.toString();
                }
                text.append('\n');
            }
            return text.toString();
        }
    }

    private static String slideText(ByteArrayInputStream input) throws IOException {
        try (var presentation = new XMLSlideShow(input)) {
            var text = new StringBuilder();
            int number = 0;
            for (var slide : presentation.getSlides()) {
                text.append("第 ").append(++number).append(" 页\n");
                for (var shape : slide.getShapes()) {
                    if (shape instanceof XSLFTextShape textShape) {
                        text.append(textShape.getText()).append('\n');
                        if (text.length() > MAX_TEXT_LENGTH) return text.toString();
                    }
                }
                text.append('\n');
            }
            return text.toString();
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "附件无法预览，请下载查看");
    }
}
