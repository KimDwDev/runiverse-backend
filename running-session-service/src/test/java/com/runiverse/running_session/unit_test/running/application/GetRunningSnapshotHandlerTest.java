package com.runiverse.running_session.unit_test.running.application;

import com.runiverse.running_session.application.running.exception.RunningSessionUnavailableException;
import com.runiverse.running_session.application.running.port.out.LiveRunningStatus;
import com.runiverse.running_session.application.running.port.out.LoadRunningRoomPort;
import com.runiverse.running_session.application.running.query.snapshot.GetRunningSnapshotHandler;
import com.runiverse.running_session.application.running.query.snapshot.GetRunningSnapshotQuery;
import com.runiverse.running_session.application.running.query.snapshot.GetRunningSnapshotResult;
import com.runiverse.running_session.domain.running.player.vo.RunningPlayerEndReason;
import com.runiverse.running_session.domain.running.player.vo.RunningPlayerStatus;
import com.runiverse.running_session.domain.running.room.RunningRoom;
import com.runiverse.running_session.domain.running.room.RunningRoom.PlayerDraft;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomId;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomStatus;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
@DisplayName("러닝 스냅샷 핸들러 단위 테스트")
class GetRunningSnapshotHandlerTest {

    private static final long ROOM_ID = 125L;
    private static final UUID USER_A = UUID.fromString("01a1e874-91e8-73b4-9680-d7f377cbd009");
    private static final UUID USER_B = UUID.fromString("01a1ee0f-4fee-7d58-a7b2-925ef4d37f36");
    private static final UUID USER_C = UUID.fromString("01a1ee0f-4fee-7d58-a7b2-925ef4d37f37");
    private static final LocalDateTime START_AT = LocalDateTime.of(2026, 12, 8, 20, 0);

    @Mock
    private LoadRunningRoomPort loadRunningRoomPort;

    @InjectMocks
    private GetRunningSnapshotHandler handler;

    @Test
    @DisplayName("방 시작 시각 · 목표와 끝나지 않은 참가자를 싣고, 본인만 RUNNING이다")
    void buildsSnapshotFromRoom() {
        // given -> C는 이미 나가 참가가 끝났다
        PlayerDraft left = new PlayerDraft(303L, USER_C, RunningPlayerStatus.MATCHED_LEFT_PENALTY, null, null, null,
                RunningPlayerEndReason.LEFT_AFTER_CONFIRM, null, START_AT.minusMinutes(1));
        given(loadRunningRoomPort.loadById(new RunningRoomId(ROOM_ID))).willReturn(Optional.of(room(
                active(301, USER_A, RunningPlayerStatus.RUNNING, "완두콩"),
                active(302, USER_B, RunningPlayerStatus.JOINED, "상대"),
                left)));

        // when
        GetRunningSnapshotResult snapshot = handler.handle(new GetRunningSnapshotQuery(USER_A, ROOM_ID));

        // then
        assertThat(snapshot.runningRoomId()).isEqualTo(ROOM_ID);
        assertThat(snapshot.startedAt()).isEqualTo(START_AT);
        assertThat(snapshot.targetDistanceMeters()).isEqualTo(5000);
        assertThat(snapshot.players()).containsExactly(
                new GetRunningSnapshotResult.Player(USER_A, "완두콩", null, 0, null, LiveRunningStatus.RUNNING),
                new GetRunningSnapshotResult.Player(USER_B, "상대", null, 0, null, LiveRunningStatus.DISCONNECTED));
    }

    @Test
    @DisplayName("세션 Redis가 붙기 전이라 받은 좌표가 없는 첫 진입 값이고 콤보는 비어 있다")
    void emptyProgressUntilRedis() {
        // given
        given(loadRunningRoomPort.loadById(new RunningRoomId(ROOM_ID))).willReturn(Optional.of(room(
                active(301, USER_A, RunningPlayerStatus.RUNNING, "완두콩"))));

        // when
        GetRunningSnapshotResult snapshot = handler.handle(new GetRunningSnapshotQuery(USER_A, ROOM_ID));

        // then
        assertThat(snapshot.nextSequence()).isZero();
        assertThat(snapshot.pauseSegment()).isZero();
        assertThat(snapshot.comboPeers()).isEmpty();
    }

    @Test
    @DisplayName("방이 없으면 RUNNING_SESSION_UNAVAILABLE이다")
    void unknownRoom() {
        // given
        given(loadRunningRoomPort.loadById(new RunningRoomId(ROOM_ID))).willReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> handler.handle(new GetRunningSnapshotQuery(USER_A, ROOM_ID)))
                .isInstanceOf(RunningSessionUnavailableException.class);
    }

    private static PlayerDraft active(long id, UUID userId, RunningPlayerStatus status, String nickname) {
        return new PlayerDraft(id, userId, status, nickname, "profiles/" + id + ".png", new BigDecimal("68.5"),
                null, null, null);
    }

    private static RunningRoom room(PlayerDraft... players) {
        return RunningRoom.builder()
                .runningRoomId(ROOM_ID)
                .type(RunningRoomType.MATCH)
                .status(RunningRoomStatus.STARTED)
                .startAt(START_AT)
                .matchingClosedAt(START_AT.minusMinutes(10))
                .forceFinishAt(START_AT.plusHours(6))
                .targetDistance(5000)
                .currentPlayerCount(2)
                .maxPlayerCount(4)
                .leaveCooldownSeconds(1200)
                .earlyFinishCooldownSeconds(1200)
                .players(List.of(players))
                .build();
    }
}
