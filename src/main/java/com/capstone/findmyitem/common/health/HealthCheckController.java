package com.capstone.findmyitem.common.health;

import com.capstone.findmyitem.common.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.sql.Connection;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/health")
public class HealthCheckController {

    private final DataSource dataSource;
    private final String aiProvider;

    public HealthCheckController(
            DataSource dataSource,
            @Value("${app.ai.provider:MOCK}") String aiProvider
    ) {
        this.dataSource = dataSource;
        this.aiProvider = aiProvider;
    }

    @GetMapping
    public ApiResponse<HealthStatusDto> checkHealth() {
        boolean dbConnected = false;
        String dbProductName = "UNKNOWN";
        try (Connection connection = dataSource.getConnection()) {
            dbConnected = connection.isValid(2);
            dbProductName = connection.getMetaData().getDatabaseProductName();
        } catch (Exception ignored) {
            dbConnected = false;
        }
        return ApiResponse.ok(new HealthStatusDto(dbConnected ? "UP" : "DEGRADED", dbConnected, dbProductName, aiProvider));
    }

    @PostMapping("/echo")
    public ApiResponse<EchoResponseDto> validateEcho(@Valid @RequestBody EchoRequestDto request) {
        return ApiResponse.ok(new EchoResponseDto(request.message().trim()));
    }

    public record HealthStatusDto(
            String status,
            boolean databaseConnected,
            String databaseProduct,
            String aiVerificationProvider
    ) {
    }

    public record EchoRequestDto(
            @NotBlank(message = "message는 필수 입력값입니다.")
            String message
    ) {
    }

    public record EchoResponseDto(
            String echoedMessage
    ) {
    }
}
