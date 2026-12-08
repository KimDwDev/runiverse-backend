package com.runiverse.running_session.unit_test.running.presentation;

import com.runiverse.running_session.application.running.command.session.RegisterRunningSessionCommand;
import com.runiverse.running_session.application.running.command.session.RemoveRunningSessionCommand;
import com.runiverse.running_session.application.running.command.start.StartRunningCommand;
import com.runiverse.running_session.application.running.command.start.StartRunningResult;
import com.runiverse.running_session.application.running.command.status.ChangeLiveRunningStatusCommand;
import com.runiverse.running_session.application.running.exception.NotRoomPlayerException;
import com.runiverse.running_session.application.running.exception.RunningSessionUnavailableException;
import com.runiverse.running_session.application.running.port.in.ChangeLiveRunningStatusUsecase;
import com.runiverse.running_session.application.running.port.in.GetRunningSnapshotUsecase;
import com.runiverse.running_session.application.running.port.in.GetRunningWaitingUsecase;
import com.runiverse.running_session.application.running.port.in.RegisterRunningSessionUsecase;
import com.runiverse.running_session.application.running.port.in.RemoveRunningSessionUsecase;
import com.runiverse.running_session.application.running.port.in.StartRunningUsecase;
import com.runiverse.running_session.application.running.port.out.LiveRunningStatus;
import com.runiverse.running_session.application.running.query.snapshot.GetRunningSnapshotQuery;
import com.runiverse.running_session.application.running.query.snapshot.GetRunningSnapshotResult;
import com.runiverse.running_session.application.running.query.waiting.GetRunningWaitingQuery;
import com.runiverse.running_session.application.running.query.waiting.GetRunningWaitingResult;
import com.runiverse.running_session.domain.common.vo.UserId;
import com.runiverse.running_session.presentation.common.security.JwtHandshakeInterceptor;
import com.runiverse.running_session.presentation.common.websocket.WebSocketEnvelope;
import com.runiverse.running_session.presentation.running.websocket.RunningWebSocketHandler;
import com.runiverse.running_session.presentation.running.websocket.RunningWebSocketProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.util.unit.DataSize;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
// 로그가 userId를 항상 읽지만 분기마다 호출 횟수가 달라 stubbing 검사는 끈다
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("러닝 WebSocket 핸들러 단위 테스트")
class RunningWebSocketHandlerTest {

    private static final UUID USER_ID = UUID.fromString("01a1e874-91e8-73b4-9680-d7f377cbd009");
    private static final long ROOM_ID = 125L;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Mock
    private WebSocketSession session;
    @Mock
    private StartRunningUsecase startRunningUsecase;
    @Mock
    private GetRunningSnapshotUsecase getRunningSnapshotUsecase;
    @Mock
    private GetRunningWaitingUsecase getRunningWaitingUsecase;
    @Mock
    private RegisterRunningSessionUsecase registerRunningSessionUsecase;
    @Mock
    private RemoveRunningSessionUsecase removeRunningSessionUsecase;
    @Mock
    private ChangeLiveRunningStatusUsecase changeLiveRunningStatusUsecase;

    private Map<String, Object> attributes;
    private RunningWebSocketHandler handler;

    @BeforeEach
    void setUp() {
        handler = new RunningWebSocketHandler(jsonMapper, startRunningUsecase, getRunningSnapshotUsecase,
                getRunningWaitingUsecase, registerRunningSessionUsecase, removeRunningSessionUsecase, changeLiveRunningStatusUsecase,
                new RunningWebSocketProperties(Duration.ofSeconds(10), DataSize.ofKilobytes(512)));
        // 실제 세션 속성은 ConcurrentHashMap이라 null을 거부한다 — 같은 맵으로 흉내 낸다
        attributes = new ConcurrentHashMap<>();
        attributes.put(JwtHandshakeInterceptor.USER_ID, new UserId(USER_ID));
        given(session.getId()).willReturn("session-1");
        given(session.getAttributes()).willReturn(attributes);
        given(session.isOpen()).willReturn(true);
    }

    @Test
    @DisplayName("HEALTH_CHECK를 보내면 HEALTH_CHECKED로 응답한다")
    void respondsHealthChecked() throws Exception {
        // when
        handler.handleMessage(session, new TextMessage("""
                {"event":"HEALTH_CHECK","data":{}}"""));

        // then
        WebSocketEnvelope sent = captureSent();
        assertThat(sent.event()).isEqualTo("HEALTH_CHECKED");
        assertThat((Map<?, ?>) sent.data()).isEmpty();
    }

    @Test
    @DisplayName("JSON이 깨져 봉투를 읽지 못하면 MALFORMED_MESSAGE다")
    void malformedMessage() throws Exception {
        // when
        handler.handleMessage(session, new TextMessage("this is not json"));

        // then
        assertThatError(captureSent(), "MALFORMED_MESSAGE", null);
    }

    @Test
    @DisplayName("event가 없거나 비었거나 본문이 null이면 MISSING_MESSAGE_TYPE이다")
    void missingMessageType() throws Exception {
        for (String payload : List.of("{\"data\":{}}", "{\"event\":\"  \",\"data\":{}}", "null")) {
            // given
            clearInvocations(session);

            // when
            handler.handleMessage(session, new TextMessage(payload));

            // then
            assertThatError(captureSent(), "MISSING_MESSAGE_TYPE", null);
        }
    }

    @Test
    @DisplayName("모르는 event와 아직 받지 않는 러닝 메시지는 UNSUPPORTED_MESSAGE_TYPE이고 받은 event를 돌려준다")
    void unsupportedMessageType() throws Exception {
        for (String event : List.of("NOPE", "RUNNING_LOCATION_UPDATE", "RUNNING_STARTED")) {
            // given
            clearInvocations(session);

            // when
            handler.handleMessage(session, new TextMessage("""
                    {"event":"%s","data":{}}""".formatted(event)));

            // then
            assertThatError(captureSent(), "UNSUPPORTED_MESSAGE_TYPE", event);
        }
    }

    @Test
    @DisplayName("RUNNING_START의 방 번호가 없거나 0 이하이거나 타입이 틀리면 INVALID_REQUEST이고 유스케이스를 부르지 않는다")
    void invalidStartRequest() throws Exception {
        for (String data : List.of("{}", "{\"runningRoomId\":0}", "{\"runningRoomId\":\"abc\"}", "null")) {
            // given
            clearInvocations(session);

            // when
            handler.handleMessage(session, runningStart(data));

            // then
            assertThatError(captureSent(), "INVALID_REQUEST", "RUNNING_START");
        }
        verifyNoInteractions(startRunningUsecase, getRunningSnapshotUsecase, registerRunningSessionUsecase);
    }

    @Test
    @DisplayName("시작하면 스냅샷을 RUNNING_STARTED로 돌려주고 방 번호를 연결에 새긴다")
    void startsAndAcks() throws Exception {
        // given
        given(startRunningUsecase.handle(new StartRunningCommand(USER_ID, ROOM_ID)))
                .willReturn(new StartRunningResult(ROOM_ID, 5000));
        given(getRunningSnapshotUsecase.handle(new GetRunningSnapshotQuery(USER_ID, ROOM_ID)))
                .willReturn(new GetRunningSnapshotResult(ROOM_ID, LocalDateTime.of(2026, 12, 8, 20, 0), 5000,
                        0L, 0,
                        List.of(new GetRunningSnapshotResult.Player(USER_ID, "완두콩", null, 0, null,
                                LiveRunningStatus.RUNNING)),
                        List.of()));

        // when
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));

        // then
        WebSocketEnvelope sent = captureSent();
        assertThat(sent.event()).isEqualTo("RUNNING_STARTED");
        Map<?, ?> data = (Map<?, ?>) sent.data();
        assertThat(((Number) data.get("runningRoomId")).longValue()).isEqualTo(ROOM_ID);
        assertThat(data.get("targetDistanceMeters")).isEqualTo(5000);
        assertThat(((Number) data.get("nextSequence")).longValue()).isZero();
        assertThat(data.get("comboPeers")).isEqualTo(List.of());
        Map<?, ?> player = (Map<?, ?>) ((List<?>) data.get("players")).getFirst();
        assertThat(player.get("userId")).isEqualTo(USER_ID.toString());
        assertThat(player.get("nickname")).isEqualTo("완두콩");
        assertThat(player.get("status")).isEqualTo("RUNNING");
        assertThat(attributes.get(RunningWebSocketHandler.RUNNING_ROOM_ID)).isEqualTo(ROOM_ID);
        ArgumentCaptor<RegisterRunningSessionCommand> registered =
                ArgumentCaptor.forClass(RegisterRunningSessionCommand.class);
        verify(registerRunningSessionUsecase).handle(registered.capture());
        assertThat(registered.getValue().userId()).isEqualTo(USER_ID);
        assertThat(registered.getValue().runningRoomId()).isEqualTo(ROOM_ID);
        assertThat(registered.getValue().connection().id()).isEqualTo("session-1");
    }

    @Test
    @DisplayName("같은 소켓이 RUNNING_START를 다시 보내면 같은 연결로 등록해 자기를 밀어내지 않는다")
    void resendRegistersSameConnection() throws Exception {
        // given
        givenStartSucceeds();

        // when
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));

        // then -> 등록 시각도 처음 것 그대로다
        ArgumentCaptor<RegisterRunningSessionCommand> registered =
                ArgumentCaptor.forClass(RegisterRunningSessionCommand.class);
        verify(registerRunningSessionUsecase, times(2)).handle(registered.capture());
        assertThat(registered.getAllValues().get(1).connection())
                .isSameAs(registered.getAllValues().get(0).connection());
    }

    @Test
    @DisplayName("소켓이 닫히면 등록한 그 연결 객체로 연결표에서 뺀다")
    void removesRegisteredConnectionOnClose() throws Exception {
        // given
        givenStartSucceeds();
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));
        ArgumentCaptor<RegisterRunningSessionCommand> registered =
                ArgumentCaptor.forClass(RegisterRunningSessionCommand.class);
        verify(registerRunningSessionUsecase).handle(registered.capture());

        // when
        handler.afterConnectionClosed(session, CloseStatus.NORMAL);

        // then -> 다른 객체면 연결표의 값 비교가 실패해 명부에 유령이 남는다
        ArgumentCaptor<RemoveRunningSessionCommand> removed =
                ArgumentCaptor.forClass(RemoveRunningSessionCommand.class);
        verify(removeRunningSessionUsecase).handle(removed.capture());
        assertThat(removed.getValue().userId()).isEqualTo(USER_ID);
        assertThat(removed.getValue().connection()).isSameAs(registered.getValue().connection());
        // 끊김을 알릴 방과 목표 거리를 함께 넘긴다
        assertThat(removed.getValue().runningRoomId()).isEqualTo(ROOM_ID);
        assertThat(removed.getValue().targetDistanceMeters()).isEqualTo(5000);
    }

    @Test
    @DisplayName("등록한 뒤 스냅샷 전에 본인을 RUNNING으로 바꾼다 — 다시 붙기면 상대 화면의 끊김도 풀린다")
    void changesToRunningBetweenRegisterAndSnapshot() throws Exception {
        // given
        givenStartSucceeds();

        // when
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));

        // then -> 등록 전이면 자기 통지를 놓치고, 스냅샷 뒤면 본인이 DISCONNECTED로 실린다
        InOrder order = inOrder(registerRunningSessionUsecase, changeLiveRunningStatusUsecase, getRunningSnapshotUsecase);
        order.verify(registerRunningSessionUsecase).handle(any());
        order.verify(changeLiveRunningStatusUsecase).handle(
                new ChangeLiveRunningStatusCommand(USER_ID, ROOM_ID, 5000, LiveRunningStatus.RUNNING));
        order.verify(getRunningSnapshotUsecase).handle(any());
    }

    @Test
    @DisplayName("목표 없는 솔로 방이면 목표 거리를 새기지 않고 끊길 때 null로 넘긴다")
    void soloRoomHasNoTarget() throws Exception {
        // given
        given(startRunningUsecase.handle(new StartRunningCommand(USER_ID, ROOM_ID)))
                .willReturn(new StartRunningResult(ROOM_ID, null));
        given(getRunningSnapshotUsecase.handle(new GetRunningSnapshotQuery(USER_ID, ROOM_ID)))
                .willReturn(new GetRunningSnapshotResult(ROOM_ID, LocalDateTime.of(2026, 12, 8, 20, 0), null,
                        0L, 0, List.of(), List.of()));
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));

        // when
        handler.afterConnectionClosed(session, CloseStatus.NORMAL);

        // then
        assertThat(attributes).doesNotContainKey(RunningWebSocketHandler.TARGET_DISTANCE_METERS);
        ArgumentCaptor<RemoveRunningSessionCommand> removed =
                ArgumentCaptor.forClass(RemoveRunningSessionCommand.class);
        verify(removeRunningSessionUsecase).handle(removed.capture());
        assertThat(removed.getValue().runningRoomId()).isEqualTo(ROOM_ID);
        assertThat(removed.getValue().targetDistanceMeters()).isNull();
    }

    @Test
    @DisplayName("RUNNING_START 전에 닫힌 소켓은 뺄 연결 없이 넘긴다")
    void closeBeforeStartHasNoConnection() {
        // when
        handler.afterConnectionClosed(session, CloseStatus.NORMAL);

        // then
        verify(removeRunningSessionUsecase).handle(new RemoveRunningSessionCommand(USER_ID, null, null, null));
    }

    @Test
    @DisplayName("시작이 거절되면 연결을 등록하지 않는다 — 다른 연결을 밀어내지 않는다")
    void rejectedStartDoesNotRegister() throws Exception {
        // given
        given(startRunningUsecase.handle(any())).willThrow(new NotRoomPlayerException());

        // when
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));

        // then
        verifyNoInteractions(registerRunningSessionUsecase);
        assertThat(attributes).doesNotContainKey("runningConnection");
    }

    @Test
    @DisplayName("등록에서 Redis가 닿지 않으면 RUNNING_SESSION_UNAVAILABLE이고 방을 새기지 않는다")
    void registerFailureIsUnavailable() throws Exception {
        // given
        givenStartSucceeds();
        willThrow(new RunningSessionUnavailableException()).given(registerRunningSessionUsecase).handle(any());

        // when
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));

        // then -> 앱이 다시 보내면 다시 등록한다
        assertThatError(captureSent(), "RUNNING_SESSION_UNAVAILABLE", "RUNNING_START");
        verify(getRunningSnapshotUsecase, never()).handle(any());
        verifyNoInteractions(changeLiveRunningStatusUsecase);
        assertThat(attributes).doesNotContainKey(RunningWebSocketHandler.RUNNING_ROOM_ID);
    }

    private void givenStartSucceeds() {
        given(startRunningUsecase.handle(new StartRunningCommand(USER_ID, ROOM_ID)))
                .willReturn(new StartRunningResult(ROOM_ID, 5000));
        given(getRunningSnapshotUsecase.handle(new GetRunningSnapshotQuery(USER_ID, ROOM_ID)))
                .willReturn(new GetRunningSnapshotResult(ROOM_ID, LocalDateTime.of(2026, 12, 8, 20, 0), 5000,
                        0L, 0, List.of(), List.of()));
    }

    @Test
    @DisplayName("세션이 모르는 방이면 RUNNING_SESSION_UNAVAILABLE을 그대로 내보내고 방을 새기지 않는다")
    void unknownRoom() throws Exception {
        // given
        given(startRunningUsecase.handle(any())).willThrow(new RunningSessionUnavailableException());

        // when
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));

        // then -> 앱은 잠시 뒤 다시 보낸다(D-98)
        assertThatError(captureSent(), "RUNNING_SESSION_UNAVAILABLE", "RUNNING_START");
        verify(getRunningSnapshotUsecase, never()).handle(any());
        assertThat(attributes).doesNotContainKey(RunningWebSocketHandler.RUNNING_ROOM_ID);
    }

    @Test
    @DisplayName("유스케이스가 거절한 코드는 api-spec 문자열 그대로 나간다")
    void businessErrorCode() throws Exception {
        // given
        given(startRunningUsecase.handle(any())).willThrow(new NotRoomPlayerException());

        // when
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));

        // then
        WebSocketEnvelope sent = captureSent();
        assertThatError(sent, "NOT_ROOM_PLAYER", "RUNNING_START");
        assertThat(((Map<?, ?>) sent.data()).get("message")).isEqualTo("이 방의 참가자가 아닙니다.");
    }

    @Test
    @DisplayName("계약에 없는 예외는 INTERNAL_SERVER_ERROR 고정 문구로 가린다")
    void masksUnexpectedError() throws Exception {
        // given
        given(startRunningUsecase.handle(any())).willThrow(new IllegalStateException("db password=secret"));

        // when
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));

        // then
        WebSocketEnvelope sent = captureSent();
        assertThatError(sent, "INTERNAL_SERVER_ERROR", "RUNNING_START");
        assertThat(((Map<?, ?>) sent.data()).get("message")).isEqualTo("서버 오류가 발생했습니다.");
    }

    @Test
    @DisplayName("대기 입장하면 참가자 목록을 RUNNING_WAITING으로 돌려주고 연결만 올린다 — 방 번호는 새기지 않는다")
    void waitsAndAcks() throws Exception {
        // given
        givenWaitSucceeds();

        // when
        handler.handleMessage(session, runningWait("{\"runningRoomId\":125}"));

        // then
        WebSocketEnvelope sent = captureSent();
        assertThat(sent.event()).isEqualTo("RUNNING_WAITING");
        Map<?, ?> data = (Map<?, ?>) sent.data();
        assertThat(((Number) data.get("runningRoomId")).longValue()).isEqualTo(ROOM_ID);
        assertThat(data.get("scheduledStartAt")).isEqualTo("2026-12-08T20:00:00");
        assertThat(data.get("targetDistanceMeters")).isEqualTo(5000);
        Map<?, ?> player = (Map<?, ?>) ((List<?>) data.get("players")).getFirst();
        assertThat(player.get("userId")).isEqualTo(USER_ID.toString());
        assertThat(player.get("nickname")).isEqualTo("완두콩");
        assertThat(player.get("profileImageUrl")).isEqualTo("https://signed.example/profiles/301.png");
        ArgumentCaptor<RegisterRunningSessionCommand> registered =
                ArgumentCaptor.forClass(RegisterRunningSessionCommand.class);
        verify(registerRunningSessionUsecase).handle(registered.capture());
        assertThat(registered.getValue().runningRoomId()).isEqualTo(ROOM_ID);
        assertThat(registered.getValue().connection().id()).isEqualTo("session-1");
        // 시작했다는 표시가 없어야 러닝 중 메시지가 RUNNING_NOT_STARTED로 걸린다(D-119 3)
        assertThat(attributes).doesNotContainKeys(
                RunningWebSocketHandler.RUNNING_ROOM_ID, RunningWebSocketHandler.TARGET_DISTANCE_METERS);
        // 상태는 바꾸지 않는다 — 화면 상태는 RUNNING_START부터 생긴다
        verifyNoInteractions(startRunningUsecase, changeLiveRunningStatusUsecase, getRunningSnapshotUsecase);
    }

    @Test
    @DisplayName("대기만 하다 닫힌 소켓은 연결만 빼고 알릴 방 없이 넘긴다 — 끊김을 퍼뜨리지 않는다")
    void closeAfterWaitRemovesWithoutRoom() throws Exception {
        // given
        givenWaitSucceeds();
        handler.handleMessage(session, runningWait("{\"runningRoomId\":125}"));
        ArgumentCaptor<RegisterRunningSessionCommand> registered =
                ArgumentCaptor.forClass(RegisterRunningSessionCommand.class);
        verify(registerRunningSessionUsecase).handle(registered.capture());

        // when
        handler.afterConnectionClosed(session, CloseStatus.NORMAL);

        // then
        verify(removeRunningSessionUsecase).handle(new RemoveRunningSessionCommand(
                USER_ID, registered.getValue().connection(), null, null));
    }

    @Test
    @DisplayName("대기한 소켓으로 RUNNING_START를 보내면 같은 연결로 다시 올려 자기를 밀어내지 않고, 그때 방 번호를 새긴다")
    void waitThenStartOnSameSocket() throws Exception {
        // given
        givenWaitSucceeds();
        givenStartSucceeds();

        // when
        handler.handleMessage(session, runningWait("{\"runningRoomId\":125}"));
        handler.handleMessage(session, runningStart("{\"runningRoomId\":125}"));

        // then
        ArgumentCaptor<RegisterRunningSessionCommand> registered =
                ArgumentCaptor.forClass(RegisterRunningSessionCommand.class);
        verify(registerRunningSessionUsecase, times(2)).handle(registered.capture());
        assertThat(registered.getAllValues().get(1).connection())
                .isSameAs(registered.getAllValues().get(0).connection());
        assertThat(attributes.get(RunningWebSocketHandler.RUNNING_ROOM_ID)).isEqualTo(ROOM_ID);
    }

    @Test
    @DisplayName("대기 입장이 거절되면 연결을 올리지 않고 그 코드를 RUNNING_WAIT 출처로 돌려준다")
    void rejectedWaitDoesNotRegister() throws Exception {
        // given
        given(getRunningWaitingUsecase.handle(any())).willThrow(new NotRoomPlayerException());

        // when
        handler.handleMessage(session, runningWait("{\"runningRoomId\":125}"));

        // then
        assertThatError(captureSent(), "NOT_ROOM_PLAYER", "RUNNING_WAIT");
        verifyNoInteractions(registerRunningSessionUsecase);
        assertThat(attributes).doesNotContainKey("runningConnection");
    }

    @Test
    @DisplayName("대기 입장 등록에서 Redis가 닿지 않으면 RUNNING_SESSION_UNAVAILABLE이다 — 앱이 다시 보낸다")
    void waitRegisterFailureIsUnavailable() throws Exception {
        // given
        givenWaitSucceeds();
        willThrow(new RunningSessionUnavailableException()).given(registerRunningSessionUsecase).handle(any());

        // when
        handler.handleMessage(session, runningWait("{\"runningRoomId\":125}"));

        // then
        assertThatError(captureSent(), "RUNNING_SESSION_UNAVAILABLE", "RUNNING_WAIT");
    }

    @Test
    @DisplayName("방 번호가 없거나 0 이하인 대기 입장은 INVALID_REQUEST다")
    void invalidWaitRequest() throws Exception {
        // when
        handler.handleMessage(session, runningWait("{\"runningRoomId\":0}"));

        // then
        assertThatError(captureSent(), "INVALID_REQUEST", "RUNNING_WAIT");
        verifyNoInteractions(getRunningWaitingUsecase, registerRunningSessionUsecase);
    }

    @Test
    @DisplayName("S→C 전용인 RUNNING_WAITING을 클라가 보내면 UNSUPPORTED_MESSAGE_TYPE이다")
    void clientCannotSendWaiting() throws Exception {
        // when
        handler.handleMessage(session, new TextMessage("""
                {"event":"RUNNING_WAITING","data":{}}"""));

        // then
        assertThatError(captureSent(), "UNSUPPORTED_MESSAGE_TYPE", "RUNNING_WAITING");
    }

    private void givenWaitSucceeds() {
        given(getRunningWaitingUsecase.handle(new GetRunningWaitingQuery(USER_ID, ROOM_ID)))
                .willReturn(new GetRunningWaitingResult(ROOM_ID, LocalDateTime.of(2026, 12, 8, 20, 0), 5000,
                        List.of(new GetRunningWaitingResult.Player(USER_ID, "완두콩",
                                "https://signed.example/profiles/301.png"))));
    }

    private static TextMessage runningWait(String data) {
        return new TextMessage("""
                {"event":"RUNNING_WAIT","data":%s}""".formatted(data));
    }

    private static TextMessage runningStart(String data) {
        return new TextMessage("""
                {"event":"RUNNING_START","data":%s}""".formatted(data));
    }

    private WebSocketEnvelope captureSent() throws Exception {
        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session).sendMessage(captor.capture());
        return jsonMapper.readValue(captor.getValue().getPayload(), WebSocketEnvelope.class);
    }

    private void assertThatError(WebSocketEnvelope sent, String code, String sourceType) {
        assertThat(sent.event()).isEqualTo("ERROR");
        Map<?, ?> data = (Map<?, ?>) sent.data();
        assertThat(data.get("code")).isEqualTo(code);
        assertThat(data.get("sourceType")).isEqualTo(sourceType);
    }
}
