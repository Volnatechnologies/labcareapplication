package com.volna.labcare.api;

import java.time.Instant;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/public")
public class PlatformController {

    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of(
            "service", "Volna LabCare API",
            "status", "RUNNING",
            "timestamp", Instant.now().toString()
        );
    }
}
