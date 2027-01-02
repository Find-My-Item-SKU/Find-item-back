package com.capstone.findmyitem.common.error;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
    EMAIL_TAKEN(HttpStatus.CONFLICT, "이미 등록된 이메일입니다."),
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요하거나 인증 정보가 유효하지 않습니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "해당 작업에 대한 접근 권한이 없습니다."),
    USER_NOT_AVAILABLE(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없거나 이용할 수 없는 계정입니다."),
    ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, "물품을 찾을 수 없거나 삭제되었습니다."),
    ITEM_NOT_RETURNABLE(HttpStatus.CONFLICT, "현재 반환 신청을 진행할 수 없는 물품 상태입니다."),
    STORAGE_LOCATION_UNAVAILABLE(HttpStatus.BAD_REQUEST, "선택할 수 없거나 비활성화된 보관 장소입니다."),
    STORAGE_NOT_CONFIRMED(HttpStatus.CONFLICT, "관리자의 실물 입고 확인이 아직 완료되지 않았습니다."),
    RETURN_REQUEST_NOT_FOUND(HttpStatus.NOT_FOUND, "반환 신청 정보를 찾을 수 없거나 조회 권한이 없습니다."),
    RETURN_STATE_CONFLICT(HttpStatus.CONFLICT, "현재 신청 상태에서는 요청한 처리를 수행할 수 없거나 이미 승인된 건이 존재합니다."),
    CLAIM_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "누적 제재로 반환 신청이 제한됐어요. 신청 제한 안내를 확인해 주세요."),
    IMAGE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "사진 한 장은 10MB 이하, 한 요청은 30MB 이하만 가능해요."),
    SELF_CLAIM_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "본인이 등록한 습득물에는 반환 신청을 할 수 없습니다."),
    AI_REQUEST_FAILED(HttpStatus.BAD_GATEWAY, "AI 비교 분석 요청에 실패했습니다. 관리자 수동 심사로 진행됩니다."),
    IMAGE_ACCESS_DENIED(HttpStatus.FORBIDDEN, "비공개 사진에 접근할 권한이 없습니다."),
    FEATURE_NOT_IMPLEMENTED(HttpStatus.NOT_IMPLEMENTED, "담당 팀원이 아직 구현 중인 기능(스텁)입니다."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 내부 오류가 발생했습니다.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    ErrorCode(HttpStatus httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}
