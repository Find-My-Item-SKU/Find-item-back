package com.capstone.findmyitem.verification.client;

import com.capstone.findmyitem.verification.dto.VerificationRequestInfo;
import com.capstone.findmyitem.verification.dto.VerificationResultInfo;
import org.springframework.stereotype.Component;

/**
 * 유료 외부 AI API 연동 전까지 사용하는 안전한 모의(Mock) 구현체.
 * 실제 과금이나 외부 네트워크 전송을 수행하지 않으며, 모의 결과임을 modelName과 reasoning에 명시한다.
 */
@Component
public class MockVerificationClient implements VerificationClient {

    public static final String MOCK_MODEL_NAME = "MOCK_LOCAL_VERIFIER_NO_EXTERNAL_API";

    @Override
    public VerificationResultInfo verify(VerificationRequestInfo request) {
        return new VerificationResultInfo(
                "COMPLETED",
                "UNCERTAIN",
                "[모의 검증 모드] 외부 유료 AI API 미연동 상태입니다. 관리자가 비공개 사진과 신청자 설명을 직접 대조하여 심사해 주세요.",
                MOCK_MODEL_NAME
        );
    }
}
