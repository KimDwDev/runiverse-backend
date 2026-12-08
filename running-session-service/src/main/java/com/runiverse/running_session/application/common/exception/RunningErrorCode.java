package com.runiverse.running_session.application.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

// 코드 · 문구는 메인과 같다 — 앱은 어느 서버가 답했는지 모른다(api-spec 5-D)
@Getter
@RequiredArgsConstructor
public enum RunningErrorCode implements ErrorCode {
    NOT_ROOM_PLAYER("NOT_ROOM_PLAYER", "이 방의 참가자가 아닙니다."),
    INVALID_ROOM_STATE("INVALID_ROOM_STATE", "지금은 시작할 수 없는 방입니다."),
    // 방 확정이 아직 닿지 않은 방(D-98) · 저장소 장애 — 클라는 잠시 뒤 RUNNING_START를 다시 보낸다
    RUNNING_SESSION_UNAVAILABLE("RUNNING_SESSION_UNAVAILABLE", "일시적인 오류로 러닝을 시작하지 못했습니다.");

    private final String code;
    private final String message;
}
