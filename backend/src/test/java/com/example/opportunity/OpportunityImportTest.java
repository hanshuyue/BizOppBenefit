package com.example.opportunity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:import_test_db;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "APP_JWT_SECRET=test-secret-for-import-integration-tests-32b",
        "APP_BOOTSTRAP_PASSWORD=testpass123"
})
@org.springframework.test.context.TestExecutionListeners({
        org.springframework.test.context.web.ServletTestExecutionListener.class,
        org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class
})
@AutoConfigureMockMvc
class OpportunityImportTest {
    private static HttpServer mockLlm;
    private static final AtomicReference<String> nextLlmReply = new AtomicReference<>("{}");

    @TestConfiguration
    static class StubModelConfig {
        @Bean
        @Primary
        ModelService testModelService(ObjectMapper json) throws Exception {
            if (mockLlm == null) {
                mockLlm = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                mockLlm.createContext("/v1/chat/completions", exchange -> {
                    String content = nextLlmReply.get();
                    String envelope = json.writeValueAsString(Map.of(
                            "choices", List.of(Map.of(
                                    "finish_reason", "stop",
                                    "message", Map.of("content", content)
                            ))
                    ));
                    byte[] bytes = envelope.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, bytes.length);
                    try (var out = exchange.getResponseBody()) {
                        out.write(bytes);
                    }
                });
                mockLlm.start();
            }
            int port = mockLlm.getAddress().getPort();
            return new ModelService(json, System.getProperty("java.io.tmpdir") + "/unused-import-model.properties",
                    "https://example.test/v1", "mock-llm", "synthetic-test-key") {
                @Override
                Settings get() {
                    return new Settings("http://127.0.0.1:" + port + "/v1", "mock-llm", "synthetic-test-key");
                }
            };
        }
    }

    @AfterAll
    static void tearDownServer() {
        if (mockLlm != null) {
            mockLlm.stop(0);
            mockLlm = null;
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;

    private String login(String user, String pass) throws Exception {
        String res = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", user, "password", pass))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("token").asText();
    }

    @Test
    void parserNormalizesFieldsAndExtractsJsonFences() throws Exception {
        var warnings = new ArrayList<String>();
        assertEquals("农商", OpportunityImportParser.normalizeIndustry("农业农村", warnings));
        assertEquals("医疗", OpportunityImportParser.normalizeIndustry("医疗卫生", warnings));
        assertEquals("陵城区", OpportunityImportParser.normalizeDistrict("山东省德州市陵城区"));
        assertEquals("招投标", OpportunityImportParser.normalizePurchaseMethod("公开招标"));
        assertEquals("专项债", OpportunityImportParser.normalizeFundingSource("政府专项债"));

        var amtWan = OpportunityImportParser.normalizeAmount("125.5万元", "AUTO");
        assertEquals(new BigDecimal("1255000.00"), amtWan.amountYuan());
        assertEquals(new BigDecimal("125.5"), amtWan.amountWan());

        var amtYuan = OpportunityImportParser.normalizeAmount("500000", "YUAN");
        assertEquals(new BigDecimal("500000.00"), amtYuan.amountYuan());
        assertEquals(new BigDecimal("50"), amtYuan.amountWan());

        assertEquals("2026-11-05", OpportunityImportParser.normalizeDate("2026年11月5日").isoDate());
        assertEquals("2026-12-08", OpportunityImportParser.normalizeDate("2026/12/8").isoDate());

        var parsed = ModelService.extractJson(json, "```json\n{\"summary\":\"ok\",\"opportunities\":[]}\n```");
        assertEquals("ok", parsed.path("summary").asText());
    }

    @Test
    void endToEndExcelDocxTextImportAndPermissions() throws Exception {
        String admin = login("admin", "testpass123");

        // 1. Meta never leaks API key and returns field specs
        String metaBody = mvc.perform(get("/api/opportunities/import/meta").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.model.configured").value(true))
                .andExpect(jsonPath("$.model.model").value("mock-llm"))
                .andExpect(jsonPath("$.fields.length()").isNumber())
                .andReturn().getResponse().getContentAsString();
        assertFalse(metaBody.contains("synthetic-test-key"));

        // 2. Upload Excel workbook with a title banner row + header row + 2 data rows
        byte[] xlsxBytes;
        try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("重点商机清单");
            sheet.createRow(0).createCell(0).setCellValue("2026年商机汇总表");
            var h = sheet.createRow(1);
            String[] cols = {"商机编号", "项目名称", "九大行业", "所属区县", "甲方单位", "预算(万元)", "资金来源", "项目概述"};
            for (int i = 0; i < cols.length; i++) h.createCell(i).setCellValue(cols[i]);
            var r1 = sheet.createRow(2);
            r1.createCell(0).setCellValue("AI-IMP-001");
            r1.createCell(1).setCellValue("陵城智慧农业监测平台");
            r1.createCell(2).setCellValue("农业农村");
            r1.createCell(3).setCellValue("陵城");
            r1.createCell(4).setCellValue("陵城区农业农村局");
            r1.createCell(5).setCellValue(360);
            r1.createCell(6).setCellValue("专项债");
            r1.createCell(7).setCellValue("建设农田物联网与无人机监测系统");
            var r2 = sheet.createRow(3);
            r2.createCell(0).setCellValue("");
            r2.createCell(1).setCellValue("德城教育云升级项目");
            r2.createCell(2).setCellValue("教育");
            r2.createCell(3).setCellValue("德城区");
            r2.createCell(4).setCellValue("德城区教体局");
            r2.createCell(5).setCellValue(120);
            r2.createCell(6).setCellValue("财政资金");
            r2.createCell(7).setCellValue("校园网络与智慧教室改造");
            wb.write(out);
            xlsxBytes = out.toByteArray();
        }

        nextLlmReply.set("""
                {
                  "mapping": {"0":"code","1":"name","2":"industry","3":"district","4":"groupName","5":"amountWan","6":"fundingSource","7":"overview"},
                  "amountUnit": "WAN",
                  "summary": "已识别 8 列商机字段，金额单位为万元"
                }
                """);

        var excelFile = new MockMultipartFile(
                "file", "opportunities.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                xlsxBytes
        );
        String excelRes = mvc.perform(multipart("/api/opportunities/import/recognize-file")
                        .file(excelFile)
                        .param("mode", "auto")
                        .param("useAi", "true")
                        .header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("table"))
                .andExpect(jsonPath("$.tableMeta.headerRow").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].industry").value("农商"))
                .andExpect(jsonPath("$.items[0].district").value("陵城区"))
                .andExpect(jsonPath("$.items[0].amount").value(3600000.00))
                .andExpect(jsonPath("$.items[0].category").value("重点项目（300万以上）"))
                .andReturn().getResponse().getContentAsString();

        // 3. Test fast remap (switch amountUnit to YUAN and append unmapped column to overview)
        var excelJson = json.readTree(excelRes);
        var remapPayload = Map.of(
                "headers", excelJson.path("tableMeta").path("headers"),
                "rows", excelJson.path("tableMeta").path("rows"),
                "mapping", Map.of("0", "code", "1", "name", "2", "industry", "5", "amountWan"),
                "amountUnit", "YUAN",
                "appendUnmappedToOverview", true
        );
        mvc.perform(post("/api/opportunities/import/remap")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(remapPayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].amount").value(360.00))
                .andExpect(jsonPath("$.items[0].overview").value(org.hamcrest.Matchers.containsString("陵城区农业农村局")));

        // 4. Commit both Excel rows into database (second row has blank code -> auto-generated)
        var commitItems = List.of(
                Map.ofEntries(
                        Map.entry("action", "CREATE"),
                        Map.entry("code", "AI-IMP-001"),
                        Map.entry("name", "陵城智慧农业监测平台"),
                        Map.entry("industry", "农商"),
                        Map.entry("district", "陵城区"),
                        Map.entry("groupName", "陵城区农业农村局"),
                        Map.entry("amount", new BigDecimal("3600000.00")),
                        Map.entry("fundingSource", "专项债"),
                        Map.entry("overview", "建设农田物联网与无人机监测系统"),
                        Map.entry("followUpContent", "已完成首次需求调研"),
                        Map.entry("nextPlan", "下周汇报技术方案")
                ),
                Map.ofEntries(
                        Map.entry("action", "CREATE"),
                        Map.entry("code", ""),
                        Map.entry("name", "德城教育云升级项目"),
                        Map.entry("industry", "教育"),
                        Map.entry("district", "德城区"),
                        Map.entry("amount", new BigDecimal("1200000.00"))
                )
        );
        String commitRes = mvc.perform(post("/api/opportunities/import/commit")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("items", commitItems))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdCount").value(2))
                .andExpect(jsonPath("$.updatedCount").value(0))
                .andExpect(jsonPath("$.items[1].code").value(org.hamcrest.Matchers.startsWith("IMP-")))
                .andReturn().getResponse().getContentAsString();
        long firstId = json.readTree(commitRes).path("items").get(0).path("id").asLong();

        // Verify follow-up and change log were saved for the imported opportunity
        mvc.perform(get("/api/opportunities/" + firstId + "/follow-ups").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].content").value("已完成首次需求调研"));

        // Duplicate code on CREATE should return 409
        mvc.perform(post("/api/opportunities/import/commit")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("items", List.of(
                                Map.of("action", "CREATE", "code", "AI-IMP-001", "name", "重复商机", "industry", "农商")
                        )))))
                .andExpect(status().isConflict());

        // 5. Upload Word .docx document -> AI extraction into 3 stages, matching existing code AI-IMP-001
        byte[] docxBytes;
        try (var doc = new XWPFDocument(); var out = new ByteArrayOutputStream()) {
            doc.createParagraph().createRun().setText("陵城智慧农业监测平台补充进展报告，编号 AI-IMP-001，合作伙伴德达科技，目前处于方案递送阶段。");
            var tbl = doc.createTable(2, 2);
            tbl.getRow(0).getCell(0).setText("采购方式");
            tbl.getRow(0).getCell(1).setText("招投标");
            tbl.getRow(1).getCell(0).setText("招标时间");
            tbl.getRow(1).getCell(1).setText("2026-12-20");
            doc.write(out);
            docxBytes = out.toByteArray();
        }
        nextLlmReply.set("""
                {
                  "summary": "识别出1条已有商机补充资料",
                  "opportunities": [
                    {
                      "code": "AI-IMP-001",
                      "name": "陵城智慧农业监测平台（新标题）",
                      "industry": "农商",
                      "purchaseMethod": "招投标",
                      "tenderDate": "2026-12-20",
                      "partner": "德达科技",
                      "progressStatus": "方案递送",
                      "blockers": "等待财政评审意见"
                    }
                  ]
                }
                """);
        var docxFile = new MockMultipartFile(
                "file", "proposal.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                docxBytes
        );
        mvc.perform(multipart("/api/opportunities/import/recognize-file")
                        .file(docxFile)
                        .header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("document"))
                .andExpect(jsonPath("$.items[0].action").value("UPDATE_FILL"))
                .andExpect(jsonPath("$.items[0].targetId").value(firstId))
                .andExpect(jsonPath("$.items[0].partner").value("德达科技"));

        // Commit UPDATE_FILL -> keeps original name & overview, fills empty partner/purchaseMethod/tenderDate/blockers
        mvc.perform(post("/api/opportunities/import/commit")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("items", List.of(
                                Map.ofEntries(
                                        Map.entry("action", "UPDATE_FILL"),
                                        Map.entry("targetId", firstId),
                                        Map.entry("name", "陵城智慧农业监测平台（新标题）"),
                                        Map.entry("industry", "农商"),
                                        Map.entry("purchaseMethod", "招投标"),
                                        Map.entry("tenderDate", "2026-12-20"),
                                        Map.entry("partner", "德达科技"),
                                        Map.entry("progressStatus", "方案递送"),
                                        Map.entry("blockers", "等待财政评审意见")
                                )
                        )))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updatedCount").value(1));

        mvc.perform(get("/api/opportunities/" + firstId).header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("陵城智慧农业监测平台"))
                .andExpect(jsonPath("$.partner").value("德达科技"))
                .andExpect(jsonPath("$.purchase_method").value("招投标"))
                .andExpect(jsonPath("$.blockers").value("等待财政评审意见"));

        // 6. Text paste recognition
        nextLlmReply.set("""
                {
                  "summary": "从文本识别出1条商机",
                  "opportunities": [
                    {"name": "齐河智慧政务热线", "industry": "党政", "district": "齐河县", "amountWan": 85, "overview": "建设12345智能语音客服"}
                  ]
                }
                """);
        mvc.perform(post("/api/opportunities/import/recognize-text")
                        .header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("text", "齐河县政务服务大厅计划投入85万元建设12345智能语音客服"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].name").value("齐河智慧政务热线"))
                .andExpect(jsonPath("$.items[0].amount").value(850000.00));

        // 7. Industry permission boundary: CLIENT authorized only for 教育 cannot import into 党政
        mvc.perform(post("/api/users").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"import_client\",\"displayName\":\"导入测试员\",\"password\":\"testpass123\",\"role\":\"CLIENT\",\"industries\":[\"教育\"]}"))
                .andExpect(status().isOk());
        String client = login("import_client", "testpass123");

        mvc.perform(post("/api/opportunities/import/commit")
                        .header("Authorization", client)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("items", List.of(
                                Map.of("action", "CREATE", "name", "越权商机", "industry", "党政")
                        )))))
                .andExpect(status().isForbidden());

        // Authorized industry succeeds for CLIENT
        mvc.perform(post("/api/opportunities/import/commit")
                        .header("Authorization", client)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("items", List.of(
                                Map.of("action", "CREATE", "name", "授权教育商机", "industry", "教育")
                        )))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdCount").value(1));
    }
}
