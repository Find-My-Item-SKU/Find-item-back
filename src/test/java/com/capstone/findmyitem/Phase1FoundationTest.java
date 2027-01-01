package com.capstone.findmyitem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.capstone.findmyitem.auth.service.AuthorizationService;
import com.capstone.findmyitem.common.domain.ReturnRequestStatus;
import com.capstone.findmyitem.common.domain.UserRole;
import com.capstone.findmyitem.common.error.BusinessException;
import com.capstone.findmyitem.common.error.ErrorCode;
import com.capstone.findmyitem.image.service.ImageService;
import com.capstone.findmyitem.item.service.ItemQueryService;
import com.capstone.findmyitem.item.service.ItemStatusService;
import com.capstone.findmyitem.location.service.LocationService;
import com.capstone.findmyitem.notification.service.NotificationService;
import com.capstone.findmyitem.storage.service.StorageReadService;
import com.capstone.findmyitem.storage.service.StorageRegistrationService;
import com.capstone.findmyitem.storage.service.StorageReturnService;
import com.capstone.findmyitem.user.domain.User;
import com.capstone.findmyitem.user.repository.UserRepository;
import com.capstone.findmyitem.user.service.UserReadService;
import com.capstone.findmyitem.verification.client.MockVerificationClient;
import com.capstone.findmyitem.verification.client.VerificationClient;
import com.capstone.findmyitem.verification.dto.VerificationRequestInfo;
import com.capstone.findmyitem.verification.dto.VerificationResultInfo;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase1FoundationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserReadService userReadService;

    @Autowired
    private AuthorizationService authorizationService;

    @Autowired
    private StorageRegistrationService storageRegistrationService;

    @Autowired
    private StorageReadService storageReadService;

    @Autowired
    private StorageReturnService storageReturnService;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private ItemQueryService itemQueryService;

    @Autowired
    private ItemStatusService itemStatusService;

    @Autowired
    private ImageService imageService;

    @Autowired
    private LocationService locationService;

    @Autowired
    private VerificationClient verificationClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("1. Health Check API는 비회원도 호출 가능하며 DB 연결 상태와 MOCK AI 모드를 반환한다")
    void healthCheckReturnsUpAndDbStatus() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.databaseConnected").value(true))
                .andExpect(jsonPath("$.data.aiVerificationProvider").value("MOCK"))
                .andExpect(jsonPath("$.meta.timestamp").exists());
    }

    @Test
    @DisplayName("2. 요청 데이터 검증(@Valid) 실패 시 400 INVALID_INPUT 공통 에러 포맷을 반환한다")
    void validationFailureReturnsStandardErrorResponse() throws Exception {
        mockMvc.perform(post("/api/health/echo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.error.message").value("message는 필수 입력값입니다."));
    }

    @Test
    @DisplayName("3. 비회원이 보호된 경로(/api/me) 호출 시 401 UNAUTHORIZED 에러 포맷을 반환한다")
    void unauthenticatedAccessToProtectedRouteReturns401() throws Exception {
        mockMvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    @WithMockUser(roles = "USER")
    @DisplayName("4. 일반 회원(USER)이 관리자 경로(/api/admin/**) 호출 시 403 FORBIDDEN 에러 포맷을 반환한다")
    void regularUserAccessToAdminRouteReturns403() throws Exception {
        mockMvc.perform(get("/api/admin/storage-records"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("5. 관리자(ADMIN)가 아직 미구현된 스텁 API 호출 시 501 FEATURE_NOT_IMPLEMENTED를 반환한다")
    void adminAccessToStubRouteReturns501() throws Exception {
        mockMvc.perform(get("/api/admin/storage-records"))
                .andExpect(status().isNotImplemented())
                .andExpect(jsonPath("$.error.code").value("FEATURE_NOT_IMPLEMENTED"));
    }

    @Test
    @DisplayName("6. C1~C17 연결 계약 빈들이 순환 참조 없이 주입되고 미구현 스텁임을 명확히 알린다")
    void contractBeansAreWiredWithoutCircularDependency() {
        assertThat(userReadService).isNotNull();
        assertThat(authorizationService).isNotNull();
        assertThat(storageRegistrationService).isNotNull();
        assertThat(storageReadService).isNotNull();
        assertThat(storageReturnService).isNotNull();
        assertThat(notificationService).isNotNull();
        assertThat(itemQueryService).isNotNull();
        assertThat(itemStatusService).isNotNull();
        assertThat(imageService).isNotNull();
        assertThat(locationService).isNotNull();

        assertThatThrownBy(() -> itemQueryService.getFoundItemForClaim(1L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FEATURE_NOT_IMPLEMENTED);
    }

    @Test
    @DisplayName("7. VerificationClient는 유료 API 호출 없이 안전한 MockVerificationClient로 동작한다")
    void verificationClientUsesSafeMockImplementation() {
        VerificationResultInfo result = verificationClient.verify(
                new VerificationRequestInfo(100L, 10L, "검은색 이어폰", "안쪽 노란 스티커", List.of("private/1.jpg"))
        );

        assertThat(result.analysisStatus()).isEqualTo("COMPLETED");
        assertThat(result.result()).isEqualTo("UNCERTAIN");
        assertThat(result.modelName()).isEqualTo(MockVerificationClient.MOCK_MODEL_NAME);
    }

    @Test
    @DisplayName("8. T1 User 엔티티 저장/조회 및 D06 재신청 교체 허용 상태 규칙이 정상 동작한다")
    void userRepositoryAndReapplyStatusPolicyWork() {
        User saved = userRepository.save(new User("leader@univ.ac.kr", "hashed_pw", "팀장민서", UserRole.ADMIN));
        assertThat(saved.getId()).isNotNull();
        assertThat(saved.isActive()).isTrue();

        assertThat(ReturnRequestStatus.SUBMITTED.canBeReplacedOnReapply()).isTrue();
        assertThat(ReturnRequestStatus.REJECTED.canBeReplacedOnReapply()).isFalse();
        assertThat(ReturnRequestStatus.REJECTED.canStartReapplication()).isTrue();
        assertThat(ReturnRequestStatus.SUPERSEDED.canStartReapplication()).isFalse();
        assertThat(ReturnRequestStatus.APPROVED.canStartReapplication()).isFalse();
        assertThat(ReturnRequestStatus.COMPLETED.canStartReapplication()).isFalse();
        assertThat(ReturnRequestStatus.APPROVED.canBeReplacedOnReapply()).isFalse();
        assertThat(ReturnRequestStatus.COMPLETED.canBeReplacedOnReapply()).isFalse();
    }

    @Test
    @DisplayName("9. Flyway V1(14개 테이블) 및 V2(기본 카테고리 6개, 시연 보관장소 3개) 마이그레이션이 정상 적용된다")
    void flywayMigrationsAreAppliedCorrectly() {
        Integer categoryCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM item_categories", Integer.class);
        Integer locationCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM storage_locations", Integer.class);

        assertThat(categoryCount).isEqualTo(6);
        assertThat(locationCount).isEqualTo(3);
    }

    @Test
    @DisplayName("10. 비회원이 /api/me/items 호출 시 /api/items/* 공개 규칙과 섞이지 않고 401로 차단된다")
    void unauthenticatedAccessToMeItemsIsBlocked() throws Exception {
        mockMvc.perform(get("/api/me/items"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }
}
