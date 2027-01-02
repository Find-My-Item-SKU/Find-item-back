package com.capstone.findmyitem.item.controller;

import com.capstone.findmyitem.common.api.ApiResponse;
import com.capstone.findmyitem.common.security.AuthenticatedUser;
import com.capstone.findmyitem.inquiry.Inquiries;
import com.capstone.findmyitem.report.Reports;
import com.capstone.findmyitem.item.service.ItemCatalog;
import com.capstone.findmyitem.location.service.CampusLocations;
import com.capstone.findmyitem.notification.service.Inbox;
import com.capstone.findmyitem.returnrequest.ClaimLimits;
import com.capstone.findmyitem.returnrequest.ClaimReader;
import com.capstone.findmyitem.storage.service.CampusStorage;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/me")
public class BoardController {
    private final ItemCatalog items;
    private final ClaimReader claims;
    private final ClaimLimits limits;
    private final Inbox inbox;
    private final Inquiries inquiries;
    private final CampusStorage storage;
    private final CampusLocations sites;
    private final JdbcTemplate db;
    private final Reports reports;

    public BoardController(ItemCatalog items, ClaimReader claims, ClaimLimits limits, Inbox inbox,
                           Inquiries inquiries, CampusStorage storage, CampusLocations sites, JdbcTemplate db, Reports reports) {
        this.reports = reports;
        this.items = items;
        this.claims = claims;
        this.limits = limits;
        this.inbox = inbox;
        this.inquiries = inquiries;
        this.storage = storage;
        this.sites = sites;
        this.db = db;
    }

    public record Feed(List<ItemCatalog.Item> items, Long nextBefore) {}

    @GetMapping("/feed")
    public ApiResponse<Feed> more(@RequestParam long before) { return ApiResponse.ok(feed(before)); }

    private Feed feed(long before) {
        final int size = 100;
        var rows = items.feed(before, size + 1);
        return rows.size() <= size ? new Feed(rows, null) :
                new Feed(rows.subList(0, size), rows.get(size - 1).id());
    }

    // Serve a coherent view after mutations. Never cache a board across principals.
    @GetMapping("/board")
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public ApiResponse<?> snapshot(@AuthenticationPrincipal AuthenticatedUser actor) {
        long id = actor.userId();
        var data = new LinkedHashMap<String,Object>();
        data.put("userId", id);
        data.put("role", actor.role());
        data.put("feed", feed(Long.MAX_VALUE));
        data.put("mine", items.mine(id));
        data.put("requests", claims.latest(id));
        data.put("limits", limits.get(id));
        data.put("preferences", inbox.preferences(id));
        data.put("notifications", inbox.list(id));
        data.put("inquiries", inquiries.list(id, false));
        data.put("sites", sites.list());
        if (actor.isAdmin()) {
            data.put("admin", Map.of(
                    "reports", reports.pending(),
                    "pending", storage.pending(),
                    "requests", claims.queue(id),
                    "blocked", limits.blocked(),
                    "inquiries", inquiries.list(id, true),
                    "completed", db.queryForObject("SELECT COUNT(*) FROM return_requests WHERE status='COMPLETED'", Long.class)));
        }
        return ApiResponse.ok(data);
    }
}
