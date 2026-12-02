package com.runiverse.running_session.domain.running.room.vo;

import com.runiverse.running_session.domain.running.room.exception.InvalidPlayerCountException;

// 방 인원 — 메인과 같은 범위다. 확정 뒤에는 늘지 않고 이탈로만 준다(줄이는 행동은 M3에서 더한다)
public record PlayerCount(int current, int max) {

    // 현재 서비스 최대 정원
    public static final int MAX_PLAYER = 4;

    public PlayerCount {
        if (max < 1 || current < 0 || current > max || max > MAX_PLAYER) {
            throw new InvalidPlayerCountException();
        }
    }
}
