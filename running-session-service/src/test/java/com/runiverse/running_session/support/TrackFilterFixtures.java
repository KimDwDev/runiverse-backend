package com.runiverse.running_session.support;

import com.runiverse.running_session.application.running.common.TrackFilterProperties;

public final class TrackFilterFixtures {

    // 운영 시작값과 같다(메인과 같은 값) — 정확도 50m, 최대 속도 12m/s, 정지 5~8m·10초,
    // 관측 안 된 칸 10초·500m·1.5m/s·×1.3·300초·출발 직후 7m/s
    public static final TrackFilterProperties DEFAULT_PROPERTIES = new TrackFilterProperties(
            50.0, 12.0, 5.0, 8.0, 10, 10, 500.0, 1.5, 1.3, 300, 7.0);

    private TrackFilterFixtures() {
    }
}
