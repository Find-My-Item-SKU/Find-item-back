package com.capstone.findmyitem.verification.client;

import com.capstone.findmyitem.verification.dto.VerificationRequestInfo;
import com.capstone.findmyitem.verification.dto.VerificationResultInfo;

/**
 * AI 소유자 검증 추상화 인터페이스 (D05)
 * 유료 외부 API는 아직 연동하지 않으며, 개발/테스트 시에는 MockVerificationClient가 동작한다.
 */
public interface VerificationClient {
    VerificationResultInfo verify(VerificationRequestInfo request);
}
