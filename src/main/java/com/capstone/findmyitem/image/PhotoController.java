package com.capstone.findmyitem.image;

import com.capstone.findmyitem.common.security.AuthenticatedUser;
import com.capstone.findmyitem.image.service.PhotoStore;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class PhotoController {
    private final PhotoStore photos;
    public PhotoController(PhotoStore photos) { this.photos = photos; }

    private ResponseEntity<byte[]> image(byte[] data) {
        MediaType type = MediaType.IMAGE_JPEG;
        if (data.length >= 8 && data[0] == (byte) 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G')
            type = MediaType.IMAGE_PNG;
        else if (data.length >= 12 && data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P')
            type = MediaType.parseMediaType("image/webp");
        return ResponseEntity.ok().contentType(type).cacheControl(CacheControl.noStore()).body(data);
    }

    @GetMapping("/items/{id}/images/{photo}")
    public ResponseEntity<byte[]> item(@PathVariable long id, @PathVariable long photo,
                                        @RequestParam(defaultValue="false") boolean thumbnail) {
        return image(photos.publicImage(id, photo, thumbnail));
    }

    @GetMapping("/admin/items/{id}/images/{photo}")
    public ResponseEntity<byte[]> review(@PathVariable long id, @PathVariable long photo,
                                         @AuthenticationPrincipal AuthenticatedUser actor) {
        return image(photos.privateImage(id, photo, actor.userId()));
    }

    @GetMapping("/return-requests/{id}/images/{photo}")
    public ResponseEntity<byte[]> evidence(@PathVariable long id, @PathVariable long photo,
                                           @AuthenticationPrincipal AuthenticatedUser actor) {
        return image(photos.evidence(id, photo, actor.userId(), actor.isAdmin()));
    }
}
