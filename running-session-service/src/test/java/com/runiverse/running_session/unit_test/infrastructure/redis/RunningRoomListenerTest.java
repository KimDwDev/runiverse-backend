package com.runiverse.running_session.unit_test.infrastructure.redis;

import ch.qos.logback.classic.Level;
import com.runiverse.running_session.application.running.command.session.CloseSupersededSessionCommand;
import com.runiverse.running_session.application.running.port.in.CloseSupersededSessionUsecase;
import com.runiverse.running_session.infrastructure.redis.running.RunningRoomListener;
import com.runiverse.running_session.infrastructure.redis.running.RunningRoomMessage;
import com.runiverse.running_session.infrastructure.redis.running.RunningRoomMessageType;
import com.runiverse.running_session.infrastructure.redis.running.RunningRoomTask;
import com.runiverse.running_session.infrastructure.redis.running.RunningSupersedeMessage;
import com.runiverse.running_session.support.LogCapture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.connection.DefaultMessage;
import org.springframework.data.redis.connection.Message;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

// 발행 어댑터가 만드는 것과 똑같은 봉투를 실제로 직렬화해 되먹인다
@ExtendWith(MockitoExtension.class)
@DisplayName("러닝 방 채널 리스너 단위 테스트")
class RunningRoomListenerTest {

    private static final Long ROOM_ID = 42L;
    private static final UUID USER = UUID.fromString("01a1e874-91e8-73b4-9680-d7f377cbd009");
    private static final Instant REGISTERED_AT = Instant.parse("2026-12-08T10:00:00.123Z");
    private static final String CHANNEL = "running-session:room:" + ROOM_ID;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Mock
    private CloseSupersededSessionUsecase closeSupersededSessionUsecase;

    private final RecordingLane control = new RecordingLane(true);
    private RunningRoomListener listener;

    @BeforeEach
    void setUp() {
        listener = new RunningRoomListener(jsonMapper, closeSupersededSessionUsecase, control);
    }

    @Test
    @DisplayName("갈아타기 통지는 이긴 연결 id와 등록 시각(밀리초까지)이 그대로 되살아나 작은 줄에서 처리된다")
    void supersedeRoundTripsOnControlLane() {
        // when
        listener.onMessage(published(new RunningSupersedeMessage(USER, "winner", REGISTERED_AT)), null);

        // then -> 등록 시각이 잘리면 같은 초에 다시 붙은 연결의 앞뒤를 잘못 가른다
        verify(closeSupersededSessionUsecase)
                .handle(new CloseSupersededSessionCommand(USER, "winner", REGISTERED_AT));
        assertThat(control.events()).containsExactly("supersede");
        assertThat(control.tasks).allSatisfy(task -> assertThat(task.roomId()).isEqualTo(ROOM_ID));
    }

    @Test
    @DisplayName("깨진 메시지 한 건은 삼키고 어느 줄에도 넣지 않는다")
    void swallowsBrokenMessage() {
        // when & then
        assertThatCode(() -> listener.onMessage(broken(), null)).doesNotThrowAnyException();
        assertThat(control.tasks).isEmpty();
        verifyNoInteractions(closeSupersededSessionUsecase);
    }

    @Test
    @DisplayName("깨진 메시지는 보낸 쪽도 우리 서버라 채널과 원인 예외를 담아 ERROR로 남긴다")
    void logsBrokenMessageAsError() {
        LogCapture log = LogCapture.of(RunningRoomListener.class);
        try {
            // when
            listener.onMessage(broken(), null);

            // then
            assertThat(log.messages(Level.ERROR))
                    .containsExactly("[러닝] 방 채널 메시지 파싱 실패: 메시지 형식 불일치 - channel=" + CHANNEL);
            assertThat(log.events(Level.ERROR).getFirst().getThrowableProxy()).isNotNull();
        } finally {
            log.stop();
        }
    }

    @Test
    @DisplayName("모르는 종류의 메시지(다른 버전 서버)는 ERROR로 남기고 넘긴다")
    void logsUnknownTypeAsError() {
        LogCapture log = LogCapture.of(RunningRoomListener.class);
        Message unknown = new DefaultMessage(CHANNEL.getBytes(StandardCharsets.UTF_8),
                "{\"type\":\"PROGRESS\",\"data\":{}}".getBytes(StandardCharsets.UTF_8));
        try {
            // when & then
            assertThatCode(() -> listener.onMessage(unknown, null)).doesNotThrowAnyException();
            assertThat(log.messages(Level.ERROR)).hasSize(1);
            verifyNoInteractions(closeSupersededSessionUsecase);
        } finally {
            log.stop();
        }
    }

    @Test
    @DisplayName("처리 중 예외는 풀 스레드로 던지지 않고 방 · 종류와 함께 ERROR로 남긴다")
    void logsFailureInsideTask() {
        // given
        LogCapture log = LogCapture.of(RunningRoomTask.class);
        doThrow(new IllegalStateException("boom")).when(closeSupersededSessionUsecase)
                .handle(new CloseSupersededSessionCommand(USER, "winner", REGISTERED_AT));
        try {
            // when & then
            assertThatCode(() -> listener.onMessage(
                    published(new RunningSupersedeMessage(USER, "winner", REGISTERED_AT)), null))
                    .doesNotThrowAnyException();
            assertThat(log.messages(Level.ERROR)).containsExactly(
                    "[러닝] 방 채널 메시지 처리 실패: 처리하지 못한 예외 - roomId=" + ROOM_ID + ", event=supersede");
            assertThat(log.events(Level.ERROR).getFirst().getThrowableProxy()).isNotNull();
        } finally {
            log.stop();
        }
    }

    // 발행 어댑터가 채널에 실어 보내는 것과 같은 형태의 메시지
    private Message published(RunningSupersedeMessage payload) {
        String body = jsonMapper.writeValueAsString(new RunningRoomMessage(RunningRoomMessageType.SUPERSEDE, payload));
        return new DefaultMessage(CHANNEL.getBytes(StandardCharsets.UTF_8), body.getBytes(StandardCharsets.UTF_8));
    }

    private static Message broken() {
        return new DefaultMessage(CHANNEL.getBytes(StandardCharsets.UTF_8),
                "{ 이건 JSON이 아니다".getBytes(StandardCharsets.UTF_8));
    }

    // 실행기 대신 넣은 일을 기록한다
    private static final class RecordingLane implements Executor {

        private final boolean runs;
        private final List<RunningRoomTask> tasks = new ArrayList<>();

        private RecordingLane(boolean runs) {
            this.runs = runs;
        }

        @Override
        public void execute(Runnable command) {
            RunningRoomTask task = (RunningRoomTask) command;
            tasks.add(task);
            if (runs) {
                task.run();
            }
        }

        private List<String> events() {
            return tasks.stream().map(RunningRoomTask::event).toList();
        }
    }
}
