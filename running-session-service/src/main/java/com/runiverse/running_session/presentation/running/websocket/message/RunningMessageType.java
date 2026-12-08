package com.runiverse.running_session.presentation.running.websocket.message;

import com.runiverse.running_session.presentation.common.websocket.WebSocketEnvelope;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

// api-spec 5의 메시지 타입 — 끝내기는 세션 엔진에 그 기능이 들어올 때 더한다.
// 그 전에 오면 모르는 타입과 같이 UNSUPPORTED_MESSAGE_TYPE이다
public enum RunningMessageType {
    // C -> S
    HEALTH_CHECK,
    // 확정 뒤 대기 입장 — 세션에만 있다(D-119). 옛 엔진은 UNSUPPORTED_MESSAGE_TYPE으로 답한다
    RUNNING_WAIT,
    RUNNING_START,
    RUNNING_LOCATION_UPDATE,
    RUNNING_PAUSE,
    RUNNING_RESUME,

    // S -> C
    HEALTH_CHECKED,
    RUNNING_WAITING,
    RUNNING_STARTED,
    RUNNING_PROGRESS_UPDATED,
    RUNNING_COMBO_UPDATED,
    // 끝난 참가자의 늦은 좌표에 다시 보낸다 — 앱이 로컬 트랙을 지운다. 끝내기 ack는 끝내기 단계에서 같은 값을 쓴다
    RUNNING_FINISHED,
    ERROR;

    // 모르는 타입은 예외가 아니라 빈 값이다 — 연결을 끊지 않고 ERROR로 돌려주기 위해서다
    public static Optional<RunningMessageType> from(String raw) {
        return Arrays.stream(values())
                .filter(messageType -> messageType.name().equals(raw))
                .findFirst();
    }

    public WebSocketEnvelope message() {
        return new WebSocketEnvelope(name(), Map.of());
    }

    public WebSocketEnvelope message(Object data) {
        return new WebSocketEnvelope(name(), data);
    }
}
