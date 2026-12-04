package exotic.app.planta.resource.commons;

import exotic.app.planta.dto.ApplicationVersionResponse;
import exotic.app.planta.service.commons.ApplicationVersionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Uses the application's existing authenticated-request security rule. */
@RestController
@RequestMapping("/api/system/version")
@RequiredArgsConstructor
public class ApplicationVersionResource {

    private final ApplicationVersionService applicationVersionService;

    @GetMapping
    public ResponseEntity<ApplicationVersionResponse> getVersion() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(applicationVersionService.getVersion());
    }
}
