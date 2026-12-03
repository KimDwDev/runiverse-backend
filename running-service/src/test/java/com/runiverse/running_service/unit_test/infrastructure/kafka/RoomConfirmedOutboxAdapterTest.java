package com.runiverse.running_service.unit_test.infrastructure.kafka;

import com.runiverse.running_service.application.running.port.out.RoomConfirmed;
import com.runiverse.running_service.domain.common.vo.UserId;
import com.runiverse.running_service.domain.running.player.vo.RunningPlayerId;
import com.runiverse.running_service.domain.running.room.vo.RunningRoomId;
import com.runiverse.running_service.domain.running.room.vo.RunningRoomType;
import com.runiverse.running_service.infrastructure.kafka.KafkaNamingProperties;
import com.runiverse.running_service.infrastructure.kafka.KafkaNamingProperties.Env;
import com.runiverse.running_service.infrastructure.kafka.outbox.OutboxEventJpaEntity;
import com.runiverse.running_service.infrastructure.kafka.outbox.OutboxEventJpaEntity.AggregateType;
import com.runiverse.running_service.infrastructure.kafka.outbox.OutboxEventWriter;
import com.runiverse.running_service.infrastructure.kafka.outbox.RoomConfirmedOutboxAdapter;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("방 확정 아웃박스 어댑터 단위 테스트")
class RoomConfirmedOutboxAdapterTest {

    private static final long ROOM_ID = 125L;
    private static final UUID USER_ID = UUID.fromString("01a0f2d4-6180-7000-8000-446655440015");
    private static final LocalDateTime START_AT = LocalDateTime.of(2026, 12, 5, 19, 0);

    @Mock
    private EntityManager entityManager;

    private RoomConfirmedOutboxAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new RoomConfirmedOutboxAdapter(
                new OutboxEventWriter(entityManager, new KafkaNamingProperties(Env.TEST)));
    }

    @Test
    @DisplayName("방 번호를 key로 running-room.confirmed 토픽에 쓴다")
    void writesToRoomTopic() {
        // when
        adapter.publishConfirmed(matchRoom("profiles/a.jpg"));

        // then
        OutboxEventJpaEntity event = persisted();
        assertThat(event.getTopic()).isEqualTo("test.running-room.confirmed");
        assertThat(event.getAggregateType()).isEqualTo(AggregateType.RUNNING_ROOM);
        assertThat(event.getAggregateId()).isEqualTo("125");
    }

    @Test
    @DisplayName("본문은 api-spec 14-1 모양이다 — 세션 리스너가 읽는 키 이름 그대로")
    void payloadShape() {
        // when
        adapter.publishConfirmed(matchRoom("profiles/a.jpg"));

        // then
        Map<String, Object> payload = persisted().getPayload();
        assertThat(payload).containsOnlyKeys("schema_version", "event_type", "running_room_id", "room_type",
                "start_at", "matching_closed_at", "force_finish_at", "target_distance", "max_player_count",
                "cooldowns", "players");
        assertThat(payload.get("schema_version")).isEqualTo(1);
        assertThat(payload.get("event_type")).isEqualTo("ROOM_CONFIRMED");
        assertThat(payload.get("running_room_id")).isEqualTo(ROOM_ID);
        assertThat(payload.get("room_type")).isEqualTo("MATCH");
        assertThat(payload.get("start_at")).isEqualTo(offset(START_AT));
        assertThat(payload.get("matching_closed_at")).isEqualTo(offset(START_AT.minusMinutes(10)));
        assertThat(payload.get("force_finish_at")).isEqualTo(offset(START_AT.plusHours(6)));
        assertThat(payload.get("target_distance")).isEqualTo(5_000);
        assertThat(payload.get("max_player_count")).isEqualTo(4);
        assertThat(payload.get("cooldowns")).isEqualTo(Map.of("leave_seconds", 1_200L, "early_finish_seconds", 1_800L));
        assertThat(payload.get("players")).isEqualTo(List.of(Map.of(
                "user_id", USER_ID.toString(),
                "running_player_id", 301L,
                "weight_kg", new BigDecimal("68.5"),
                "profile", Map.of("nickname", "완두콩", "profile_image_key", "profiles/a.jpg"))));
    }

    @Test
    @DisplayName("시각은 오프셋을 붙여 분 단위까지만 싣는다")
    void timesCarryOffset() {
        // when
        adapter.publishConfirmed(matchRoom(null));

        // then
        assertThat((String) persisted().getPayload().get("start_at"))
                .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}[+-]\\d{2}:\\d{2}");
    }

    @Test
    @DisplayName("혼자 달리기의 null 칸과 없는 사진은 키를 빼지 않고 null로 싣는다")
    void keepsNullKeys() {
        // given
        RoomConfirmed solo = new RoomConfirmed(new RunningRoomId(ROOM_ID), RunningRoomType.SOLO, START_AT,
                null, null, null, 1, Duration.ofMinutes(20), Duration.ofMinutes(30),
                List.of(player(null)));

        // when
        adapter.publishConfirmed(solo);

        // then
        Map<String, Object> payload = persisted().getPayload();
        assertThat(payload).containsEntry("matching_closed_at", null)
                .containsEntry("force_finish_at", null)
                .containsEntry("target_distance", null);
        @SuppressWarnings("unchecked")
        Map<String, Object> profile = (Map<String, Object>)
                ((List<Map<String, Object>>) payload.get("players")).getFirst().get("profile");
        assertThat(profile).containsEntry("profile_image_key", null);
    }

    private OutboxEventJpaEntity persisted() {
        ArgumentCaptor<OutboxEventJpaEntity> captor = ArgumentCaptor.forClass(OutboxEventJpaEntity.class);
        verify(entityManager).persist(captor.capture());
        return captor.getValue();
    }

    private static RoomConfirmed matchRoom(String profileImageKey) {
        return new RoomConfirmed(new RunningRoomId(ROOM_ID), RunningRoomType.MATCH, START_AT,
                START_AT.minusMinutes(10), START_AT.plusHours(6), 5_000, 4,
                Duration.ofMinutes(20), Duration.ofMinutes(30), List.of(player(profileImageKey)));
    }

    private static RoomConfirmed.Player player(String profileImageKey) {
        return new RoomConfirmed.Player(new UserId(USER_ID), new RunningPlayerId(301L),
                new BigDecimal("68.5"), "완두콩", profileImageKey);
    }

    // 시각 형식 자체는 OutboxEventWriterTest가 본다 — 여기서는 어느 칸에 어느 시각이 들어갔는지만 본다
    private static String offset(LocalDateTime time) {
        return OutboxEventWriter.offsetTime(time);
    }
}
