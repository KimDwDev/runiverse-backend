package com.runiverse.running_session.infrastructure.redis.running;

// 세션 방 채널(RunningChannel)이 나르는 종류 — 메인과 같다
public enum RunningRoomMessageType {
    SUPERSEDE,
    PROGRESS,
    COMBO
}
