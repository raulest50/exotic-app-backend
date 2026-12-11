package exotic.app.planta.resource.agentassistant.excel;

import exotic.app.planta.service.agentassistant.AgentAssistantService;
import exotic.app.planta.service.agentassistant.excel.AssistantExcelService.ExcelFailure;
import exotic.app.planta.service.agentassistant.excel.AssistantExcelTypes.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.context.request.async.WebAsyncTask;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/** HTTP adapter only; spreadsheet files never use database import endpoints. */
@RestController
@RequestMapping("/agent-assistant/excel")
@RequiredArgsConstructor
public class AgentAssistantExcelResource {
    private final AgentAssistantService assistant;

    @GetMapping("/capabilities")
    public ResponseEntity<Capabilities> capabilities(Authentication authentication) {
        return noStore(assistant.excelCapabilities(authentication));
    }
    @PostMapping(value = "/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AttachmentView> upload(Authentication authentication, @RequestParam("file") MultipartFile file) throws IOException {
        try (var input = file.getInputStream()) {
            return noStore(assistant.uploadExcel(authentication, file.getOriginalFilename(), file.getSize(), input));
        }
    }
    @DeleteMapping("/attachments/{id}")
    public ResponseEntity<Void> remove(Authentication authentication, @PathVariable String id) {
        assistant.removeExcel(authentication, id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
    @PostMapping("/operations/{id}/exports")
    public ResponseEntity<ExportView> start(Authentication authentication, @PathVariable String id) {
        return noStore(assistant.startExcelExport(authentication, id));
    }
    @GetMapping("/exports/{id}")
    public ResponseEntity<ExportView> status(Authentication authentication, @PathVariable String id) {
        return noStore(assistant.excelExport(authentication, id));
    }
    @DeleteMapping("/exports/{id}")
    public ResponseEntity<Void> cancel(Authentication authentication, @PathVariable String id) {
        assistant.cancelExcelExport(authentication, id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
    @GetMapping("/exports/{id}/download")
    public WebAsyncTask<Void> download(Authentication authentication, @PathVariable String id, HttpServletResponse response) throws IOException {
        ExportView export = assistant.excelExport(authentication, id);
        if (!"READY".equals(export.state())) throw new ResponseStatusException(HttpStatus.CONFLICT, "El Excel todavía no está listo.");
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"consulta-exotic.xlsx\"");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setContentLengthLong(assistant.excelExportSize(authentication, id));
        return new WebAsyncTask<>(300_000L, () -> {
            assistant.downloadExcel(authentication, id, response.getOutputStream());
            return null;
        });
    }
    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
    @ExceptionHandler(ExcelFailure.class)
    public ResponseEntity<ProblemDetail> excelFailure(ExcelFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore())
                .body(ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(failure.status()), failure.getMessage()));
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> accessFailure(ResponseStatusException failure) {
        ProblemDetail body = ProblemDetail.forStatusAndDetail(failure.getStatusCode(), failure.getReason());
        if (failure instanceof AgentAssistantService.BackupPermissionRequired) body.setProperty("code", "BACKUP_PERMISSION_REQUIRED");
        return ResponseEntity.status(failure.getStatusCode()).cacheControl(CacheControl.noStore()).body(body);
    }
}
