package com.capstone.findmyitem.storage.controller;

import com.capstone.findmyitem.common.api.ApiResponse;
import com.capstone.findmyitem.common.security.AuthenticatedUser;
import com.capstone.findmyitem.location.service.CampusLocations;
import com.capstone.findmyitem.storage.service.CampusStorage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class StorageController {
    private final CampusStorage storage;
    private final CampusLocations sites;

    public StorageController(CampusStorage storage, CampusLocations sites) {
        this.storage = storage;
        this.sites = sites;
    }

    @GetMapping("/storage-locations")
    public ApiResponse<?> sites() { return ApiResponse.ok(sites.list()); }

    @GetMapping("/storage-locations/{id}")
    public ApiResponse<?> get(@PathVariable long id) { return ApiResponse.ok(sites.get(id)); }

    @PostMapping("/admin/storage-locations")
    public ApiResponse<?> add(@Valid @RequestBody CampusLocations.NewSite body) {
        return ApiResponse.ok(sites.add(body));
    }

    @PatchMapping("/admin/storage-locations/{id}")
    public ApiResponse<?> change(@PathVariable long id, @Valid @RequestBody CampusLocations.Change body) {
        sites.update(id, body);
        return ApiResponse.ok(true);
    }

    @GetMapping("/admin/storage-records")
    public ApiResponse<?> pending() { return ApiResponse.ok(storage.pending()); }

    public record Confirm(Long publicImageId, @Size(max=500) String privatePickupNote) {}

    @PostMapping("/admin/storage-records/{id}/confirm")
    public ApiResponse<?> confirm(@PathVariable long id, @AuthenticationPrincipal AuthenticatedUser actor,
                                  @Valid @RequestBody Confirm body) {
        storage.confirm(id, actor.userId(), body.publicImageId(), body.privatePickupNote());
        return ApiResponse.ok(true);
    }
}
