package com.runiverse.running_session.unit_test.running.presentation;

import com.runiverse.running_session.presentation.running.websocket.WebSocketRunningConnection;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("러닝 WebSocket 연결 단위 테스트")
class WebSocketRunningConnectionTest {

    private static final Instant REGISTERED_AT = Instant.parse("2026-12-08T10:00:00Z");

    @Mock
    private WebSocketSession session;

    @Test
    @DisplayName("id는 소켓 id이고 등록 시각을 그대로 돌려준다")
    void exposesIdAndRegisteredAt() {
        // given
        given(session.getId()).willReturn("session-1");
        WebSocketRunningConnection connection = new WebSocketRunningConnection(session, REGISTERED_AT);

        // when & then
        assertThat(connection.id()).isEqualTo("session-1");
        assertThat(connection.registeredAt()).isEqualTo(REGISTERED_AT);
    }

    @Test
    @DisplayName("밀려나면 4001로 닫는다 — 앱은 이 코드면 다시 붙지 않는다")
    void closesWith4001() throws Exception {
        // when
        new WebSocketRunningConnection(session, REGISTERED_AT).closeSuperseded();

        // then
        ArgumentCaptor<CloseStatus> status = ArgumentCaptor.forClass(CloseStatus.class);
        verify(session).close(status.capture());
        assertThat(status.getValue().getCode()).isEqualTo(4001);
    }

    @Test
    @DisplayName("닫기가 소켓 오류로 실패해도 던지지 않는다 — 갈아타기 처리가 멈추면 안 된다")
    void swallowsCloseFailure() throws Exception {
        // given
        given(session.getId()).willReturn("session-1");
        willThrow(new IOException("broken pipe")).given(session).close(any(CloseStatus.class));

        // when & then
        assertThatCode(() -> new WebSocketRunningConnection(session, REGISTERED_AT).closeSuperseded())
                .doesNotThrowAnyException();
    }
}
