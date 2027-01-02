package com.capstone.findmyitem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.capstone.findmyitem.common.domain.UserRole;
import com.capstone.findmyitem.common.security.TokenService;
import com.capstone.findmyitem.user.domain.User;
import com.capstone.findmyitem.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties="spring.datasource.url=jdbc:h2:mem:campus_workflow;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc(printOnlyOnFailure=false,print=org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint.NONE)
@ActiveProfiles("test")
class CampusWorkflowTest {
    @TempDir static Path uploads;
    @DynamicPropertySource
    static void uploads(DynamicPropertyRegistry registry) {
        registry.add("app.storage.upload-base-dir", () -> uploads.toString());
        // Explicit opt-in only. Never use a developer's normal DB_HOST, DB_NAME or DB_PASSWORD.
        var port = System.getenv("FMI_TEST_MYSQL_PORT");
        if (port == null || port.isBlank()) return;
        var secret = System.getenv("FMI_TEST_MYSQL_PASSWORD");
        if (secret == null || secret.isBlank()) throw new IllegalStateException("Missing disposable MySQL password");
        var schema = System.getenv().getOrDefault("FMI_TEST_MYSQL_SCHEMA", "fmi_test");
        if (!schema.matches("fmi_(test|smoke)(_[a-z0-9]+)?")) throw new IllegalArgumentException("Not a test schema");
        String url = "jdbc:mysql://127.0.0.1:" + Integer.parseInt(port) + "/" + schema +
                "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul&characterEncoding=UTF-8";
        var source = new org.springframework.jdbc.datasource.DriverManagerDataSource(url, "fmi_temp", secret);
        if (new JdbcTemplate(source).queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()", Integer.class) != 0)
            throw new IllegalStateException("The disposable test schema must be empty");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        registry.add("spring.datasource.username", () -> "fmi_temp");
        registry.add("spring.datasource.password", () -> secret);
        registry.add("spring.flyway.locations", () -> "classpath:db/migration,classpath:db/mysql");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired TokenService tokens;
    @Autowired JdbcTemplate db;

    private static final String FOUND = """
            {"title":"검은 가방","categoryId":3,"description":"카페 창가","placeDescription":"학술정보관",
             "latitude":37.3805193,"longitude":126.9267189,"occurredAt":"2025-04-10T15:15:00","storageLocationId":1}
            """;
    private static final String CLAIM = """
            {"ownershipDescription":"안쪽 이름표","lostAt":"2025-04-09T00:00:00","lostPlace":"카페"}
            """;
    private static final String CHECK = "{\"confirmed\":true}";
    private String owner, admin, student, other;

    private String account(UserRole role) {
        var user = users.saveAndFlush(new User(UUID.randomUUID() + "@example.org", "unusable", "신청자", role));
        return "Bearer " + tokens.issue(user.getId());
    }

    @BeforeEach void people() {
        owner = account(UserRole.USER);
        student = account(UserRole.USER);
        other = account(UserRole.USER);
        admin = account(UserRole.ADMIN);
    }

    private JsonNode call(String user, MockHttpServletRequestBuilder req, int code) throws Exception {
        if (user != null) req.header("Authorization",user);
        var response = mvc.perform(req).andExpect(status().is(code)).andReturn().getResponse();
        var value = json.readTree(response.getContentAsByteArray());
        return value.path(code == 200 ? "data" : "error");
    }

    private JsonNode read(String user, String path) throws Exception {
        return call(user, get("/api" + path), 200);
    }

    private JsonNode send(String user, String path, String body) throws Exception {
        return call(user, post("/api" + path).contentType("application/json").content(body), 200);
    }

    private MockHttpServletRequestBuilder upload(String path, String data, boolean corrupt) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(640,480,BufferedImage.TYPE_INT_RGB), "png", bytes);
        var file = new MockMultipartFile("images", "../path.png", "image/png", bytes.toByteArray());
        var request = multipart("/api" + path).file(new MockMultipartFile("data", "", "application/json",
                data.getBytes(StandardCharsets.UTF_8))).file(file);
        if (corrupt) request.file(new MockMultipartFile("images", "bad.jpg", "image/jpeg", new byte[]{1,2,3}));
        else if (path.endsWith("/found")) request.file(file);
        return request;
    }

    private JsonNode pending(long id) throws Exception {
        for (var p : read(admin,"/admin/storage-records"))
            if (p.at("/item/id").asLong() == id) return p;
        throw new AssertionError("Missing pending storage");
    }

    private long stored() throws Exception {
        long id = send(owner,"/items/found",FOUND).get("id").asLong();
        long record = pending(id).get("storageRecordId").asLong();
        send(admin,"/admin/storage-records/" + record + "/confirm","{}");
        return id;
    }

    @Test void privatePhotosApprovalEvidenceAndHandover() throws Exception {
        var item = call(owner, upload("/items/found", FOUND, false), 200);
        long id = item.get("id").asLong();
        String path = "/items/" + id;
        String submit = path + "/return-requests";
        call(null, get("/api"+path), 404);
        call(student,post("/api"+submit).contentType("application/json").content(CLAIM),409);
        var pending = pending(id);
        long photo = pending.at("/privateImageIds/0").asLong();
        long hidden = pending.at("/privateImageIds/1").asLong();
        call(null,get("/api"+path+"/images/"+photo),403);
        call(student,get("/api/admin"+path+"/images/"+photo),403);
        mvc.perform(get("/api/admin"+path+"/images/"+hidden).header("Authorization",admin))
                .andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"));
        var confirm = "/admin/storage-records/"+pending.get("storageRecordId")+"/confirm";
        send(admin,confirm,"{\"publicImageId\":"+photo+",\"privatePickupNote\":\"안내데스크 2번\"}");
        call(admin,post("/api"+confirm).contentType("application/json").content("{}"),409);
        var detail = read(null,path);
        assertThat(detail.has("storageLocationId")).isFalse();
        assertThat(detail.has("userId")).isFalse();
        assertThat(detail.get("publicImageId").asLong()).isEqualTo(photo);
        mvc.perform(get("/api"+path+"/images/"+photo)).andExpect(status().isOk());
        var small = mvc.perform(get("/api"+path+"/images/"+photo+"?thumbnail=true"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var decoded = ImageIO.read(new java.io.ByteArrayInputStream(small));
        assertThat(decoded.getWidth()).isEqualTo(320);
        assertThat(decoded.getHeight()).isEqualTo(240);
        call(null,get("/api"+path+"/images/"+hidden+"?thumbnail=true"),403);
        call(null,get("/api"+path+"/images/"+hidden),403);
        assertThat(call(owner,post("/api"+submit).contentType("application/json").content(CLAIM),400)
                .get("code").asText()).isEqualTo("SELF_CLAIM_NOT_ALLOWED");
        var req = call(student,upload(submit,CLAIM,false),200);
        String claim = "/return-requests/"+req.get("id");
        var ticket = read(student,claim);
        assertThat(ticket.has("privateImageIds")).isFalse();
        assertThat(ticket.has("storageLocationId")).isFalse();
        String evidence = "/api"+claim+"/images/"+ticket.at("/evidenceIds/0");
        call(other,get(evidence),403);
        mvc.perform(get(evidence).header("Authorization",student)).andExpect(status().isOk());
        mvc.perform(get(evidence).header("Authorization",admin)).andExpect(status().isOk());
        call(other,get("/api"+claim),404);
        call(student,get("/api"+claim+"/pickup"),404);
        send(admin,"/admin"+claim+"/request-info","{\"note\":\"색상도 알려주세요\"}");
        call(other,post("/api"+claim+"/evidence").contentType("application/json").content(CLAIM),404);
        call(student,post("/api"+claim+"/evidence").contentType("application/json").content(CLAIM),400);
        send(student,claim+"/evidence",CLAIM.replace("이름표","파란 이름표"));
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM return_request_images WHERE return_request_id=? AND NULLIF(TRIM(image_path),'') IS NULL
                """,Integer.class,req.path("id").asLong())).isZero();
        assertThat(db.queryForObject("""
                SELECT note FROM return_request_history WHERE return_request_id=? AND event_type='EVIDENCE_REVISED'
                """,String.class,req.path("id").asLong())).isEqualTo("안쪽 이름표");
        assertThat(read(admin,"/admin"+claim).at("/privateImageIds/0").asLong()).isEqualTo(hidden);
        send(admin,"/admin"+claim+"/approve",CHECK);
        call(student,post("/api"+submit).contentType("application/json").content(CLAIM),409);
        call(other,get("/api"+claim+"/pickup"),404);
        assertThat(read(student,claim+"/pickup").get("privatePickupNote").asText()).isEqualTo("안내데스크 2번");
        var board = read(student,"/me/board");
        assertThat(board.has("admin")).isFalse();
        assertThat(board.at("/requests/0/storageLocationId").asLong()).isEqualTo(1);
        assertThat(board.at("/notifications/0/type").asText()).isEqualTo("APPROVED");
        call(admin,post("/api/admin"+claim+"/complete").contentType("application/json").content("{}"),400);
        long recipient = read(student, "/me").path("userId").asLong();
        assertThat(read(admin, "/admin"+claim).path("requesterId").asLong()).isEqualTo(recipient);
        postError(admin, "/admin"+claim+"/complete", CHECK, 400);
        postError(admin, "/admin"+claim+"/complete", handover(read(other,"/me").path("userId").asLong()), 409);
        assertThat(read(student,claim).path("status").asText()).isEqualTo("APPROVED");
        send(admin,"/admin"+claim+"/complete", handover(recipient));
        postError(admin, "/admin"+claim+"/complete", handover(recipient), 409);
        assertThat(db.queryForObject("SELECT released_by FROM item_storage WHERE item_id=?",Long.class,id))
                .isEqualTo(read(admin, "/me").path("userId").asLong());
        assertThat(db.queryForObject("SELECT evidence_version FROM return_requests WHERE id=?",
                Integer.class,req.get("id").asLong())).isEqualTo(2);
        call(student,get("/api"+claim+"/pickup"),404);
        call(null,get("/api"+path),404);
        assertThat(read(student,claim).path("status").asText()).isEqualTo("COMPLETED");
        assertThat(read(owner,"/me/items").at("/0/status").asText()).isEqualTo("RETURNED");
    }

    @Test void invalidPhotosRollbackAndUnselectableSites() throws Exception {
        long before;
        try (var list = Files.walk(uploads)) { before = list.filter(Files::isRegularFile).count(); }
        call(owner,upload("/items/found",FOUND,true),400);
        try (var list = Files.walk(uploads)) { assertThat(list.filter(Files::isRegularFile).count()).isEqualTo(before); }
        call(owner,post("/api/items/found").contentType("application/json")
                .content(FOUND.replace("LocationId\":1","LocationId\":3")),400);
        assertThat(read(owner,"/me/items").size()).isZero();
    }

    @Test void concurrentApprovalsOnlyAllowOneWinner() throws Exception {
        String submit = "/items/"+stored()+"/return-requests";
        long a = send(student,submit,CLAIM).get("id").asLong();
        long b = send(other,submit,CLAIM).get("id").asLong();
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> approveAt(gate,a));
            var second = pool.submit(() -> approveAt(gate,b));
            assertThat(new Integer[]{first.get(15,TimeUnit.SECONDS), second.get(15,TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(200,409);
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM return_requests WHERE id IN (?,?) AND status='APPROVED'",
                Integer.class, a, b)).isEqualTo(1);
        assertThat(read(student,"/me/board").at("/limits/rejected").asInt()).isZero();
        assertThat(read(other,"/me/board").at("/limits/rejected").asInt()).isZero();
    }

    private int approveAt(CyclicBarrier gate, long id) throws Exception {
        gate.await(5,TimeUnit.SECONDS);
        return mvc.perform(post("/api/admin/return-requests/{id}/approve",id).header("Authorization",admin)
                .contentType("application/json").content(CHECK)).andReturn().getResponse().getStatus();
    }

    @Test void preferencesNearbySearchAndOwnerActions() throws Exception {
        String prefs = """
                {"categories":[],"radius":100,"center":"성결관","latitude":37.3798555,"longitude":126.9287862}
                """;
        call(student,patch("/api/me/alerts").contentType("application/json").content(prefs),200);
        var loss = send(student,"/items/lost",FOUND.replace("\"storageLocationId\":1","\"watchFound\":true"));
        var lossPath = "/api/items/" + loss.get("id");
        var id = stored();
        var n = read(student,"/notifications").get(0);
        assertThat(n.get("itemId").asLong()).isEqualTo(id);
        assertThat(n.get("content").asText()).contains("검은 가방").contains("0m");
        String link = "/api/notifications/"+n.get("id")+"/read";
        call(other,patch(link),200);
        assertThat(read(student,"/notifications").at("/0/read").asBoolean()).isFalse();
        call(student,patch(link+"?through=true"),200);
        assertThat(read(student,"/notifications").at("/0/read").asBoolean()).isTrue();
        var map = read(null,"/map/items?itemType=FOUND&categoryId=3&latitude=37.3805193&longitude=126.9267189&radiusMeters=100&sort=DISTANCE");
        assertThat(map.size()).isPositive();
        assertThat(map.toString()).doesNotContain("storageLocationId","privateImage","requester");
        assertThat(read(null,"/map/items?latitude=35&longitude=126&radiusMeters=100").size()).isZero();
        assertThat(read(null,"/items?q=가방").size()).isPositive();
        call(null,get("/api/map/items?radiusMeters=100"),400);
        call(other,delete(lossPath),404);
        call(student,patch(lossPath).contentType("application/json").content("{\"title\":\"서류 가방\",\"watchFound\":false}"),200);
        assertThat(call(null,get(lossPath),200).get("title").asText()).isEqualTo("서류 가방");
        call(student,patch(lossPath).contentType("application/json").content("{\"resolved\":true}"),200);
        call(null,get(lossPath),404);
        call(owner,delete("/api/items/"+id),409);
        long pending = send(owner,"/items/found",FOUND).get("id").asLong();
        call(owner,delete("/api/items/"+pending),200);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM item_storage WHERE item_id=?",Integer.class,pending)).isZero();
    }

    @Test void inquiryRepliesStayScoped() throws Exception {
        var id = send(student, "/inquiries", "{\"title\":\"확인\",\"content\":\"문의입니다\"}");
        var reply = "/inquiries/" + id + "/replies";
        var body = "{\"content\":\"확인했습니다\"}";
        assertThat(read(other,"/inquiries").size()).isZero();
        call(student,post("/api"+reply).contentType("application/json").content(body),403);
        assertThat(read(admin,"/me/board").at("/admin/inquiries/0/content").asText()).isEqualTo("문의입니다");
        send(admin,reply,body);
        assertThat(read(student,"/me/board").at("/inquiries/0/reply").asText()).isEqualTo("확인했습니다");
        assertThat(read(student,"/notifications").at("/0/inquiryId").asLong()).isEqualTo(id.asLong());
    }

    private void postError(String user, String path, String body, int status) throws Exception {
        call(user,post("/api"+path).contentType("application/json").content(body),status);
    }

    private String reapply(long prior) {
        return CLAIM.replace("{", "{\"previousRequestId\":"+prior+",");
    }

    private String handover(long member) {
        return "{\"confirmed\":true,\"recipientId\":"+member+"}";
    }

    private String rejection(String type, boolean counted) {
        return "{\"note\":\"특징 확인\",\"rejectionType\":\""+type+"\",\"countsTowardLimit\":"+counted+"}";
    }

    @Test void reapplicationPreservesPreviousEvidenceAndUsesLatestAttemptOnly() throws Exception {
        String path = "/items/"+stored()+"/return-requests";
        var old = call(student,upload(path,CLAIM,false),200).get("id").asLong();
        String key = db.queryForObject("SELECT image_path FROM return_request_images WHERE return_request_id=?", String.class,old);
        assertThat(uploads.resolve(key)).isRegularFile();
        postError(student,path,CLAIM,409);
        postError(other,path,reapply(old),409);
        call(student,upload(path,reapply(old),true),400);
        assertThat(read(student,"/return-requests/"+old).path("status").asText()).isEqualTo("ADMIN_REVIEW");
        var id = send(student,path,reapply(old)).get("id").asLong();
        postError(student,path,reapply(old),409);
        assertThat(uploads.resolve(key)).isRegularFile();
        var prior = read(student,"/return-requests/"+old);
        assertThat(prior.path("status").asText()).isEqualTo("SUPERSEDED");
        assertThat(prior.path("evidenceIds").size()).isOne();
        var review = "/admin/return-requests/"+id+"/reject";
        postError(admin,review,"{\"note\":\"증빙 부족\"}",400);
        postError(admin,review,rejection("INSUFFICIENT_EVIDENCE",true),400);
        postError(admin,review,rejection("FALSE_CLAIM",false),400);
        send(admin,review,rejection("INSUFFICIENT_EVIDENCE",false));
        var after = send(student,path,reapply(id)).get("id").asLong();
        var rejected = read(student,"/return-requests/"+id);
        assertThat(rejected.path("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("countsTowardLimit").asBoolean()).isFalse();
        var board = read(student,"/me/board");
        assertThat(board.path("requests").size()).isOne();
        assertThat(board.at("/requests/0/id").asLong()).isEqualTo(after);
        assertThat(board.at("/requests/0/previousRequestId").asLong()).isEqualTo(id);
        assertThat(board.at("/limits/rejected").asInt()).isZero();
        assertThat(read(student,"/me/return-requests").size()).isEqualTo(3);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM notifications WHERE return_request_id=? AND notification_type='REQUEST_REJECTED'",
                Integer.class,id)).isOne();
    }

    @Test void onlyCountedRejectionsLimitClaimsAndAdminReleaseIsAudited() throws Exception {
        String path = "/items/"+stored()+"/return-requests";
        long userId = read(student,"/me").get("userId").asLong();
        long id = send(student,path,CLAIM).get("id").asLong();
        for (int n=1;n<=6;n++) {
            if (n>1) id = send(student,path,reapply(id)).get("id").asLong();
            send(admin,"/admin/return-requests/"+id+"/reject",rejection("INFORMATION_MISMATCH",true));
            if (n==3 || n==6) {
                postError(student,path,reapply(id),429);
                if (n==3) {
                    var retry = read(student,"/me/board").at("/limits/retryAfter").asText();
                    assertThat(java.time.Instant.parse(retry)).isBetween(
                            java.time.Instant.now().plusSeconds(550), java.time.Instant.now().plusSeconds(605));
                    db.update("UPDATE users SET claim_timeout_until=? WHERE id=?",
                            java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).minusMinutes(1),userId);
                }
            }
        }
        assertThat(read(student,"/me/board").at("/limits/blocked").asBoolean()).isTrue();
        String unlock = "/admin/users/"+userId+"/unlock";
        String reason = "{\"reason\":\"  증빙 확인  \"}";
        postError(other,unlock,reason,403);
        postError(admin,unlock,"{}",400);
        postError(admin,unlock,"{\"reason\":\"  \"}",400);
        postError(admin,"/admin/users/"+read(admin,"/me").get("userId")+"/unlock",reason,403);
        send(admin,unlock,reason);
        postError(admin,unlock,reason,409);
        assertThat(read(student,"/me/board").at("/limits/rejected").asInt()).isZero();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM claim_release_history WHERE user_id=? AND admin_id=? AND previous_count=6
                AND previous_suspended=1 AND reason='증빙 확인'
                """, Integer.class, userId, read(admin,"/me").get("userId").asLong())).isOne();
        send(student,path,reapply(id));
    }

    @Test void activeTimeoutCanAlsoBeReleasedAndExpiredTimeoutCannot() throws Exception {
        long user = read(student,"/me").get("userId").asLong();
        String unlock = "/admin/users/"+user+"/unlock";
        String reason = "{\"reason\":\"검토 완료\"}";
        var now = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC);
        db.update("UPDATE users SET claim_fail_count=3,claim_timeout_until=? WHERE id=?",now.minusMinutes(1),user);
        postError(admin,unlock,reason,409);
        db.update("UPDATE users SET claim_timeout_until=? WHERE id=?",now.plusMinutes(10),user);
        assertThat(read(admin,"/me/board").at("/admin/blocked").toString()).contains("\"userId\":"+user);
        send(admin,unlock,reason);
        assertThat(db.queryForObject("SELECT previous_count FROM claim_release_history WHERE user_id=? AND previous_timeout IS NOT NULL",
                Integer.class,user)).isEqualTo(3);
    }

    @Test void reservationFreezesOtherClaimsAndHandoverEndsThemWithoutPenalty() throws Exception {
        long item = stored();
        long lost = send(student,"/items/lost",FOUND.replace(",\"storageLocationId\":1","")).get("id").asLong();
        var path = "/items/"+item+"/return-requests";
        var linked = CLAIM.replace("{","{\"lostItemId\":"+lost+",");
        postError(other,path,linked,409);
        long winner = send(student,path,linked).get("id").asLong();
        long competitor = send(other,path,CLAIM).get("id").asLong();
        var review = "/admin/return-requests/"+winner;
        var waiting = "/return-requests/"+competitor;
        send(admin,"/admin"+waiting+"/request-info","{\"note\":\"각인 위치\"}");
        send(admin,review+"/approve",CHECK);
        assertThat(read(null,"/items/"+item).path("status").asText()).isEqualTo("RETURN_IN_PROGRESS");
        assertThat(read(other,waiting).path("status").asText()).isEqualTo("ADDITIONAL_INFO");
        assertThat(read(other,waiting).has("storageLocationId")).isFalse();
        for (var row : read(admin,"/admin/return-requests")) assertThat(row.path("id").asLong()).isNotEqualTo(competitor);
        postError(other,waiting+"/evidence",CLAIM.replace("카페","교실"),409);
        postError(other,path,reapply(competitor),409);
        postError(account(UserRole.USER),path,CLAIM,409);
        call(student,delete("/api/items/"+lost),409);
        call(student,patch("/api/items/"+lost).contentType("application/json").content("{\"resolved\":true}"),409);
        long recipient = read(student,"/me").get("userId").asLong();
        var barrier = new CyclicBarrier(2);
        Callable<Integer> deliver = () -> {
            barrier.await(5,TimeUnit.SECONDS);
            return mvc.perform(post("/api"+review+"/complete").header("Authorization",admin)
                    .contentType("application/json").content(handover(recipient))).andReturn().getResponse().getStatus();
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(deliver);
            var b = pool.submit(deliver);
            assertThat(new Integer[]{a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(200,409);
        }
        assertThat(read(other,waiting).path("status").asText()).isEqualTo("SUPERSEDED");
        assertThat(read(other,"/me/board").at("/limits/rejected").asInt()).isZero();
        assertThat(read(other,"/notifications").at("/0/type").asText()).isEqualTo("REQUEST_SUPERSEDED");
        assertThat(db.queryForObject("SELECT status FROM items WHERE id=?",String.class,lost)).isEqualTo("RESOLVED");
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM return_request_history WHERE return_request_id=?
                AND previous_status='ADDITIONAL_INFO' AND event_type='OTHER_CLAIM_COMPLETED'
                """,Integer.class,competitor)).isOne();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM notifications WHERE return_request_id=? AND notification_type='RETURN_COMPLETED'
                """,Integer.class,winner)).isOne();
    }

    @Test void handoverRollsBackIfTheLinkedLossCannotBeResolved() throws Exception {
        long item = stored();
        long loss = send(student,"/items/lost",FOUND.replace(",\"storageLocationId\":1","")).path("id").asLong();
        var path = "/items/"+item+"/return-requests";
        long id = send(student,path,CLAIM.replace("{","{\"lostItemId\":"+loss+",")).path("id").asLong();
        long otherId = send(other,path,CLAIM).path("id").asLong();
        var review = "/admin/return-requests/"+id;
        send(admin,review+"/approve",CHECK);
        // Reproduce a stale record imported outside the API, after approval but before delivery.
        db.update("UPDATE items SET status='RESOLVED' WHERE id=?",loss);
        var body = handover(read(student,"/me").path("userId").asLong());
        postError(admin,review+"/complete",body,409);
        assertThat(db.queryForObject("SELECT status FROM items WHERE id=?",String.class,item)).isEqualTo("RETURN_IN_PROGRESS");
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM item_storage WHERE stored_item_id=? AND released_at IS NULL AND released_by IS NULL
                """,Integer.class,item)).isOne();
        assertThat(read(student,"/return-requests/"+id).path("status").asText()).isEqualTo("APPROVED");
        assertThat(read(other,"/return-requests/"+otherId).path("status").asText()).isEqualTo("ADMIN_REVIEW");
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM notifications WHERE item_id=? AND notification_type IN ('RETURN_COMPLETED','REQUEST_SUPERSEDED')
                """,Integer.class,item)).isZero();
        db.update("UPDATE items SET status='SEARCHING' WHERE id=?",loss);
        send(admin,review+"/complete",body);
    }

    @Test void onlyOneSuccessorWinsConcurrentResubmission() throws Exception {
        var path = "/items/"+stored()+"/return-requests";
        var previous = send(student,path,CLAIM).get("id").asLong();
        var barrier = new CyclicBarrier(2);
        Callable<Integer> replace = () -> {
            barrier.await(5,TimeUnit.SECONDS);
            return mvc.perform(post("/api"+path).header("Authorization",student)
                    .contentType("application/json").content(reapply(previous))).andReturn().getResponse().getStatus();
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(replace);
            var b = pool.submit(replace);
            assertThat(new Integer[]{a.get(15,TimeUnit.SECONDS),b.get(15,TimeUnit.SECONDS)})
                    .containsExactlyInAnyOrder(200,409);
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM return_requests WHERE previous_request_id=?",
                Integer.class,previous)).isOne();
    }

    @Test void itemsWithNoDateAndPreviouslySavedSubscriptionsRemainUsable() throws Exception {
        long user = read(student,"/me").get("userId").asLong();
        var prefs = """
                {"categories":[3],"radius":300,"center":"학술정보관","latitude":37.3805193,"longitude":126.9267189}
                """;
        for (int n=0;n<2;n++) call(student,patch("/api/me/alerts").contentType("application/json").content(prefs),200);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM alert_subscriptions WHERE user_id=? AND is_active=1",
                Integer.class,user)).isOne();
        var id = stored();
        assertThat(read(student,"/notifications").at("/0/type").asText()).isEqualTo("NEARBY_CATEGORY_MATCH");
        db.update("UPDATE items SET occurred_at=NULL,description=NULL,place_description=NULL WHERE id=?",id);
        assertThat(read(null,"/items/"+id).has("occurredAt")).isFalse();
        send(student,"/items/"+id+"/return-requests",CLAIM);
        call(student,patch("/api/me/alerts").contentType("application/json")
                .content(prefs.replace("[3]","[]").replace("300","1000")),200);
        assertThat(read(student,"/me/board").at("/preferences/categories").isEmpty()).isTrue();
        assertThat(read(student,"/me/board").at("/preferences/radius").asInt()).isEqualTo(1000);
    }

    @Test void onlyAdminsChangeSitesAndPendingItemsKeepTheirDestination() throws Exception {
        String site = """
                {"name":"테스트 1층 안내대","address":"테스트 1층","publicAreaLabel":"학생회관 인근",
                 "latitude":37.3795187,"longitude":126.9294785,"openingHours":"평일 10:00~16:00","available":true}
                """;
        String path="/admin/storage-locations";
        call(student,post("/api"+path).contentType("application/json").content(site),403);
        long siteId=send(admin,path,site).asLong();
        String body=FOUND.replace("\"storageLocationId\":1","\"storageLocationId\":"+siteId);
        long id=send(owner,"/items/found",body).get("id").asLong();
        String disable="{\"openingHours\":\"방학 중\",\"available\":false}";
        call(admin,patch("/api"+path+"/"+siteId).contentType("application/json").content(disable),400);
        call(owner,delete("/api/items/"+id),200);
        call(admin,patch("/api"+path+"/"+siteId).contentType("application/json").content(disable),200);
        call(owner,post("/api/items/found").contentType("application/json").content(body),400);
        assertThat(read(student,"/storage-locations/"+siteId).get("available").asBoolean()).isFalse();
    }

    @Test void privacyReportIsPrivateAndHidingPhotoRetainsThePost() throws Exception {
        var data=FOUND.replace(",\"storageLocationId\":1","");
        long id=call(owner,upload("/items/lost",data,false),200).get("id").asLong();
        String item="/items/"+id;
        var photo=read(null,item).get("publicImageId");
        var body="{\"reasonType\":\"PRIVACY\",\"details\":\"개인정보 노출\"}";
        call(owner,post("/api"+item+"/reports").contentType("application/json").content(body),400);
        var report=send(student,item+"/reports",body);
        call(student,post("/api"+item+"/reports").contentType("application/json").content(body),400);
        call(student,get("/api/admin/reports"),403);
        assertThat(read(admin,"/me/board").at("/admin/reports/0/itemId").asLong()).isEqualTo(id);
        send(admin,"/admin/reports/"+report+"/review","{\"action\":\"HIDE_PHOTO\"}");
        assertThat(read(null,item).has("publicImageId")).isFalse();
        call(null,get("/api"+item+"/images/"+photo+"?thumbnail=true"),403);
        assertThat(read(student,"/notifications").at("/0/type").asText()).isEqualTo("REPORT_RESULT");
    }
}
