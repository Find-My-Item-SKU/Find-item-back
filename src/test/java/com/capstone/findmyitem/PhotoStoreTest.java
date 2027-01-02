package com.capstone.findmyitem;

import static com.capstone.findmyitem.common.error.ErrorCode.IMAGE_ACCESS_DENIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.capstone.findmyitem.common.db.Inserts;
import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.image.service.PhotoStore;
import com.capstone.findmyitem.item.service.ItemCatalog;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ActiveProfiles("test")
@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:photo_store;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
class PhotoStoreTest {
    @TempDir static Path uploads;
    @DynamicPropertySource static void uploads(DynamicPropertyRegistry registry) {
        registry.add("app.storage.upload-base-dir", () -> uploads.toString());
    }

    @Autowired PhotoStore photos;
    @Autowired ItemCatalog catalog;
    @Autowired JdbcTemplate db;
    @Autowired Inserts inserts;
    @Autowired PlatformTransactionManager transactions;
    private long owner, admin, member, item;
    private MockMultipartFile photo;

    private long user(String role) {
        return inserts.insert("INSERT INTO users(email,password_hash,nickname,role) VALUES(?,'!disabled','test',?)",
                UUID.randomUUID() + "@example.invalid", role);
    }

    @BeforeEach void setup() throws IOException {
        owner = user("USER");
        member = user("USER");
        admin = user("ADMIN");
        item = inserts.insert("""
                INSERT INTO items(user_id,category_id,item_type,title,description,place_description,occurred_at,status)
                VALUES(?,1,'FOUND','이어폰','흰색','성결관',CURRENT_TIMESTAMP,'STORED')
                """, owner);
        var data = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB), "jpg", data);
        photo = new MockMultipartFile("images", "input.jpg", "image/jpeg", data.toByteArray());
    }

    private String key(long id) {
        return db.queryForObject("SELECT image_path FROM item_images WHERE id=?", String.class, id);
    }

    private void assertPair(String key, boolean present) {
        for (String suffix : List.of("", ".thumb.jpg"))
            assertThat(Files.isRegularFile(uploads.resolve(key + suffix))).as(key + suffix).isEqualTo(present);
    }

    @Test void changingVisibilityMovesBothFilesOnlyAfterCommit() {
        photos.saveItem(item, List.of(photo), true);
        long id = photos.privateIds(item).getFirst();
        String original = key(id);
        assertThat(original).matches("private/members/" + owner + "/items/" + item + "/[a-f0-9]{32}[.]jpg");
        assertPair(original, true);
        byte[] full = photos.privateImage(item, id, admin);
        assertThatThrownBy(() -> photos.privateImage(item, id, member)).isInstanceOf(BusinessException.class);
        String staged = new TransactionTemplate(transactions).execute(status -> {
            photos.selectPublic(item, id);
            var pending = key(id);
            assertPair(pending, true);
            assertPair(original, true);
            status.setRollbackOnly();
            return pending;
        });
        assertPair(staged, false);
        assertPair(original, true);
        assertThat(key(id)).isEqualTo(original);
        assertThat(catalog.detail(item).publicImageId()).isNull();

        photos.selectPublic(item, id);
        String published = key(id);
        assertThat(published).matches("public/items/" + item + "/[a-f0-9]{32}[.]jpg");
        assertPair(original, false);
        assertPair(published, true);
        assertThat(catalog.detail(item).publicImageId()).isEqualTo(id);
        assertThat(photos.publicImage(item, id, false)).isEqualTo(full);
        assertThat(photos.publicImage(item, id, true).length).isLessThan(full.length);

        photos.hidePublic(item);
        String hidden = key(id);
        assertThat(hidden).startsWith("private/members/" + owner + "/items/" + item + "/");
        assertPair(published, false);
        assertPair(hidden, true);
        assertThat(catalog.detail(item).publicImageId()).isNull();
        assertThatThrownBy(() -> photos.publicImage(item, id, true)).isInstanceOf(BusinessException.class);
        assertThat(photos.privateImage(item, id, admin)).isEqualTo(full);
        photos.removeItemOnCommit(item);
        assertPair(hidden, false);
        assertThat(photos.privateIds(item)).isEmpty();
    }

    @Test void evidenceIsScopedToTheRequestAndTextOnlyEvidenceDoesNotUseAPhotoSlot() {
        long request = inserts.insert("""
                INSERT INTO return_requests(found_item_id,requester_id,ownership_description,status,evidence_version)
                VALUES(?,?,'각인','ADMIN_REVIEW',2)
                """, item, member);
        db.update("""
                INSERT INTO return_request_images(return_request_id,submitted_by,submission_version,description)
                VALUES(?,?,2,'추가 설명')
                """, request, member);
        photos.saveEvidence(request, List.of(photo, photo, photo));
        long image = db.queryForObject("""
                SELECT MIN(id) FROM return_request_images WHERE return_request_id=? AND submitted_by=?
                AND submission_version=2 AND content_type='image/jpeg' AND image_path IS NOT NULL
                """, Long.class, request, member);
        var key = db.queryForObject("SELECT image_path FROM return_request_images WHERE id=?", String.class, image);
        assertThat(key).matches("private/members/" + member + "/evidence/" + request + "/[a-f0-9]{32}[.]jpg");
        assertThat(uploads.resolve(key)).isRegularFile();
        byte[] own = photos.evidence(request, image, member, false);
        assertThat(photos.evidence(request, image, admin, true)).isEqualTo(own);
        assertThatThrownBy(() -> photos.evidence(request, image, owner, false)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> photos.evidence(request + 1, image, member, false)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> photos.saveEvidence(request, List.of(photo))).isInstanceOf(BusinessException.class);
        db.update("UPDATE return_request_images SET submitted_by=? WHERE id=?", owner, image);
        assertThatThrownBy(() -> photos.evidence(request, image, member, false)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> photos.evidence(request, image, admin, true)).isInstanceOf(BusinessException.class);
    }

    @Test void legacyH2PhotosRemainReadableButPrivateAndCrossItemKeysAreNeverPublic() throws IOException {
        String legacy = UUID.randomUUID() + ".jpg";
        Files.write(uploads.resolve(legacy), photo.getBytes());
        long id = inserts.insert("INSERT INTO item_images(item_id,image_type,image_path) VALUES(?,'PUBLIC',?)",
                item, legacy);
        assertThat(catalog.detail(item).publicImageId()).isEqualTo(id);
        assertThat(photos.publicImage(item, id, true)).isEqualTo(photo.getBytes());
        photos.hidePublic(item);
        assertThat(uploads.resolve(legacy)).doesNotExist();
        assertThat(photos.privateImage(item, id, admin)).isEqualTo(photo.getBytes());
        for (String invalid : List.of(key(id), "public/items/" + (item + 1) + "/" + "a".repeat(32) + ".jpg",
                "public/items/" + item + "/../../" + legacy)) {
            db.update("UPDATE item_images SET image_type='PUBLIC',image_path=? WHERE id=?", invalid, id);
            assertThat(catalog.detail(item).publicImageId()).isNull();
            assertThatThrownBy(() -> photos.publicImage(item, id, false))
                    .isInstanceOf(BusinessException.class).hasMessage(IMAGE_ACCESS_DENIED.getDefaultMessage());
        }
    }
}
