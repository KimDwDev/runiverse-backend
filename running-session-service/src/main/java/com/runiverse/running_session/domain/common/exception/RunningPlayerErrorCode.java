package com.runiverse.running_session.domain.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

// 메인 RunningPlayerErrorCode에서 세션이 쓰는 코드만 옮긴다 — 코드 · 메시지는 메인과 같다
@Getter
@RequiredArgsConstructor
public enum RunningPlayerErrorCode implements ErrorCode {
    INVALID_PLAYER_STATUS_TRANSITION("INVALID_PLAYER_STATUS_TRANSITION", "허용되지 않는 참가자 상태 변경입니다.");
    private final String code;
    private final String message;
}
