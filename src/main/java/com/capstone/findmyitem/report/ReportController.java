package com.capstone.findmyitem.report;

import com.capstone.findmyitem.common.api.ApiResponse;
import com.capstone.findmyitem.common.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ReportController {
    private final Reports reports;
    public ReportController(Reports reports) { this.reports=reports; }

    @PostMapping("/items/{id}/reports")
    public ApiResponse<?> report(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable long id,
                                 @Valid @RequestBody Reports.NewReport data) {
        return ApiResponse.ok(reports.submit(id,actor.userId(),data));
    }

    @GetMapping("/admin/reports")
    public ApiResponse<?> pending() { return ApiResponse.ok(reports.pending()); }

    @PostMapping("/admin/reports/{id}/review")
    public ApiResponse<?> review(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable long id,
                                 @Valid @RequestBody Reports.Decision data) {
        reports.decide(actor.userId(),id,data);
        return ApiResponse.ok(true);
    }
}
