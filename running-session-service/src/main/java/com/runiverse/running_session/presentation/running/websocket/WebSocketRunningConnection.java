package com.runiverse.running_session.presentation.running.websocket;

import com.runiverse.running_session.application.running.port.out.RunningConnection;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.Instant;

// 연결 하나에 하나만 만들어 소켓 속성에 둔다 — 연결표의 값 비교(remove)가 같은 객체를 보게 한다.
// session은 전송을 한 줄로 세우는 래퍼다(RunningWebSocketHandler.outbound)
@Slf4j
public final class WebSocketRunningConnection implements RunningConnection {

    // 이 코드를 받은 앱은 다시 붙지 않는다(메인과 같다)
    static final CloseStatus SUPERSEDED = new CloseStatus(4001, "다른 연결이 이어받았습니다.");

    private final WebSocketSession session;
    private final Instant registeredAt;

    public WebSocketRunningConnection(WebSocketSession session, Instant registeredAt) {
        this.session = session;
        this.registeredAt = registeredAt;
    }

    @Override
    public String id() {
        return session.getId();
    }

    @Override
    public Instant registeredAt() {
        return registeredAt;
    }

    @Override
    public void closeSuperseded() {
        try {
            session.close(SUPERSEDED);
        } catch (IOException e) {
            log.warn("[러닝] 밀려난 연결 종료 실패: 소켓 오류 - sessionId={}", session.getId(), e);
        }
    }
}
