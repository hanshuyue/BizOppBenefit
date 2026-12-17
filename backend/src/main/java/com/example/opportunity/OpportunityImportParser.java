package com.example.opportunity;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 解析常见办公文件（Excel/CSV/Word/PDF/PPTX/文本/图片），
 * 并将表格列或大模型输出规范化到商机三阶段对应字段。
 */
final class OpportunityImportParser {
    static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
    static final int MAX_TABLE_ROWS = 500;
    static final int MAX_DOCUMENT_CHARS = 18_000;

    static final List<String> ALL_INDUSTRIES = List.of(
            "党政", "执法", "交通", "教育", "医疗", "工业能源", "农商", "金融", "互联网", "未分类"
    );
    static final List<String> DISTRICTS = List.of(
            "德城区", "陵城区", "乐陵市", "禹城市", "宁津县", "庆云县", "临邑县", "齐河县", "平原县", "夏津县", "武城县", "天衢新区", "战客"
    );
    static final List<String> CATEGORIES = List.of("重点项目（300万以上）", "AICT项目", "卡位项目");
    static final List<String> PURCHASE_METHODS = List.of("直签", "招投标");
    static final List<String> FUNDING_SOURCES = List.of("专项债", "财政资金", "自筹资金", "其他");
    static final List<String> BUSINESS_STATUSES = List.of("跟进", "暂停", "签约", "终止");
    static final List<String> PROGRESS_STATUSES = List.of("需求沟通", "方案递送", "达成合作意向");
    static final List<String> CLOSURE_STATUSES = List.of("已甄选", "已立项", "已签约", "已终止");
    static final List<String> SUPPORTED_EXTENSIONS = List.of(
            "xlsx", "xls", "csv", "docx", "pdf", "pptx", "txt", "md", "json", "png", "jpg", "jpeg", "webp"
    );

    record FieldSpec(String key, String label, String stage, boolean required, String description) {}

    static final List<FieldSpec> FIELD_SPECS = List.of(
            new FieldSpec("code", "商机编号", "initial", false, "唯一编号；留空时导入将自动生成"),
            new FieldSpec("name", "商机名称", "initial", true, "项目或商机名称（必填）"),
            new FieldSpec("industry", "行业", "initial", true, "九大行业或未分类（必填）"),
            new FieldSpec("district", "区县", "initial", false, "所属区县或战客"),
            new FieldSpec("groupName", "集团名称", "initial", false, "客户单位/集团/甲方名称"),
            new FieldSpec("amountWan", "金额（万元）", "initial", false, "商机预计金额，单位万元"),
            new FieldSpec("category", "项目分类", "initial", false, "重点项目（300万以上）/ AICT项目 / 卡位项目"),
            new FieldSpec("purchaseMethod", "采购方式", "initial", false, "直签 / 招投标"),
            new FieldSpec("tenderDate", "招标时间", "initial", false, "预计招标日期（YYYY-MM-DD）"),
            new FieldSpec("fundingSource", "资金来源", "initial", false, "专项债 / 财政资金 / 自筹资金 / 其他"),
            new FieldSpec("competitor", "竞对情况", "initial", false, "竞争对手或竞品信息"),
            new FieldSpec("budgetScore", "预算评分", "initial", false, "客户预算评分或说明"),
            new FieldSpec("relationshipScore", "客情评分", "initial", false, "客情关系评分或说明"),
            new FieldSpec("urgencyScore", "迫切程度", "initial", false, "客户迫切程度评分或说明"),
            new FieldSpec("businessStatus", "商机状态", "progress", false, "跟进 / 暂停 / 签约 / 终止"),
            new FieldSpec("progressStatus", "推进阶段", "progress", false, "需求沟通 / 方案递送 / 达成合作意向"),
            new FieldSpec("partner", "合作伙伴", "progress", false, "生态合作伙伴名称"),
            new FieldSpec("overview", "项目概述", "progress", false, "项目建设内容、需求背景与核心方案"),
            new FieldSpec("blockers", "卡点与等待事项", "progress", false, "当前难点、阻塞点或待协调事项"),
            new FieldSpec("genericProjectCode", "泛项目编码", "progress", false, "泛项目编码/立项编码"),
            new FieldSpec("followUpContent", "初始跟进内容", "progress", false, "可写入跟进记录的最新进展"),
            new FieldSpec("nextPlan", "下一步计划", "progress", false, "下一步推进计划"),
            new FieldSpec("closureStatus", "闭环状态", "closure", false, "已甄选 / 已立项 / 已签约 / 已终止"),
            new FieldSpec("closureDate", "闭环时间", "closure", false, "闭环日期（YYYY-MM-DD）"),
            new FieldSpec("closureSummary", "项目成败总结", "closure", false, "闭环复盘或成败原因总结")
    );

    static final Set<String> VALID_FIELD_KEYS = FIELD_SPECS.stream()
            .map(FieldSpec::key)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    record SheetSummary(int index, String name, int rowCount, int columnCount, int detectedHeaderRow) {}

    record ParsedTable(
            List<SheetSummary> sheets,
            int activeSheetIndex,
            String activeSheetName,
            int headerRow,
            List<String> headers,
            List<List<String>> rows,
            boolean truncated,
            int totalDataRows
    ) {}

    record NormalizedAmount(BigDecimal amountYuan, BigDecimal amountWan, String warning) {}

    record NormalizedDate(String isoDate, String warning) {}

    private static final List<String> HEADER_KEYWORDS = List.of(
            "商机", "项目", "名称", "编号", "行业", "区县", "县区", "集团", "客户", "金额", "预算",
            "投资", "采购", "招标", "资金", "竞对", "状态", "进展", "概述", "伙伴", "闭环", "编码", "跟进"
    );

    private static final Map<String, List<String>> HEADER_ALIASES = buildHeaderAliases();

    private static Map<String, List<String>> buildHeaderAliases() {
        var map = new LinkedHashMap<String, List<String>>();
        map.put("code", List.of("商机编号", "商机编码", "商机id", "编号", "商机代码"));
        map.put("name", List.of("商机名称", "项目名称", "商机", "名称", "项目"));
        map.put("industry", List.of("九大行业", "行业", "所属行业", "行业分类", "行业线", "行业室", "条线"));
        map.put("district", List.of("区县", "所属区县", "县区", "县市区", "区域", "归属区县", "分公司", "区县分公司"));
        map.put("groupName", List.of("集团名称", "客户名称", "集团客户", "甲方", "甲方名称", "建设单位", "客户单位", "单位名称", "业主单位"));
        map.put("amountWan", List.of("商机金额", "项目金额", "预计金额", "预算金额", "总投资", "投资金额", "金额", "项目预算", "预计收入", "商机规模"));
        map.put("category", List.of("项目分类", "商机分类", "项目类型", "商机类型", "项目级别", "类别"));
        map.put("purchaseMethod", List.of("采购方式", "招标方式", "交易方式"));
        map.put("tenderDate", List.of("招标时间", "预计招标时间", "开标时间", "招标日期", "挂网时间", "计划招标时间"));
        map.put("fundingSource", List.of("资金来源", "经费来源", "预算来源", "资金性质"));
        map.put("competitor", List.of("竞对情况", "竞争对手", "竞品情况", "竞对", "竞争情况"));
        map.put("budgetScore", List.of("客户预算评分", "预算评分", "预算评估"));
        map.put("relationshipScore", List.of("客情评分", "客户关系评分", "客情评估"));
        map.put("urgencyScore", List.of("客户迫切程度评分", "迫切程度评分", "迫切程度", "紧迫程度"));
        map.put("businessStatus", List.of("商机状态", "状态", "当前状态"));
        map.put("progressStatus", List.of("攻坚项目状态", "推进状态", "推进阶段", "攻坚状态", "商机阶段", "当前阶段"));
        map.put("partner", List.of("合作伙伴", "生态伙伴", "合作厂商", "合作单位", "集成商"));
        map.put("overview", List.of("项目概述", "商机概述", "项目简介", "建设内容", "需求描述", "商机内容", "项目内容", "项目描述", "备注"));
        map.put("blockers", List.of("卡点与等待事项", "卡点", "存在问题", "难点", "阻塞事项", "待协调事项", "风险与卡点"));
        map.put("genericProjectCode", List.of("泛项目编码", "项目编码", "泛项目编号", "立项编码"));
        map.put("followUpContent", List.of("跟进内容", "最新跟进", "跟进情况", "推进进展", "最新进展", "进展情况"));
        map.put("nextPlan", List.of("下一步计划", "下步计划", "后续计划", "下一步工作"));
        map.put("closureStatus", List.of("闭环项目状态", "闭环状态", "结项状态"));
        map.put("closureDate", List.of("闭环时间", "签约时间", "结项时间", "闭环日期"));
        map.put("closureSummary", List.of("项目成败总结", "成败总结", "闭环总结", "复盘总结", "失标原因", "中标总结"));
        return map;
    }

    private OpportunityImportParser() {}

    static String extensionOf(String filename) {
        if (filename == null || filename.isBlank()) return "";
        String clean = filename.replace('\\', '/');
        clean = clean.substring(clean.lastIndexOf('/') + 1);
        int dot = clean.lastIndexOf('.');
        return dot < 0 ? "" : clean.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    static boolean isTabularExtension(String ext) {
        return Set.of("xlsx", "xls", "csv").contains(ext);
    }

    static boolean isImageExtension(String ext) {
        return Set.of("png", "jpg", "jpeg", "webp").contains(ext);
    }

    static String imageDataUrl(String ext, byte[] bytes) {
        String mime = switch (ext) {
            case "png" -> matchesHex(bytes, 0, "89504e470d0a1a0a") ? "image/png" : null;
            case "jpg", "jpeg" -> matchesHex(bytes, 0, "ffd8ff") ? "image/jpeg" : null;
            case "webp" -> matchesHex(bytes, 0, "52494646") && matchesHex(bytes, 8, "57454250") ? "image/webp" : null;
            default -> null;
        };
        if (mime == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片文件内容与扩展名不匹配或已损坏");
        }
        return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    private static boolean matchesHex(byte[] bytes, int offset, String hex) {
        byte[] sig = HexFormat.of().parseHex(hex);
        if (bytes.length < offset + sig.length) return false;
        for (int i = 0; i < sig.length; i++) {
            if (bytes[offset + i] != sig[i]) return false;
        }
        return true;
    }

    static ParsedTable parseTable(String ext, byte[] bytes, Integer requestedSheetIndex, Integer requestedHeaderRow) {
        if ("csv".equals(ext)) {
            List<List<String>> grid = parseCsv(decodeText(bytes));
            int headerIdx = resolveHeaderRowIndex(grid, requestedHeaderRow);
            return buildParsedTable(
                    List.of(new SheetSummary(0, "CSV 数据表", grid.size(), maxColumns(grid), headerIdx + 1)),
                    0, "CSV 数据表", grid, headerIdx
            );
        }
        try (var workbook = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            int sheetCount = workbook.getNumberOfSheets();
            if (sheetCount == 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "表格中没有任何工作表");
            }
            var formatter = new DataFormatter(Locale.CHINA);
            formatter.setUseCachedValuesForFormulaCells(true);
            var evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            var summaries = new ArrayList<SheetSummary>();
            List<List<List<String>>> allGrids = new ArrayList<>();
            int firstNonEmpty = 0;
            boolean foundNonEmpty = false;
            for (int i = 0; i < sheetCount; i++) {
                Sheet sheet = workbook.getSheetAt(i);
                List<List<String>> grid = readSheetGrid(sheet, formatter, evaluator);
                int detected = detectHeaderRowIndex(grid);
                int cols = maxColumns(grid);
                summaries.add(new SheetSummary(i, sheet.getSheetName(), grid.size(), cols, detected + 1));
                allGrids.add(grid);
                if (!foundNonEmpty && !grid.isEmpty() && cols > 0) {
                    firstNonEmpty = i;
                    foundNonEmpty = true;
                }
            }
            int activeIdx = requestedSheetIndex != null && requestedSheetIndex >= 0 && requestedSheetIndex < sheetCount
                    ? requestedSheetIndex
                    : firstNonEmpty;
            List<List<String>> activeGrid = allGrids.get(activeIdx);
            int headerIdx = resolveHeaderRowIndex(activeGrid, requestedHeaderRow);
            return buildParsedTable(summaries, activeIdx, summaries.get(activeIdx).name(), activeGrid, headerIdx);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无法解析表格文件，请确认文件未加密且格式正确");
        }
    }

    private static List<List<String>> readSheetGrid(Sheet sheet, DataFormatter formatter, FormulaEvaluator evaluator) {
        var grid = new ArrayList<List<String>>();
        int lastRow = Math.min(sheet.getLastRowNum(), MAX_TABLE_ROWS + 30);
        for (int r = 0; r <= lastRow; r++) {
            Row row = sheet.getRow(r);
            if (row == null) {
                grid.add(List.of());
                continue;
            }
            int lastCol = Math.min(Math.max(row.getLastCellNum(), 0), 80);
            var cells = new ArrayList<String>(lastCol);
            boolean hasValue = false;
            for (int c = 0; c < lastCol; c++) {
                Cell cell = row.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                String val = readCellValue(cell, formatter, evaluator);
                if (!val.isEmpty()) hasValue = true;
                cells.add(val);
            }
            grid.add(hasValue ? trimTrailingEmpty(cells) : List.of());
        }
        while (!grid.isEmpty() && grid.get(grid.size() - 1).isEmpty()) {
            grid.remove(grid.size() - 1);
        }
        return grid;
    }

    private static String readCellValue(Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (cell == null) return "";
        try {
            CellType type = cell.getCellType();
            if (type == CellType.FORMULA) {
                type = cell.getCachedFormulaResultType();
            }
            if (type == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
                var date = cell.getLocalDateTimeCellValue();
                if (date != null) return date.toLocalDate().toString();
            }
            String formatted = formatter.formatCellValue(cell, evaluator);
            return formatted == null ? "" : formatted.trim();
        } catch (Exception e) {
            String fallback = formatter.formatCellValue(cell);
            return fallback == null ? "" : fallback.trim();
        }
    }

    private static List<String> trimTrailingEmpty(List<String> row) {
        int end = row.size();
        while (end > 0 && row.get(end - 1).isEmpty()) end--;
        return end == row.size() ? row : new ArrayList<>(row.subList(0, end));
    }

    private static int maxColumns(List<List<String>> grid) {
        int max = 0;
        for (var row : grid) max = Math.max(max, row.size());
        return max;
    }

    private static int resolveHeaderRowIndex(List<List<String>> grid, Integer requestedHeaderRow) {
        if (grid.isEmpty()) return 0;
        if (requestedHeaderRow != null && requestedHeaderRow >= 1 && requestedHeaderRow <= grid.size()) {
            return requestedHeaderRow - 1;
        }
        return detectHeaderRowIndex(grid);
    }

    static int detectHeaderRowIndex(List<List<String>> grid) {
        int scanLimit = Math.min(grid.size(), 15);
        int bestRow = 0;
        int bestScore = Integer.MIN_VALUE;
        for (int r = 0; r < scanLimit; r++) {
            List<String> row = grid.get(r);
            int nonEmpty = 0;
            int keywordHits = 0;
            int numericOnly = 0;
            for (String cell : row) {
                String v = cell == null ? "" : cell.trim();
                if (v.isEmpty()) continue;
                nonEmpty++;
                if (v.matches("[-+]?\\d+(\\.\\d+)?")) numericOnly++;
                String lower = normalizeHeader(v);
                for (String kw : HEADER_KEYWORDS) {
                    if (lower.contains(kw)) {
                        keywordHits++;
                        break;
                    }
                }
            }
            if (nonEmpty == 0) continue;
            int score = keywordHits * 10 + nonEmpty * 2 - numericOnly * 3;
            if (nonEmpty == 1 && keywordHits == 0) score -= 5; // Likely sheet title banner
            if (score > bestScore) {
                bestScore = score;
                bestRow = r;
            }
        }
        return bestRow;
    }

    private static ParsedTable buildParsedTable(
            List<SheetSummary> sheets,
            int activeIdx,
            String activeSheetName,
            List<List<String>> grid,
            int headerIdx
    ) {
        if (grid.isEmpty()) {
            return new ParsedTable(sheets, activeIdx, activeSheetName, 1, List.of(), List.of(), false, 0);
        }
        List<String> rawHeaders = headerIdx < grid.size() ? grid.get(headerIdx) : List.of();
        int colCount = rawHeaders.size();
        for (int r = headerIdx + 1; r < Math.min(grid.size(), headerIdx + 30); r++) {
            colCount = Math.max(colCount, grid.get(r).size());
        }
        var headers = new ArrayList<String>(colCount);
        for (int c = 0; c < colCount; c++) {
            String h = c < rawHeaders.size() ? rawHeaders.get(c).trim() : "";
            headers.add(h.isEmpty() ? ("列" + (c + 1)) : h);
        }
        var dataRows = new ArrayList<List<String>>();
        int totalData = 0;
        boolean truncated = false;
        for (int r = headerIdx + 1; r < grid.size(); r++) {
            List<String> row = grid.get(r);
            if (row.isEmpty() || row.stream().allMatch(s -> s == null || s.isBlank())) continue;
            totalData++;
            if (dataRows.size() < MAX_TABLE_ROWS) {
                var normalizedRow = new ArrayList<String>(colCount);
                for (int c = 0; c < colCount; c++) {
                    normalizedRow.add(c < row.size() && row.get(c) != null ? row.get(c).trim() : "");
                }
                dataRows.add(normalizedRow);
            } else {
                truncated = true;
            }
        }
        return new ParsedTable(sheets, activeIdx, activeSheetName, headerIdx + 1, headers, dataRows, truncated, totalData);
    }

    /** Heuristic check: does this spreadsheet look like a multi-column list table vs a single key-value form? */
    static boolean looksLikeDataTable(ParsedTable table) {
        if (table.headers().size() >= 3 && !table.rows().isEmpty()) return true;
        return table.headers().size() >= 2 && table.rows().size() >= 3;
    }

    static String extractDocumentText(String ext, byte[] bytes) {
        String raw;
        try {
            raw = switch (ext) {
                case "txt", "md", "json", "csv" -> decodeText(bytes);
                case "docx" -> readDocxText(bytes);
                case "pdf" -> readPdfText(bytes);
                case "pptx" -> readPptxText(bytes);
                case "xlsx", "xls" -> readSpreadsheetAsText(bytes);
                default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "暂不支持该文件格式：" + ext);
            };
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文件读取失败，请检查文件是否损坏或受密码保护");
        }
        if (raw == null) raw = "";
        if (raw.startsWith("\uFEFF")) raw = raw.substring(1);
        raw = raw.replace("\r\n", "\n").replace('\r', '\n').trim();
        if (raw.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "未能从文件中提取到文字内容；如为扫描件图片 PDF，请截图后上传图片识别");
        }
        if (raw.length() > MAX_DOCUMENT_CHARS) {
            int cut = MAX_DOCUMENT_CHARS;
            if (Character.isHighSurrogate(raw.charAt(cut - 1))) cut--;
            raw = raw.substring(0, cut) + "\n\n（注：文档较长，已截取前 " + MAX_DOCUMENT_CHARS + " 字供大模型识别）";
        }
        return raw;
    }

    private static String readDocxText(byte[] bytes) throws IOException {
        try (var doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            var sb = new StringBuilder();
            for (IBodyElement elem : doc.getBodyElements()) {
                if (elem instanceof XWPFParagraph p) {
                    String t = p.getText();
                    if (t != null && !t.isBlank()) sb.append(t.trim()).append('\n');
                } else if (elem instanceof XWPFTable table) {
                    for (var row : table.getRows()) {
                        var cells = new ArrayList<String>();
                        for (var cell : row.getTableCells()) {
                            String ct = cell.getText();
                            cells.add(ct == null ? "" : ct.replace('\n', ' ').trim());
                        }
                        if (cells.stream().anyMatch(s -> !s.isEmpty())) {
                            sb.append(String.join(" | ", cells)).append('\n');
                        }
                    }
                    sb.append('\n');
                }
                if (sb.length() > MAX_DOCUMENT_CHARS + 2000) break;
            }
            return sb.toString();
        }
    }

    private static String readPdfText(byte[] bytes) throws IOException {
        try (var doc = Loader.loadPDF(bytes)) {
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(doc);
        }
    }

    private static String readPptxText(byte[] bytes) throws IOException {
        try (var ppt = new XMLSlideShow(new ByteArrayInputStream(bytes))) {
            var sb = new StringBuilder();
            int idx = 0;
            for (var slide : ppt.getSlides()) {
                sb.append("【第 ").append(++idx).append(" 页】\n");
                for (var shape : slide.getShapes()) {
                    if (shape instanceof XSLFTextShape textShape) {
                        String t = textShape.getText();
                        if (t != null && !t.isBlank()) sb.append(t.trim()).append('\n');
                    } else if (shape instanceof XSLFTable table) {
                        for (var row : table.getRows()) {
                            var cells = new ArrayList<String>();
                            for (var cell : row.getCells()) {
                                String ct = cell.getText();
                                cells.add(ct == null ? "" : ct.replace('\n', ' ').trim());
                            }
                            if (cells.stream().anyMatch(s -> !s.isEmpty())) {
                                sb.append(String.join(" | ", cells)).append('\n');
                            }
                        }
                    }
                }
                sb.append('\n');
                if (sb.length() > MAX_DOCUMENT_CHARS + 2000) break;
            }
            return sb.toString();
        }
    }

    private static String readSpreadsheetAsText(byte[] bytes) throws IOException {
        try (var wb = WorkbookFactory.create(new ByteArrayInputStream(bytes))) {
            var formatter = new DataFormatter(Locale.CHINA);
            formatter.setUseCachedValuesForFormulaCells(true);
            var evaluator = wb.getCreationHelper().createFormulaEvaluator();
            var sb = new StringBuilder();
            for (Sheet sheet : wb) {
                sb.append("【工作表：").append(sheet.getSheetName()).append("】\n");
                for (Row row : sheet) {
                    var cells = new ArrayList<String>();
                    int lastCol = Math.min(Math.max(row.getLastCellNum(), 0), 50);
                    for (int c = 0; c < lastCol; c++) {
                        String val = readCellValue(row.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL), formatter, evaluator);
                        if (!val.isEmpty()) cells.add(val);
                    }
                    if (!cells.isEmpty()) sb.append(String.join(" | ", cells)).append('\n');
                    if (sb.length() > MAX_DOCUMENT_CHARS + 2000) return sb.toString();
                }
                sb.append('\n');
            }
            return sb.toString();
        }
    }

    static String decodeText(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (Exception ignored) {
            return new String(bytes, Charset.forName("GB18030"));
        }
    }

    static List<List<String>> parseCsv(String text) {
        if (text == null || text.isEmpty()) return List.of();
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        var rows = new ArrayList<List<String>>();
        var currentRow = new ArrayList<String>();
        var field = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                } else if (ch == '\r' || ch == '\n') {
                    if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                    currentRow.add(field.toString().trim());
                    field.setLength(0);
                    rows.add(currentRow);
                    currentRow = new ArrayList<>();
                } else {
                    field.append(ch);
                }
            }
        }
        if (field.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(field.toString().trim());
            rows.add(currentRow);
        }
        return rows;
    }

    static String normalizeHeader(String header) {
        if (header == null) return "";
        String s = toHalfWidth(header).toLowerCase(Locale.ROOT);
        s = s.replaceAll("[\\s\\r\\n*＊:：（）()\\[\\]【】]", "");
        s = s.replaceAll("^\\d+[.、\\-]", "");
        return s;
    }

    static String toHalfWidth(String input) {
        if (input == null) return "";
        var sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\u3000') sb.append(' ');
            else if (c >= '\uFF01' && c <= '\uFF5E') sb.append((char) (c - 0xFEE0));
            else sb.append(c);
        }
        return sb.toString();
    }

    /** Rule-based baseline header mapping (also used as fallback / priority anchor). */
    static Map<Integer, String> ruleMapHeaders(List<String> headers) {
        var mapping = new LinkedHashMap<Integer, String>();
        var usedFields = new HashSet<String>();
        // Pass 1: exact normalized match (with priority for "九大行业" over generic "行业室")
        for (int i = 0; i < headers.size(); i++) {
            String norm = normalizeHeader(headers.get(i));
            if (norm.contains("九大行业") && usedFields.add("industry")) {
                mapping.put(i, "industry");
            }
        }
        for (int i = 0; i < headers.size(); i++) {
            if (mapping.containsKey(i)) continue;
            String norm = normalizeHeader(headers.get(i));
            if (norm.isEmpty()) continue;
            for (var entry : HEADER_ALIASES.entrySet()) {
                if (usedFields.contains(entry.getKey())) continue;
                for (String alias : entry.getValue()) {
                    if (norm.equals(normalizeHeader(alias))) {
                        mapping.put(i, entry.getKey());
                        usedFields.add(entry.getKey());
                        break;
                    }
                }
                if (mapping.containsKey(i)) break;
            }
        }
        // Pass 2: contains match for remaining headers
        for (int i = 0; i < headers.size(); i++) {
            if (mapping.containsKey(i)) continue;
            String norm = normalizeHeader(headers.get(i));
            if (norm.isEmpty()) continue;
            for (var entry : HEADER_ALIASES.entrySet()) {
                if (usedFields.contains(entry.getKey())) continue;
                for (String alias : entry.getValue()) {
                    String normAlias = normalizeHeader(alias);
                    if (normAlias.length() >= 2 && norm.contains(normAlias)) {
                        // Avoid confusing "项目编码" with "商机编号" or "合同金额" with "商机金额"
                        if ("code".equals(entry.getKey()) && norm.contains("泛项目")) continue;
                        if ("amountWan".equals(entry.getKey()) && norm.contains("合同")) continue;
                        mapping.put(i, entry.getKey());
                        usedFields.add(entry.getKey());
                        break;
                    }
                }
                if (mapping.containsKey(i)) break;
            }
        }
        return mapping;
    }

    static String detectAmountUnitFromHeader(String header) {
        if (header == null) return "AUTO";
        String h = toHalfWidth(header);
        if (h.contains("万元") || h.contains("万)")) return "WAN";
        if (h.contains("亿元") || h.contains("亿)")) return "YI";
        if (h.contains("(元)") || h.contains("（元）") || h.endsWith("元")) return "YUAN";
        return "AUTO";
    }

    static String normalizeIndustry(String raw, List<String> warnings) {
        if (raw == null || raw.isBlank()) return "";
        String v = toHalfWidth(raw).trim();
        if (ALL_INDUSTRIES.contains(v)) return v;
        String compact = v.replaceAll("[\\s/、，,]+", "");
        if (compact.contains("党政") || compact.contains("政务") || compact.contains("政府") || compact.contains("民政") || compact.contains("财政") || compact.contains("机关")) {
            warnings.add("行业“" + v + "”已对应为“党政”，请核实");
            return "党政";
        }
        if (compact.contains("执法") || compact.contains("公安") || compact.contains("政法") || compact.contains("司法") || compact.contains("法院") || compact.contains("检察") || compact.contains("应急") || compact.contains("消防")) {
            warnings.add("行业“" + v + "”已对应为“执法”，请核实");
            return "执法";
        }
        if (compact.contains("交通") || compact.contains("运输") || compact.contains("高速") || compact.contains("公路") || compact.contains("物流") || compact.contains("低空")) {
            warnings.add("行业“" + v + "”已对应为“交通”，请核实");
            return "交通";
        }
        if (compact.contains("教育") || compact.contains("教体") || compact.contains("高校") || compact.contains("学校") || compact.contains("校园")) {
            warnings.add("行业“" + v + "”已对应为“教育”，请核实");
            return "教育";
        }
        if (compact.contains("医疗") || compact.contains("医卫") || compact.contains("卫健") || compact.contains("医院") || compact.contains("医保") || compact.contains("卫生")) {
            warnings.add("行业“" + v + "”已对应为“医疗”，请核实");
            return "医疗";
        }
        if (compact.contains("工业") || compact.contains("能源") || compact.contains("电力") || compact.contains("制造") || compact.contains("化工") || compact.contains("工厂") || compact.contains("水利") || compact.contains("园区")) {
            warnings.add("行业“" + v + "”已对应为“工业能源”，请核实");
            return "工业能源";
        }
        if (compact.contains("农商") || compact.contains("农业") || compact.contains("农村") || compact.contains("商贸") || compact.contains("文旅") || compact.contains("酒店")) {
            warnings.add("行业“" + v + "”已对应为“农商”，请核实");
            return "农商";
        }
        if (compact.contains("金融") || compact.contains("银行") || compact.contains("保险") || compact.contains("证券")) {
            warnings.add("行业“" + v + "”已对应为“金融”，请核实");
            return "金融";
        }
        if (compact.contains("互联网") || compact.contains("科技") || compact.contains("数字") || compact.contains("数据") || compact.contains("传媒")) {
            warnings.add("行业“" + v + "”已对应为“互联网”，请核实");
            return "互联网";
        }
        warnings.add("原行业“" + v + "”未匹配到系统行业，请手动选择");
        return "";
    }

    static String normalizeDistrict(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String v = toHalfWidth(raw).trim();
        v = v.replace("山东省", "").replace("德州市", "").trim();
        if (DISTRICTS.contains(v)) return v;
        for (String d : DISTRICTS) {
            String stem = d.replaceAll("(区|县|市|新区)$", "");
            if (!stem.isEmpty() && (v.equals(stem) || v.contains(d) || v.startsWith(stem))) {
                return d;
            }
        }
        if (v.contains("经开") || v.contains("经济技术开发") || v.contains("运河")) return "天衢新区";
        return clamp(v, 100);
    }

    static String normalizeCategory(String raw, BigDecimal amountWan) {
        if (raw != null && !raw.isBlank()) {
            String v = toHalfWidth(raw).trim();
            if (CATEGORIES.contains(v)) return v;
            String upper = v.toUpperCase(Locale.ROOT);
            if (upper.contains("AICT")) return "AICT项目";
            if (v.contains("卡位")) return "卡位项目";
            if (v.contains("重点") || v.contains("300万")) return "重点项目（300万以上）";
        }
        if (amountWan != null && amountWan.compareTo(new BigDecimal("300")) >= 0) {
            return "重点项目（300万以上）";
        }
        return "";
    }

    static String normalizePurchaseMethod(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String v = toHalfWidth(raw).trim();
        if (PURCHASE_METHODS.contains(v)) return v;
        if (v.contains("直签") || v.contains("单一") || v.contains("直接")) return "直签";
        if (v.contains("招") || v.contains("标") || v.contains("磋商") || v.contains("谈判") || v.contains("竞价")) return "招投标";
        return "";
    }

    static String normalizeFundingSource(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String v = toHalfWidth(raw).trim();
        if (FUNDING_SOURCES.contains(v)) return v;
        if (v.contains("专项债") || v.contains("超长期") || v.contains("国债")) return "专项债";
        if (v.contains("财政") || v.contains("预算") || v.contains("政府")) return "财政资金";
        if (v.contains("自筹") || v.contains("自有") || v.contains("企业")) return "自筹资金";
        return "其他";
    }

    static String normalizeBusinessStatus(String raw) {
        if (raw == null || raw.isBlank()) return "跟进";
        String v = toHalfWidth(raw).trim();
        if (BUSINESS_STATUSES.contains(v)) return v;
        if (v.contains("签约") || v.contains("中标") || v.contains("落地") || v.contains("成交")) return "签约";
        if (v.contains("暂停") || v.contains("搁置") || v.contains("挂起")) return "暂停";
        if (v.contains("终止") || v.contains("失标") || v.contains("放弃") || v.contains("关闭") || v.contains("取消")) return "终止";
        return "跟进";
    }

    static String normalizeProgressStatus(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String v = toHalfWidth(raw).trim();
        if (PROGRESS_STATUSES.contains(v)) return v;
        if (v.contains("意向") || v.contains("合作") || v.contains("立项")) return "达成合作意向";
        if (v.contains("方案") || v.contains("递送") || v.contains("汇报") || v.contains("投标")) return "方案递送";
        if (v.contains("需求") || v.contains("沟通") || v.contains("调研") || v.contains("拜访") || v.contains("跟进")) return "需求沟通";
        return "";
    }

    static String normalizeClosureStatus(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String v = toHalfWidth(raw).trim();
        if (CLOSURE_STATUSES.contains(v)) return v;
        if (v.contains("甄选")) return "已甄选";
        if (v.contains("立项")) return "已立项";
        if (v.contains("签约") || v.contains("中标")) return "已签约";
        if (v.contains("终止") || v.contains("关闭") || v.contains("失标")) return "已终止";
        return "";
    }

    private static final Pattern NUMBER_PATTERN = Pattern.compile("(-?\\d+(?:\\.\\d+)?)");

    static NormalizedAmount normalizeAmount(String raw, String unitHint) {
        if (raw == null || raw.isBlank()) return new NormalizedAmount(null, null, null);
        String v = toHalfWidth(raw).replace(",", "").replace("，", "").replace("￥", "").replace("¥", "").trim();
        if (v.isEmpty() || v.equals("-") || v.equals("无") || v.equals("暂无") || v.equals("待定")) {
            return new NormalizedAmount(null, null, null);
        }
        Matcher m = NUMBER_PATTERN.matcher(v);
        if (!m.find()) {
            return new NormalizedAmount(null, null, "金额“" + raw + "”无法识别，请手动填写");
        }
        BigDecimal number;
        try {
            number = new BigDecimal(m.group(1));
        } catch (NumberFormatException e) {
            return new NormalizedAmount(null, null, "金额“" + raw + "”格式无效");
        }
        if (number.compareTo(BigDecimal.ZERO) < 0) {
            return new NormalizedAmount(null, null, "金额不能为负数：“" + raw + "”");
        }
        BigDecimal yuan;
        String warning = null;
        if (v.contains("亿")) {
            yuan = number.multiply(new BigDecimal("100000000"));
        } else if (v.contains("万")) {
            yuan = number.multiply(new BigDecimal("10000"));
        } else if (v.contains("元") && !v.contains("万元")) {
            yuan = number;
        } else if ("YUAN".equalsIgnoreCase(unitHint)) {
            yuan = number;
        } else if ("YI".equalsIgnoreCase(unitHint)) {
            yuan = number.multiply(new BigDecimal("100000000"));
        } else {
            // Default to 万元 (system UI & business convention), warn if huge number looks like 元
            yuan = number.multiply(new BigDecimal("10000"));
            if ("AUTO".equalsIgnoreCase(unitHint) && number.compareTo(new BigDecimal("100000")) >= 0) {
                warning = "金额“" + raw + "”已按万元换算，若原单位为元请切换单位核对";
            }
        }
        yuan = yuan.setScale(2, RoundingMode.HALF_UP);
        if (yuan.compareTo(new BigDecimal("9999999999999999.99")) > 0) {
            return new NormalizedAmount(null, null, "金额超出系统允许范围");
        }
        BigDecimal wan = yuan.movePointLeft(4).stripTrailingZeros();
        if (wan.scale() < 0) wan = wan.setScale(0);
        return new NormalizedAmount(yuan, wan, warning);
    }

    private static final Pattern YMD_PATTERN = Pattern.compile("(\\d{4})[年./\\-](\\d{1,2})(?:[月./\\-](\\d{1,2}))?");
    private static final Pattern COMPACT_YMD = Pattern.compile("^(\\d{4})(\\d{2})(\\d{2})$");

    static NormalizedDate normalizeDate(String raw) {
        if (raw == null || raw.isBlank()) return new NormalizedDate("", null);
        String v = toHalfWidth(raw).trim();
        if (v.equals("-") || v.equals("无") || v.equals("暂无") || v.equals("待定")) {
            return new NormalizedDate("", null);
        }
        Matcher m = YMD_PATTERN.matcher(v);
        if (m.find()) {
            try {
                int y = Integer.parseInt(m.group(1));
                int mo = Integer.parseInt(m.group(2));
                String dayGroup = m.group(3);
                int d = dayGroup == null ? 1 : Integer.parseInt(dayGroup);
                LocalDate date = LocalDate.of(y, mo, d);
                String warn = dayGroup == null ? "日期“" + raw + "”缺少具体日，已暂按当月1日填入，请核对" : null;
                return new NormalizedDate(date.format(DateTimeFormatter.ISO_LOCAL_DATE), warn);
            } catch (Exception ignored) {
            }
        }
        Matcher compact = COMPACT_YMD.matcher(v);
        if (compact.matches()) {
            try {
                LocalDate date = LocalDate.of(
                        Integer.parseInt(compact.group(1)),
                        Integer.parseInt(compact.group(2)),
                        Integer.parseInt(compact.group(3))
                );
                return new NormalizedDate(date.format(DateTimeFormatter.ISO_LOCAL_DATE), null);
            } catch (Exception ignored) {
            }
        }
        return new NormalizedDate("", "日期“" + raw + "”未能识别为标准日期，请手动选择");
    }

    static String clamp(String value, int maxLen) {
        if (value == null) return "";
        String trimmed = value.trim();
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }
}
