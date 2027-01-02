package com.capstone.findmyitem.notification;

import com.capstone.findmyitem.common.api.ApiResponse;
import com.capstone.findmyitem.common.security.AuthenticatedUser;
import com.capstone.findmyitem.notification.service.Inbox;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class InboxController {
    private final Inbox inbox;
    public InboxController(Inbox inbox) { this.inbox = inbox; }

    @GetMapping("/notifications")
    public ApiResponse<?> list(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.ok(inbox.list(actor.userId()));
    }

    @PatchMapping("/notifications/{id}/read")
    public ApiResponse<?> read(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable long id,
                               @RequestParam(defaultValue="false") boolean through) {
        inbox.markRead(actor.userId(), id, through);
        return ApiResponse.ok(true);
    }

    @GetMapping("/me/alerts")
    public ApiResponse<?> get(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.ok(inbox.preferences(actor.userId()));
    }

    @PatchMapping("/me/alerts")
    public ApiResponse<?> save(@AuthenticationPrincipal AuthenticatedUser actor,
                               @Valid @RequestBody Inbox.Preferences prefs) {
        inbox.save(actor.userId(), prefs);
        return ApiResponse.ok(true);
    }
}
