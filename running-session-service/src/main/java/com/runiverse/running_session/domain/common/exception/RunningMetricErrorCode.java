package com.runiverse.running_session.domain.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

// 메인 RunningMetricErrorCode에서 세션이 쓰는 코드만 옮긴다 — 코드 · 메시지는 메인과 같다
@Getter
@RequiredArgsConstructor
public enum RunningMetricErrorCode implements ErrorCode {
    DISTANCE_OUT_OF_RANGE("DISTANCE_OUT_OF_RANGE", "거리는 1m 이상 500km 이하여야 합니다.");
    private final String code;
    private final String message;
}
