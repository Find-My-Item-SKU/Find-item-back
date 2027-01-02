package com.capstone.findmyitem.returnrequest;

import com.capstone.findmyitem.common.api.ApiResponse;
import com.capstone.findmyitem.common.domain.ReturnRequestStatus;
import com.capstone.findmyitem.common.security.AuthenticatedUser;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class ClaimController {
    private final Claims claims;
    private final ClaimReader reader;
    private final ClaimActions actions;

    public ClaimController(Claims claims, ClaimReader reader, ClaimActions actions) {
        this.claims = claims;
        this.reader = reader;
        this.actions = actions;
    }

    @PostMapping(value="/items/{id}/return-requests", consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<?> submit(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable long id,
                                 @Valid @RequestBody Claims.Submission data) {
        return submitFiles(user, id, data, List.of());
    }

    @PostMapping(value="/items/{id}/return-requests", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<?> submitFiles(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable long id,
            @Valid @RequestPart("data") Claims.Submission data, @RequestPart("images") List<MultipartFile> images) {
        return ApiResponse.ok(claims.submit(id, user.userId(), data, images));
    }

    @PostMapping(value="/return-requests/{id}/evidence", consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<?> supplement(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable long id,
                                     @Valid @RequestBody Claims.Submission data) {
        return supplementFiles(user, id, data, List.of());
    }

    @PostMapping(value="/return-requests/{id}/evidence", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<?> supplementFiles(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable long id,
            @Valid @RequestPart("data") Claims.Submission data, @RequestPart("images") List<MultipartFile> images) {
        return ApiResponse.ok(claims.supplement(id, user.userId(), data, images));
    }

    @GetMapping("/me/return-requests")
    public ApiResponse<?> mine(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(reader.mine(user.userId()));
    }

    @GetMapping("/return-requests/{id}")
    public ApiResponse<?> detail(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable long id) {
        return ApiResponse.ok(reader.get(id, user.userId(), false));
    }

    @GetMapping("/return-requests/{id}/pickup")
    public ApiResponse<?> pickup(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable long id) {
        return ApiResponse.ok(reader.pickup(id, user.userId()));
    }

    @GetMapping("/admin/return-requests")
    public ApiResponse<?> queue(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok(reader.queue(user.userId()));
    }

    @GetMapping("/admin/return-requests/{id}")
    public ApiResponse<?> adminDetail(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable long id) {
        return ApiResponse.ok(reader.get(id, user.userId(), true));
    }

    @PostMapping("/admin/return-requests/{id}/{action:request-info|approve|reject|complete}")
    public ApiResponse<?> decide(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable long id,
                                 @PathVariable String action, @Valid @RequestBody Claims.Decision body) {
        if ("complete".equals(action)) return ApiResponse.ok(actions.complete(id, user.userId(), body));
        var next = switch (action) {
            case "approve" -> ReturnRequestStatus.APPROVED;
            case "reject" -> ReturnRequestStatus.REJECTED;
            case "request-info" -> ReturnRequestStatus.ADDITIONAL_INFO;
            default -> throw new IllegalArgumentException();
        };
        return ApiResponse.ok(claims.review(id, user.userId(), next, body));
    }

    @PostMapping("/admin/users/{id}/unlock")
    public ApiResponse<?> unlock(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable long id,
                                 @Valid @RequestBody ClaimActions.Release body) {
        actions.release(id, user.userId(), body);
        return ApiResponse.ok(true);
    }
}
