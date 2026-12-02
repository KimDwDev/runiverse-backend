package com.runiverse.running_session.unit_test.running.presentation;

import com.runiverse.running_session.application.running.command.confirmroom.ConfirmRunningRoomCommand;
import com.runiverse.running_session.application.running.port.in.ConfirmRunningRoomUsecase;
import com.runiverse.running_session.domain.running.room.exception.UnsupportedRunningRoomTypeException;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomType;
import com.runiverse.running_session.presentation.running.kafka.InvalidRoomConfirmedMessageException;
import com.runiverse.running_session.presentation.running.kafka.RoomConfirmedListener;
import com.runiverse.running_session.presentation.running.kafka.RoomConfirmedMessageMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.TimeZone;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@DisplayName("방 확정 이벤트 리스너 단위 테스트")
class RoomConfirmedListenerTest {

    private static final String TOPIC = "test.running-room.confirmed";
    private static final String EVENT_ID = "01a1ee0f-4fee-7741-a7b1-7eeb86bb369f";
    private static final UUID USER_A = UUID.fromString("01a0f2d4-6180-7000-8000-446655440015");

    private static final String MATCH = """
            {
              "schema_version": 1,
              "event_type": "ROOM_CONFIRMED",
              "running_room_id": 125,
              "room_type": "MATCH",
              "start_at": "2026-12-05T19:00:00+09:00",
              "matching_closed_at": "2026-12-05T18:50:00+09:00",
              "force_finish_at": "2026-12-06T01:00:00+09:00",
              "target_distance": 5000,
              "max_player_count": 4,
              "cooldowns": { "leave_seconds": 1200, "early_finish_seconds": 600 },
              "players": [
                {
                  "user_id": "01a0f2d4-6180-7000-8000-446655440015",
                  "running_player_id": 301,
                  "weight_kg": 68.5,
                  "profile": { "nickname": "완두콩", "profile_image_key": "profiles/a.jpg" },
                  "added_later": "모르는 필드는 무시한다"
                }
              ]
            }
            """;

    private static final String SOLO = """
            {
              "schema_version": 1,
              "event_type": "ROOM_CONFIRMED",
              "running_room_id": 126,
              "room_type": "SOLO",
              "start_at": "2026-12-05T19:00:00+09:00",
              "matching_closed_at": null,
              "force_finish_at": null,
              "target_distance": null,
              "max_player_count": 1,
              "cooldowns": { "leave_seconds": 1200, "early_finish_seconds": 600 },
              "players": [
                {
                  "user_id": "01a0f2d4-6180-7000-8000-446655440015",
                  "running_player_id": 302,
                  "weight_kg": 68.5,
                  "profile": { "nickname": "완두콩", "profile_image_key": null }
                }
              ]
            }
            """;

    @Mock
    private ConfirmRunningRoomUsecase usecase;

    private RoomConfirmedListener listener;
    private TimeZone originalZone;

    @BeforeEach
    void setUp() {
        listener = new RoomConfirmedListener(new RoomConfirmedMessageMapper(JsonMapper.builder().build()), usecase);
        originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
    }

    @AfterEach
    void tearDown() {
        TimeZone.setDefault(originalZone);
    }

    @Test
    @DisplayName("매칭 방 확정을 Command로 옮겨 usecase를 부른다 — 헤더 id · 토픽 · 본문 원문을 함께 넘긴다")
    void handlesMatchRoom() {
        // when
        listener.onMessage(record("125", MATCH, EVENT_ID));

        // then
        ConfirmRunningRoomCommand command = captured();
        assertThat(command.topic()).isEqualTo(TOPIC);
        assertThat(command.eventId()).isEqualTo(EVENT_ID);
        assertThat(command.payload()).isEqualTo(MATCH);
        assertThat(command.runningRoomId()).isEqualTo(125L);
        assertThat(command.roomType()).isEqualTo(RunningRoomType.MATCH);
        assertThat(command.startAt()).isEqualTo(LocalDateTime.of(2026, 12, 5, 19, 0));
        assertThat(command.matchingClosedAt()).isEqualTo(LocalDateTime.of(2026, 12, 5, 18, 50));
        assertThat(command.forceFinishAt()).isEqualTo(LocalDateTime.of(2026, 12, 6, 1, 0));
        assertThat(command.targetDistance()).isEqualTo(5000);
        assertThat(command.maxPlayerCount()).isEqualTo(4);
        assertThat(command.leaveCooldownSeconds()).isEqualTo(1200);
        assertThat(command.earlyFinishCooldownSeconds()).isEqualTo(600);
        assertThat(command.players()).containsExactly(new ConfirmRunningRoomCommand.Player(
                USER_A, 301L, new BigDecimal("68.5"), "완두콩", "profiles/a.jpg"));
    }

    @Test
    @DisplayName("솔로 방은 마감 · 강제 종료 · 목표가 null인 채로 넘긴다")
    void handlesSoloRoom() {
        // when
        listener.onMessage(record("126", SOLO, EVENT_ID));

        // then
        ConfirmRunningRoomCommand command = captured();
        assertThat(command.roomType()).isEqualTo(RunningRoomType.SOLO);
        assertThat(command.matchingClosedAt()).isNull();
        assertThat(command.forceFinishAt()).isNull();
        assertThat(command.targetDistance()).isNull();
        assertThat(command.players().getFirst().profileImageKey()).isNull();
    }

    @Test
    @DisplayName("+09:00 시각을 같은 순간의 앱 시간대 값으로 바꾼다")
    void convertsToAppTimeZone() {
        // given
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));

        // when
        listener.onMessage(record("125", MATCH, EVENT_ID));

        // then
        assertThat(captured().startAt()).isEqualTo(LocalDateTime.of(2026, 12, 5, 10, 0));
    }

    @Test
    @DisplayName("헤더 id가 없으면 예외로 올려 보관되게 한다 — 건너뛰지 않는다")
    void rejectsMissingEventId() {
        assertThatThrownBy(() -> listener.onMessage(record("125", MATCH, null)))
                .isInstanceOf(InvalidRoomConfirmedMessageException.class);
        verifyNoInteractions(usecase);
    }

    @Test
    @DisplayName("본문의 방 번호와 Kafka key가 다르면 예외로 올린다")
    void rejectsKeyMismatch() {
        assertThatThrownBy(() -> listener.onMessage(record("999", MATCH, EVENT_ID)))
                .isInstanceOf(InvalidRoomConfirmedMessageException.class);
        verifyNoInteractions(usecase);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not-json",
            "null",
            "{\"schema_version\":2,\"event_type\":\"ROOM_CONFIRMED\",\"running_room_id\":125}",
            "{\"schema_version\":1,\"event_type\":\"USER_CHANGED\",\"running_room_id\":125}",
            "{\"schema_version\":1,\"event_type\":\"ROOM_CONFIRMED\",\"running_room_id\":125,\"room_type\":\"MATCH\"}"
    })
    @DisplayName("본문 형식 · 모르는 버전 · 다른 이벤트 · 필수 값 없음은 예외로 올린다")
    void rejectsContractViolations(String body) {
        assertThatThrownBy(() -> listener.onMessage(record("125", body, EVENT_ID)))
                .isInstanceOf(InvalidRoomConfirmedMessageException.class);
        verifyNoInteractions(usecase);
    }

    @Test
    @DisplayName("참가자 필수 값(몸무게)이 없으면 예외로 올린다")
    void rejectsMissingPlayerValue() {
        String body = MATCH.replace("\"weight_kg\": 68.5,", "");

        assertThatThrownBy(() -> listener.onMessage(record("125", body, EVENT_ID)))
                .isInstanceOf(InvalidRoomConfirmedMessageException.class);
        verifyNoInteractions(usecase);
    }

    @Test
    @DisplayName("모르는 방 종류는 도메인 예외로 올린다")
    void rejectsUnknownRoomType() {
        String body = MATCH.replace("\"MATCH\"", "\"GROUP\"");

        assertThatThrownBy(() -> listener.onMessage(record("125", body, EVENT_ID)))
                .isInstanceOf(UnsupportedRunningRoomTypeException.class);
        verifyNoInteractions(usecase);
    }

    private ConfirmRunningRoomCommand captured() {
        ArgumentCaptor<ConfirmRunningRoomCommand> command = ArgumentCaptor.forClass(ConfirmRunningRoomCommand.class);
        verify(usecase).handle(command.capture());
        return command.getValue();
    }

    private static ConsumerRecord<String, String> record(String key, String body, String eventId) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 3L, key, body);
        if (eventId != null) {
            record.headers().add("id", eventId.getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }
}
