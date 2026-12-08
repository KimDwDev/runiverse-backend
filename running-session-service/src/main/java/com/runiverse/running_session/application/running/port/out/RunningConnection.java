package com.runiverse.running_session.application.running.port.out;

import java.time.Instant;

// 이 인스턴스에 붙은 러닝 연결 하나 — 보내기는 다음 단계(진행 · 콤보)에서 더한다
public interface RunningConnection {

    // 같은 사용자의 다른 연결과 구분하는 식별자
    String id();

    // RUNNING_START로 등록된 시각 — 다른 인스턴스의 갈아타기 통지가 늦게 와도
    // 그 뒤에 붙은 연결은 닫지 않게 견준다(D-118 3)
    Instant registeredAt();

    // 마지막 연결이 이긴다 — 밀려난 쪽을 닫는다. 앱은 이 종료 코드면 다시 붙지 않는다
    void closeSuperseded();
}
