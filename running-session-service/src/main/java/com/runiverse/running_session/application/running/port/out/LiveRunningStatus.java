package com.runiverse.running_session.application.running.port.out;

// 러닝 화면에 그리는 참가자 상태 — 메인과 같은 4값이다(RUNNING_STARTED · RUNNING_PROGRESS_UPDATED의 status).
// 세션 Redis에 두고 바꾸는 규칙은 3단계(연결표 · 화면 상태)에서 더한다
public enum LiveRunningStatus {
    RUNNING,
    PAUSED,
    DISCONNECTED,
    FINISHED
}
