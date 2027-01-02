package com.capstone.findmyitem.image.service;

import static com.capstone.findmyitem.common.error.ErrorCode.*;
import static com.capstone.findmyitem.image.service.PhotoFiles.privateItem;
import static com.capstone.findmyitem.image.service.PhotoFiles.publicItem;

import com.capstone.findmyitem.auth.service.AuthorizationService;
import com.capstone.findmyitem.common.db.Database;
import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.image.dto.PrivateImageRefInfo;
import jakarta.annotation.PreDestroy;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class PhotoStore implements ImageService {
    private final JdbcTemplate db;
    private final Database database;
    private final AuthorizationService auth;
    private final PhotoFiles files;

    public PhotoStore(JdbcTemplate db, Database database, AuthorizationService auth,
                      @Value("${app.storage.upload-base-dir}") String directory,
                      @Value("${spring.datasource.url}") String dataSource) throws IOException {
        this.db = db;
        this.database = database;
        this.auth = auth;
        files = new PhotoFiles(directory, !database.mysql(),
                dataSource.startsWith("jdbc:h2:mem:find_my_item_preview"));
    }

    @PreDestroy
    void cleanupPreview() throws IOException {
        files.cleanupPreview();
    }

    private record VerificationPhoto(long id, long member, String key, String type) {}

    private List<VerificationPhoto> verificationPhotos(long item) {
        String source = database.mysql() ? """
                SELECT p.image_id,p.member_id,p.storage_key,p.content_type
                FROM private_item_images p JOIN items i ON i.id=p.item_id
                WHERE p.item_id=?
                """ : """
                SELECT p.id AS image_id,i.user_id,p.image_path,p.mime_type
                FROM item_images p JOIN items i ON i.id=p.item_id
                WHERE p.item_id=? AND p.image_type='PRIVATE' AND p.deleted_at IS NULL
                """;
        return db.query(source + """
                AND i.deleted_at IS NULL AND i.item_type='FOUND'
                AND i.status IN ('STORAGE_PENDING','STORED','RETURN_IN_PROGRESS') ORDER BY image_id
                """, (r, n) -> new VerificationPhoto(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4)), item)
                .stream().filter(p -> files.accepts(privateItem(p.member(), item), p.key())).toList();
    }

    @Override
    public List<PrivateImageRefInfo> getVerificationImages(Long itemId) {
        return verificationPhotos(itemId).stream()
                .map(p -> new PrivateImageRefInfo(p.id(), p.key(), p.type())).toList();
    }

    public List<Long> privateIds(long itemId) {
        return getVerificationImages(itemId).stream().map(PrivateImageRefInfo::imageId).toList();
    }

    // Never trust a filename, a declared MIME type or EXIF. Limit pixels before decoding.
    private BufferedImage decode(MultipartFile upload) {
        if (upload.getSize() > 10 * 1024 * 1024) throw new BusinessException(IMAGE_TOO_LARGE);
        try (var input = upload.getInputStream(); var stream = new MemoryCacheImageInputStream(input)) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException();
            var reader = readers.next();
            try {
                if (!"jpeg".equalsIgnoreCase(reader.getFormatName()) && !"png".equalsIgnoreCase(reader.getFormatName()))
                    throw new IOException();
                reader.setInput(stream, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || w > 8192 || h > 8192 || (long) w * h > 24000000) throw new IOException();
                int step = (Math.max(w, h) + 2047) / 2048;
                var param = reader.getDefaultReadParam();
                param.setSourceSubsampling(step, step, 0, 0);
                var src = reader.read(0, param);
                var clean = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
                var graphics = clean.createGraphics();
                try { graphics.drawImage(src, 0, 0, Color.WHITE, null); }
                finally { graphics.dispose(); }
                return clean;
            } finally { reader.dispose(); }
        } catch (IOException | IllegalArgumentException ex) {
            throw new BusinessException(INVALID_INPUT, "사진을 확인해 주세요. JPEG 또는 PNG 형식만 지원해요.");
        }
    }

    private static byte[] jpeg(BufferedImage image) throws IOException {
        var out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "jpeg", out)) throw new IOException("No JPEG encoder available");
        return out.toByteArray();
    }

    private static BufferedImage scale(BufferedImage image, int maxDimension) {
        double factor = (double) maxDimension / Math.max(image.getWidth(), image.getHeight());
        int width = Math.max(1, (int) Math.round(image.getWidth() * factor));
        int height = Math.max(1, (int) Math.round(image.getHeight() * factor));
        var small = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = small.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, width, height, null);
        } finally { graphics.dispose(); }
        return small;
    }

    private String store(String scope, MultipartFile photo, boolean makeThumbnail) {
        var image = decode(photo);
        try {
            boolean preview = makeThumbnail && Math.max(image.getWidth(), image.getHeight()) > 320;
            return files.save(scope, jpeg(image), preview ? jpeg(scale(image, 320)) : null);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    @Transactional
    public void saveItem(long id, List<MultipartFile> photos, boolean found) {
        if (photos.isEmpty()) return;
        if (photos.size() > (found ? 3 : 1)) throw new BusinessException(INVALID_INPUT, "등록 가능한 사진 수를 초과했어요.");
        String scope = found ? privateItem(db.queryForObject("SELECT user_id FROM items WHERE id=?", Long.class, id), id)
                : publicItem(id);
        for (int index = 0; index < photos.size(); index++) {
            db.update("INSERT INTO item_images(item_id,image_path,image_type,sort_order) VALUES(?,?,?,?)",
                    id, store(scope, photos.get(index), true), found ? "PRIVATE" : "PUBLIC", index);
        }
    }

    @Transactional
    public void selectPublic(long id, Long imageId) {
        if (imageId == null) return; // An administrator may keep every photograph private.
        if (reclassify(id, imageId) != 1) throw new BusinessException(IMAGE_ACCESS_DENIED);
    }

    @Transactional
    public void hidePublic(long id) {
        if (reclassify(id, null) == 0) throw new BusinessException(INVALID_INPUT, "공개 사진이 없어요.");
    }

    private record ItemPhoto(long id, long member, String key, String type) {
        String scope(long item) {
            return "PUBLIC".equals(type) ? publicItem(item) : privateItem(member, item);
        }
    }

    private List<ItemPhoto> lockPhotos(long item) {
        return db.query("""
                SELECT p.id,i.user_id,p.image_path,p.image_type FROM item_images p JOIN items i ON i.id=p.item_id
                WHERE p.item_id=? AND p.deleted_at IS NULL AND i.deleted_at IS NULL FOR UPDATE
                """, (r,n) -> new ItemPhoto(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4)), item);
    }

    // Intake publishes one selected photo. A privacy report hides every public photo.
    private int reclassify(long item, Long selected) {
        boolean publish = selected != null;
        int count = 0;
        for (var photo : lockPhotos(item)) {
            if (publish && photo.id() != selected) continue;
            if (!(publish ? "PRIVATE" : "PUBLIC").equals(photo.type())) continue;
            if (!publish && !files.accepts(publicItem(item), photo.key())) continue;
            String next = files.reclassify(photo.scope(item), photo.key(),
                    publish ? publicItem(item) : privateItem(photo.member(), item));
            if (db.update("""
                    UPDATE item_images SET image_type=?,image_path=?
                    WHERE item_id=? AND id=? AND image_type=? AND deleted_at IS NULL
                    """, publish ? "PUBLIC" : "PRIVATE", next, item, photo.id(), photo.type()) != 1)
                throw new BusinessException(IMAGE_ACCESS_DENIED);
            count++;
        }
        return count;
    }

    @Transactional
    public void saveEvidence(long id, List<MultipartFile> photos) {
        if (photos.isEmpty()) return;
        record Request(long member, int version) {}
        var request = db.queryForObject("SELECT requester_id,evidence_version FROM return_requests WHERE id=? FOR UPDATE",
                (r,n) -> new Request(r.getLong(1), r.getInt(2)), id);
        if (photos.size() + db.queryForObject("""
                SELECT COUNT(*) FROM return_request_images WHERE return_request_id=? AND image_path IS NOT NULL
                """,
                Integer.class, id) > 3) throw new BusinessException(INVALID_INPUT, "증빙 사진은 총 3장까지 가능해요.");
        for (var photo : photos) {
            String key = store(PhotoFiles.evidence(request.member(), id), photo, false);
            db.update("""
                    INSERT INTO return_request_images(return_request_id,image_path,submitted_by,submission_version,content_type)
                    VALUES(?,?,?,?,'image/jpeg')
                    """, id, key, request.member(), request.version());
        }
    }

    @Transactional
    public void removeItemOnCommit(long id) {
        for (var photo : lockPhotos(id)) {
            if (files.accepts(photo.scope(id), photo.key())) files.removeOnCommit(photo.scope(id), photo.key());
        }
        db.update("UPDATE item_images SET deleted_at=CURRENT_TIMESTAMP WHERE item_id=? AND deleted_at IS NULL", id);
    }

    public byte[] publicImage(long itemId, long imageId, boolean small) {
        String source = database.mysql() ? """
                SELECT p.storage_key FROM public_file_lookup p
                """ : """
                SELECT f.image_path FROM public_images p JOIN item_images f ON f.id=p.image_id
                """;
        var keys = db.queryForList(source + """
                JOIN items i ON i.id=p.item_id
                WHERE p.item_id=? AND p.image_id=? AND i.deleted_at IS NULL
                AND i.status IN ('SEARCHING','STORED','RETURN_IN_PROGRESS')
                """, String.class, itemId, imageId);
        if (keys.size() != 1) throw new BusinessException(IMAGE_ACCESS_DENIED);
        return files.read(publicItem(itemId), keys.getFirst(), small);
    }

    public byte[] privateImage(long itemId, long imageId, Long actor) {
        auth.requireAdmin(actor);
        var photo = verificationPhotos(itemId).stream().filter(p -> p.id() == imageId)
                .findFirst().orElseThrow(() -> new BusinessException(IMAGE_ACCESS_DENIED));
        return files.read(privateItem(photo.member(), itemId), photo.key(), false);
    }

    private String ownEvidence(long requestId, long imageId, long member) {
        if (database.mysql()) {
            // Keep the OUT parameter on this connection. A file reader with
            // EXECUTE alone should not also need access to routine metadata.
            return db.execute((ConnectionCallback<String>) connection -> {
                try (var query = connection.createStatement()) {
                    try (var call = connection.prepareStatement("CALL s33_private_key(?,'EVIDENCE',?,@photo_key)")) {
                        call.setLong(1, member);
                        call.setLong(2, imageId);
                        call.execute();
                        try (var result = query.executeQuery("SELECT @photo_key")) {
                            return result.next() ? result.getString(1) : null;
                        }
                    } finally {
                        query.execute("SET @photo_key=NULL");
                    }
                }
            });
        }
        return db.queryForList("""
                SELECT e.image_path FROM return_request_images e JOIN return_requests r ON r.id=e.return_request_id
                JOIN users u ON u.id=r.requester_id
                WHERE r.id=? AND e.id=? AND u.id=? AND u.account_status='ACTIVE' AND u.deleted_at IS NULL
                AND e.image_path IS NOT NULL
                AND (e.submitted_by=u.id OR (e.submitted_by IS NULL AND e.image_path NOT LIKE '%/%'))
                """, String.class, requestId, imageId, member).stream().findFirst().orElse(null);
    }

    public byte[] evidence(long requestId, long imageId, Long userId, boolean admin) {
        String key = ownEvidence(requestId, imageId, userId);
        if (key != null) return files.read(PhotoFiles.evidence(userId, requestId), key, false);
        if (!admin) throw new BusinessException(IMAGE_ACCESS_DENIED);
        auth.requireAdmin(userId);
        String source = database.mysql() ? """
                SELECT p.member_id,p.storage_key FROM private_evidence p JOIN return_requests r ON r.id=p.request_id
                WHERE p.request_id=? AND p.evidence_id=?
                """ : """
                SELECT r.requester_id,p.image_path FROM return_request_images p JOIN return_requests r ON r.id=p.return_request_id
                WHERE r.id=? AND p.id=? AND p.image_path IS NOT NULL
                AND (p.submitted_by=r.requester_id OR (p.submitted_by IS NULL AND p.image_path NOT LIKE '%/%'))
                """;
        record Evidence(long member, String key) {}
        var result = db.query(source + """
                AND r.requester_id<>? AND r.status IN ('ADMIN_REVIEW','ADDITIONAL_INFO','APPROVED')
                """, (r,n) -> new Evidence(r.getLong(1), r.getString(2)), requestId, imageId, userId);
        if (result.size() != 1) throw new BusinessException(IMAGE_ACCESS_DENIED);
        var photo = result.getFirst();
        return files.read(PhotoFiles.evidence(photo.member(), requestId), photo.key(), false);
    }
}
