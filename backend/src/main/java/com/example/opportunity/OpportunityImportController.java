package com.example.opportunity;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/opportunities/import")
class OpportunityImportController {
    private final OpportunityImportService service;

    OpportunityImportController(OpportunityImportService service) {
        this.service = service;
    }

    @GetMapping("/meta")
    Map<String, Object> meta(Authentication auth) {
        return service.meta(auth);
    }

    @PostMapping("/recognize-file")
    Map<String, Object> recognizeFile(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "auto") String mode,
            @RequestParam(required = false) Integer sheetIndex,
            @RequestParam(required = false) Integer headerRow,
            @RequestParam(defaultValue = "AUTO") String amountUnit,
            @RequestParam(defaultValue = "true") boolean useAi,
            @RequestParam(defaultValue = "") String instruction,
            Authentication auth
    ) throws IOException {
        return service.recognizeFile(file, mode, sheetIndex, headerRow, amountUnit, useAi, instruction, auth);
    }

    record TextRecognizeInput(
            @NotBlank(message = "请输入要识别的商机文本") @Size(max = 20000, message = "文本长度不能超过 20000 字") String text,
            @Size(max = 500) String instruction
    ) {}

    @PostMapping("/recognize-text")
    Map<String, Object> recognizeText(@Valid @RequestBody TextRecognizeInput input, Authentication auth) {
        return service.recognizeText(input.text(), input.instruction(), auth);
    }

    @PostMapping("/remap")
    Map<String, Object> remap(@RequestBody OpportunityImportService.RemapRequest input, Authentication auth) {
        return service.remapTable(input, auth);
    }

    record CommitRequest(@NotEmpty(message = "请至少选择一条商机") List<OpportunityImportService.CommitItem> items) {}

    @PostMapping("/commit")
    Map<String, Object> commit(@Valid @RequestBody CommitRequest input, Authentication auth) {
        return service.commit(input.items(), auth);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> handleStatus(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .body(Map.of("message", Objects.toString(ex.getReason(), "商机导入请求失败")));
    }
}
