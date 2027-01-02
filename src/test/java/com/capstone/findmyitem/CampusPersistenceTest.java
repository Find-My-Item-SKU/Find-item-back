package com.capstone.findmyitem;

import static org.assertj.core.api.Assertions.assertThat;

import com.capstone.findmyitem.common.domain.ItemType;
import com.capstone.findmyitem.common.domain.UserRole;
import com.capstone.findmyitem.image.service.PhotoStore;
import com.capstone.findmyitem.item.service.ItemCatalog;
import com.capstone.findmyitem.item.service.ItemRegistration;
import com.capstone.findmyitem.user.repository.UserRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import javax.imageio.ImageIO;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.web.MockMultipartFile;

class CampusPersistenceTest {
    @TempDir Path temp;

    private ConfigurableApplicationContext start() {
        return new SpringApplicationBuilder(FindMyItemApplication.class).run(
                "--spring.profiles.active=local,campus",
                "--spring.datasource.url=jdbc:h2:file:" + temp.resolve("db/campus") +
                        ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
                "--app.storage.upload-base-dir=" + temp.resolve("uploads"),
                "--server.port=0", "--server.address=127.0.0.1", "--spring.main.banner-mode=off",
                "--CAMPUS_ADMIN_EMAIL=admin@example.test", "--CAMPUS_ADMIN_PASSWORD=local-test-only",
                "--logging.level.root=WARN");
    }

    @Test
    void dockerBootstrapScriptsCanBeBaselinedAndUpgradedWithoutDuplicateColumns() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:from_docker;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa", "");
        var scripts = new ResourceDatabasePopulator(new FileSystemResource("database/schema.sql"),
                new FileSystemResource("database/seed.sql"));
        scripts.execute(source);
        var db = new JdbcTemplate(source);
        db.update("UPDATE storage_locations SET name='사용자 지정 장소' WHERE id=2");
        var flyway = Flyway.configure().dataSource(source).locations("classpath:db/migration", "classpath:db/h2")
                .baselineOnMigrate(true).load();
        flyway.migrate();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(db.queryForObject("SELECT name FROM storage_locations WHERE id=1", String.class)).startsWith("성결관");
        assertThat(db.queryForObject("SELECT name FROM storage_locations WHERE id=2", String.class)).isEqualTo("사용자 지정 장소");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM revoked_sessions", Integer.class)).isZero();
    }

    @Test
    void existingCampusDataSurvivesTheV4Upgrade() {
        var source = new DriverManagerDataSource(
                "jdbc:h2:mem:legacy_campus;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
        var config = Flyway.configure().dataSource(source).locations("classpath:db/migration", "classpath:db/h2");
        config.target("4").load().migrate();
        var db = new JdbcTemplate(source);
        db.update("""
                INSERT INTO users(email,password_hash,nickname,rejection_count,retry_after,alert_categories)
                VALUES('waiting@example.test','disabled','대기',3,'2026-12-15 10:15:00','2,7'),
                      ('blocked@example.test','disabled','정지',6,NULL,'')
                """);
        db.update("INSERT INTO revoked_sessions(token_id,expires_at) VALUES('legacy-session',2000000000)");
        var upgraded = Flyway.configure().dataSource(source).locations("classpath:db/migration", "classpath:db/h2").load();
        assertThat(upgraded.migrate().migrationsExecuted).isOne();
        assertThat(upgraded.migrate().migrationsExecuted).isZero();
        assertThat(db.queryForObject("SELECT claim_timeout_until FROM users WHERE claim_fail_count=3", LocalDateTime.class))
                .isEqualTo(LocalDateTime.parse("2026-12-15T01:15:00"));
        assertThat(db.queryForObject("SELECT claim_suspended FROM users WHERE claim_fail_count=6", Boolean.class)).isTrue();
        assertThat(db.queryForList("SELECT category_id FROM alert_subscriptions ORDER BY category_id",Long.class))
                .containsExactly(2L,7L);
        assertThat(db.queryForObject("SELECT token_id FROM revoked_sessions",String.class)).isEqualTo("legacy-session");
    }

    @Test
    void fileProfileRetainsAccountsPostsAndPhotosAcrossRestart() throws Exception {
        long itemId;
        long ownerId;
        try (var context = start()) {
            var owner = context.getBean(UserRepository.class).findByEmailAndDeletedAtIsNull("admin@example.test").orElseThrow();
            assertThat(owner.getRole()).isEqualTo(UserRole.ADMIN);
            ownerId = owner.getId();
            var bytes = new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB), "jpg", bytes);
            var file = new MockMultipartFile("images","test.jpg","image/jpeg",bytes.toByteArray());
            var draft = new ItemRegistration.Draft(7L,"테스트 카드","공개용 설명",
                    LocalDateTime.parse("2025-01-01T10:00:00"),"성결관",null,null,null,false);
            itemId = context.getBean(ItemRegistration.class).register(ownerId, ItemType.LOST, draft, List.of(file)).id();
        }
        try (var context = start()) {
            var owner = context.getBean(UserRepository.class).findByEmailAndDeletedAtIsNull("admin@example.test").orElseThrow();
            assertThat(owner.getId()).isEqualTo(ownerId);
            var item = context.getBean(ItemCatalog.class).detail(itemId);
            assertThat(item.title()).isEqualTo("테스트 카드");
            assertThat(context.getBean(PhotoStore.class).publicImage(itemId, item.publicImageId(), false)).isNotEmpty();
        }
    }
}
