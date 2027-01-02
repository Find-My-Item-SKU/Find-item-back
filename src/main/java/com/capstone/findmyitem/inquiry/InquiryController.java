package com.capstone.findmyitem.inquiry;

import com.capstone.findmyitem.common.api.ApiResponse;
import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.common.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class InquiryController {
    private final Inquiries inquiries;
    public InquiryController(Inquiries inquiries) { this.inquiries = inquiries; }

    @GetMapping("/inquiries")
    public ApiResponse<?> list(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.ok(inquiries.list(actor.userId(), false));
    }

    @GetMapping("/admin/inquiries")
    public ApiResponse<?> open(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.ok(inquiries.list(actor.userId(), true));
    }

    @PostMapping("/inquiries")
    public ApiResponse<?> submit(@AuthenticationPrincipal AuthenticatedUser actor,
                                 @Valid @RequestBody Inquiries.Question body) {
        return ApiResponse.ok(inquiries.submit(actor.userId(), body));
    }

    @PostMapping("/inquiries/{id}/replies")
    public ApiResponse<?> reply(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable long id,
                                @Valid @RequestBody Inquiries.Answer body) {
        if (!actor.isAdmin()) throw new BusinessException(ErrorCode.FORBIDDEN);
        inquiries.answer(actor.userId(), id, body);
        return ApiResponse.ok(true);
    }
}
