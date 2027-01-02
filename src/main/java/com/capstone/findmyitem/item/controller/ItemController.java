package com.capstone.findmyitem.item.controller;

import com.capstone.findmyitem.common.api.ApiMeta;
import com.capstone.findmyitem.common.api.ApiResponse;
import com.capstone.findmyitem.common.domain.ItemType;
import com.capstone.findmyitem.common.security.AuthenticatedUser;
import com.capstone.findmyitem.item.dto.MapItemFilter;
import com.capstone.findmyitem.item.service.ItemCatalog;
import com.capstone.findmyitem.item.service.ItemRegistration;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class ItemController {
    private final ItemCatalog items;
    private final ItemRegistration registration;

    public ItemController(ItemCatalog items, ItemRegistration registration) {
        this.items = items;
        this.registration = registration;
    }

    @GetMapping("/categories")
    public ApiResponse<?> categories() { return ApiResponse.ok(items.categories()); }

    private ApiResponse<?> paged(Page<?> rows) {
        return ApiResponse.ok(rows.getContent(), ApiMeta.ofPage(rows.getNumber(), rows.getSize(), rows.getTotalElements()));
    }

    @GetMapping("/items")
    public ApiResponse<?> search(@ModelAttribute MapItemFilter filter, @RequestParam(defaultValue="") String q,
                                 @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="30") int size) {
        return paged(items.search(filter, PageRequest.of(page, size), q, false));
    }

    @GetMapping("/map/items")
    public ApiResponse<?> map(@ModelAttribute MapItemFilter filter, @RequestParam(defaultValue="0") int page,
                              @RequestParam(defaultValue="100") int size) {
        return paged(items.searchPublicMapItems(filter, PageRequest.of(page, size)));
    }

    @GetMapping("/items/{id}")
    public ApiResponse<?> detail(@PathVariable long id) { return ApiResponse.ok(items.detail(id)); }

    @GetMapping("/me/items")
    public ApiResponse<?> mine(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.ok(items.mine(actor.userId()));
    }

    @PostMapping(value="/items/{type:lost|found}", consumes=MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<?> create(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable String type,
                                 @Valid @RequestBody ItemRegistration.Draft data) {
        return createWithPhotos(actor, type, data, List.of());
    }

    @PostMapping(value="/items/{type:lost|found}", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<?> createWithPhotos(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable String type,
            @Valid @RequestPart("data") ItemRegistration.Draft data, @RequestPart("images") List<MultipartFile> images) {
        return ApiResponse.ok(registration.register(actor.userId(), "found".equals(type) ? ItemType.FOUND : ItemType.LOST,
                data, images));
    }

    @PatchMapping("/items/{id}")
    public ApiResponse<?> change(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable long id,
                                 @Valid @RequestBody ItemRegistration.Change data) {
        registration.change(id, actor.userId(), data);
        return ApiResponse.ok(true);
    }

    @DeleteMapping("/items/{id}")
    public ApiResponse<?> delete(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable long id) {
        registration.delete(id, actor.userId());
        return ApiResponse.ok(true);
    }
}
