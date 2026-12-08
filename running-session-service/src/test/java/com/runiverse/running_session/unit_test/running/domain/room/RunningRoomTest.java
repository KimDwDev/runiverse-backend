package com.runiverse.running_session.unit_test.running.domain.room;

import com.runiverse.running_session.domain.common.vo.UserId;
import com.runiverse.running_session.domain.running.player.exception.InvalidPlayerProfileException;
import com.runiverse.running_session.domain.running.player.exception.InvalidPlayerStatusTransitionException;
import com.runiverse.running_session.domain.running.player.vo.PlayerProfile;
import com.runiverse.running_session.domain.running.player.vo.RunningPlayerEndReason;
import com.runiverse.running_session.domain.running.player.vo.RunningPlayerStatus;
import com.runiverse.running_session.domain.running.room.RoomPlayer;
import com.runiverse.running_session.domain.running.room.RunningRoom;
import com.runiverse.running_session.domain.running.room.RunningRoom.ConfirmedPlayer;
import com.runiverse.running_session.domain.running.room.RunningRoom.PlayerDraft;
import com.runiverse.running_session.domain.running.room.exception.DuplicateRoomPlayerException;
import com.runiverse.running_session.domain.running.room.exception.InvalidCloseAtException;
import com.runiverse.running_session.domain.running.room.exception.InvalidPlayerCountException;
import com.runiverse.running_session.domain.running.room.exception.InvalidRoomScheduleException;
import com.runiverse.running_session.domain.running.room.exception.InvalidRoomStatusTransitionException;
import com.runiverse.running_session.domain.running.room.exception.NotRoomPlayerException;
import com.runiverse.running_session.domain.running.room.exception.RoomPlayersRequiredException;
import com.runiverse.running_session.domain.running.room.vo.Cooldowns;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomStatus;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class RunningRoomTest {

    private static final LocalDateTime START_AT = LocalDateTime.of(2026, 12, 5, 19, 0);
    private static final Cooldowns COOLDOWNS = new Cooldowns(1200, 1200);
    private static final UUID USER_A = UUID.fromString("01a0f2d4-6180-7000-8000-446655440015");
    private static final UUID USER_B = UUID.fromString("01a0f2d4-6180-7000-8000-446655440016");

    private static ConfirmedPlayer player(long id, UUID userId) {
        return new ConfirmedPlayer(id, userId, "완두콩", "profiles/a.jpg", new BigDecimal("68.5"));
    }

    private static RunningRoom matchRoom(List<ConfirmedPlayer> players) {
        return RunningRoom.confirm(125L, RunningRoomType.MATCH, START_AT, START_AT.minusMinutes(10),
                START_AT.plusHours(6), 5000, 4, COOLDOWNS, players);
    }

    @Nested
    @DisplayName("방 확정 테스트")
    class ConfirmTest {

        @Test
        @DisplayName("확정된 방은 메인 번호 그대로 MATCHED이고 인원은 참가자 수다")
        void confirmedRoomIsMatchedWithPlayerCount() {
            // when
            RunningRoom room = matchRoom(List.of(player(301, USER_A), player(302, USER_B)));

            // then
            assertThat(room.getRunningRoomId().value()).isEqualTo(125L);
            assertThat(room.getStatus()).isEqualTo(RunningRoomStatus.MATCHED);
            assertThat(room.getPlayerCount().current()).isEqualTo(2);
            assertThat(room.getPlayerCount().max()).isEqualTo(4);
            assertThat(room.getCloseAt()).isEmpty();
            assertThat(room.getCooldowns()).isEqualTo(COOLDOWNS);
        }

        @Test
        @DisplayName("참가자는 프로필 사본 · 몸무게를 가진 JOINED로 들어온다")
        void playersJoinWithProfileCopy() {
            // when
            RoomPlayer player = matchRoom(List.of(player(301, USER_A))).getPlayers().get(0);

            // then
            assertThat(player.getRunningPlayerId().value()).isEqualTo(301L);
            assertThat(player.getUserId()).isEqualTo(new UserId(USER_A));
            assertThat(player.getStatus()).isEqualTo(RunningPlayerStatus.JOINED);
            assertThat(player.getProfile()).contains(new PlayerProfile("완두콩", "profiles/a.jpg"));
            assertThat(player.getWeight().orElseThrow().kg()).isEqualByComparingTo("68.5");
            assertThat(player.isActive()).isTrue();
            assertThat(player.getEndReason()).isEmpty();
        }

        @Test
        @DisplayName("솔로 방은 마감 · 강제 종료 시각 없이 확정된다")
        void soloRoomHasNoSchedule() {
            // when
            RunningRoom room = RunningRoom.confirm(126L, RunningRoomType.SOLO, START_AT, null, null, null, 1,
                    COOLDOWNS, List.of(player(303, USER_A)));

            // then
            assertThat(room.getMatchingClosedAt()).isEmpty();
            assertThat(room.getForceFinishAt()).isEmpty();
            assertThat(room.getTargetDistance()).isEmpty();
        }

        @Test
        @DisplayName("참가자가 없으면 확정할 수 없다")
        void confirmWithoutPlayersFails() {
            // when & then -> 확정 순간 방에 남은 사람이 없는 방은 메인이 보내지 않는다
            assertThatThrownBy(() -> matchRoom(List.of()))
                    .isInstanceOf(RoomPlayersRequiredException.class);
        }

        @Test
        @DisplayName("참가자가 정원보다 많으면 확정할 수 없다")
        void confirmOverCapacityFails() {
            // when & then
            assertThatThrownBy(() -> RunningRoom.confirm(126L, RunningRoomType.SOLO, START_AT, null, null, null, 1,
                    COOLDOWNS, List.of(player(301, USER_A), player(302, USER_B))))
                    .isInstanceOf(InvalidPlayerCountException.class);
        }

        @Test
        @DisplayName("같은 사용자나 같은 참가 번호가 둘이면 확정할 수 없다")
        void confirmWithDuplicatePlayersFails() {
            // when & then
            assertThatThrownBy(() -> matchRoom(List.of(player(301, USER_A), player(302, USER_A))))
                    .isInstanceOf(DuplicateRoomPlayerException.class);
            assertThatThrownBy(() -> matchRoom(List.of(player(301, USER_A), player(301, USER_B))))
                    .isInstanceOf(DuplicateRoomPlayerException.class);
        }

        @Test
        @DisplayName("매칭 방에 마감 · 강제 종료 시각이 없거나 순서가 어긋나면 확정할 수 없다")
        void matchRoomWithInvalidScheduleFails() {
            // when & then
            assertThatThrownBy(() -> RunningRoom.confirm(125L, RunningRoomType.MATCH, START_AT, null,
                    START_AT.plusHours(6), 5000, 4, COOLDOWNS, List.of(player(301, USER_A))))
                    .isInstanceOf(InvalidRoomScheduleException.class);
            assertThatThrownBy(() -> RunningRoom.confirm(125L, RunningRoomType.INVITE, START_AT,
                    START_AT.plusMinutes(1), START_AT.plusHours(6), 5000, 4, COOLDOWNS, List.of(player(301, USER_A))))
                    .isInstanceOf(InvalidRoomScheduleException.class);
        }

        @Test
        @DisplayName("솔로 방에 마감 시각이 있으면 확정할 수 없다")
        void soloRoomWithScheduleFails() {
            // when & then
            assertThatThrownBy(() -> RunningRoom.confirm(126L, RunningRoomType.SOLO, START_AT,
                    START_AT.minusMinutes(10), null, null, 1, COOLDOWNS, List.of(player(301, USER_A))))
                    .isInstanceOf(InvalidRoomScheduleException.class);
        }
    }

    @Nested
    @DisplayName("프로필 사본 변경 테스트")
    class ChangeProfileTest {

        @Test
        @DisplayName("진행 중인 참가자의 닉네임 · 사진 key만 바뀌고 몸무게는 그대로다")
        void changeProfileOfActivePlayer() {
            // given
            RunningRoom room = matchRoom(List.of(player(301, USER_A)));

            // when
            RoomPlayer changed = room.changePlayerProfile(new UserId(USER_A), new PlayerProfile("새닉네임", null));

            // then -> 확정 뒤 바꾼 몸무게는 그 러닝에 들어가지 않는다(D-97)
            assertThat(changed.getProfile()).contains(new PlayerProfile("새닉네임", null));
            assertThat(changed.getWeight().orElseThrow().kg()).isEqualByComparingTo("68.5");
        }

        @Test
        @DisplayName("방에 없는 사용자의 프로필은 바꿀 수 없다")
        void changeProfileOfOtherUserFails() {
            // given
            RunningRoom room = matchRoom(List.of(player(301, USER_A)));

            // when & then
            assertThatThrownBy(() -> room.changePlayerProfile(new UserId(USER_B), new PlayerProfile("새닉네임", null)))
                    .isInstanceOf(NotRoomPlayerException.class);
        }

        @Test
        @DisplayName("참가가 끝난 사용자의 프로필은 바꿀 수 없다")
        void changeProfileOfEndedPlayerFails() {
            // given
            RunningRoom room = restored(RunningRoomStatus.STARTED, null, List.of(endedDraft(301, USER_A)));

            // when & then -> 끝난 참가는 사본이 비어 있다(D-97)
            assertThatThrownBy(() -> room.changePlayerProfile(new UserId(USER_A), new PlayerProfile("새닉네임", null)))
                    .isInstanceOf(NotRoomPlayerException.class);
        }
    }

    @Nested
    @DisplayName("저장된 행에서 되살리기 테스트")
    class RestoreTest {

        @Test
        @DisplayName("끝난 방인데 닫힌 시각이 없으면 되살릴 수 없다")
        void terminalRoomWithoutCloseAtFails() {
            // when & then
            assertThatThrownBy(() -> restored(RunningRoomStatus.FINISHED, null, List.of(endedDraft(301, USER_A))))
                    .isInstanceOf(InvalidCloseAtException.class);
        }

        @Test
        @DisplayName("끝난 참가에 프로필 사본이 남아 있으면 되살릴 수 없다")
        void endedPlayerWithProfileFails() {
            // given
            PlayerDraft draft = new PlayerDraft(301L, USER_A, RunningPlayerStatus.COMPLETED, "완두콩", null,
                    null, RunningPlayerEndReason.COMPLETED, null, START_AT.plusHours(1));

            // when & then -> 러닝 DB CHECK ck_running_player_profile_cleared와 같은 규칙이다
            assertThatThrownBy(() -> restored(RunningRoomStatus.STARTED, null, List.of(draft)))
                    .isInstanceOf(InvalidPlayerProfileException.class);
        }
    }

    @Nested
    @DisplayName("시작 테스트")
    class StartTest {

        @Test
        @DisplayName("첫 시작이면 방은 STARTED, 그 참가자만 RUNNING이 된다")
        void firstStartStartsRoomAndPlayer() {
            // given
            RunningRoom room = matchRoom(List.of(player(301, USER_A), player(302, USER_B)));

            // when
            RoomPlayer started = room.start(new UserId(USER_A));

            // then -> 시작 시각에 앱을 켜지 않은 B는 JOINED 그대로다
            assertThat(room.getStatus()).isEqualTo(RunningRoomStatus.STARTED);
            assertThat(started.getRunningPlayerId().value()).isEqualTo(301L);
            assertThat(started.getStatus()).isEqualTo(RunningPlayerStatus.RUNNING);
            assertThat(room.activePlayerOf(new UserId(USER_B)).orElseThrow().getStatus())
                    .isEqualTo(RunningPlayerStatus.JOINED);
        }

        @Test
        @DisplayName("이미 시작한 방에 다른 참가자가 들어오면 방은 그대로고 그 참가자만 RUNNING이 된다")
        void laterPlayerJoinsStartedRoom() {
            // given
            RunningRoom room = matchRoom(List.of(player(301, USER_A), player(302, USER_B)));
            room.start(new UserId(USER_A));

            // when
            RoomPlayer started = room.start(new UserId(USER_B));

            // then
            assertThat(room.getStatus()).isEqualTo(RunningRoomStatus.STARTED);
            assertThat(started.getStatus()).isEqualTo(RunningPlayerStatus.RUNNING);
        }

        @Test
        @DisplayName("다시 붙기는 방 · 참가자 모두 바뀌지 않는다")
        void reconnectChangesNothing() {
            // given
            RunningRoom room = matchRoom(List.of(player(301, USER_A)));
            room.start(new UserId(USER_A));

            // when
            RoomPlayer started = room.start(new UserId(USER_A));

            // then
            assertThat(room.getStatus()).isEqualTo(RunningRoomStatus.STARTED);
            assertThat(started.getStatus()).isEqualTo(RunningPlayerStatus.RUNNING);
        }

        @Test
        @DisplayName("방에 남아 있지 않은 사용자는 시작할 수 없다")
        void nonPlayerFails() {
            // given
            RunningRoom room = matchRoom(List.of(player(301, USER_A)));

            // when & then
            assertThatThrownBy(() -> room.start(new UserId(USER_B)))
                    .isInstanceOf(NotRoomPlayerException.class);
            assertThat(room.getStatus()).isEqualTo(RunningRoomStatus.MATCHED);
        }

        @Test
        @DisplayName("끝난 방은 다시 시작할 수 없다")
        void finishedRoomFails() {
            // given
            RunningRoom room = restored(RunningRoomStatus.FINISHED, START_AT.plusHours(1),
                    List.of(activeDraft(301, USER_A, RunningPlayerStatus.RUNNING)));

            // when & then -> 핸들러가 먼저 거르므로 여기까지 오면 버그다
            assertThatThrownBy(() -> room.start(new UserId(USER_A)))
                    .isInstanceOf(InvalidRoomStatusTransitionException.class);
        }

        @Test
        @DisplayName("전이 표 밖의 참가 상태는 시작할 수 없다")
        void playerOutsideTransitionFails() {
            // given -> 끝나지 않았는데 이탈 상태인 어긋난 행
            RunningRoom room = restored(RunningRoomStatus.MATCHED, null,
                    List.of(activeDraft(301, USER_A, RunningPlayerStatus.MATCHED_LEFT_PENALTY)));

            // when & then
            assertThatThrownBy(() -> room.start(new UserId(USER_A)))
                    .isInstanceOf(InvalidPlayerStatusTransitionException.class);
        }
    }

    private static PlayerDraft activeDraft(long id, UUID userId, RunningPlayerStatus status) {
        return new PlayerDraft(id, userId, status, "완두콩", null, new BigDecimal("68.5"), null, null, null);
    }

    private static PlayerDraft endedDraft(long id, UUID userId) {
        return new PlayerDraft(id, userId, RunningPlayerStatus.COMPLETED, null, null, null,
                RunningPlayerEndReason.COMPLETED, null, START_AT.plusHours(1));
    }

    private static RunningRoom restored(RunningRoomStatus status, LocalDateTime closeAt, List<PlayerDraft> players) {
        return RunningRoom.builder()
                .runningRoomId(125L)
                .type(RunningRoomType.MATCH)
                .status(status)
                .startAt(START_AT)
                .matchingClosedAt(START_AT.minusMinutes(10))
                .forceFinishAt(START_AT.plusHours(6))
                .closeAt(closeAt)
                .targetDistance(5000)
                .currentPlayerCount(players.size())
                .maxPlayerCount(4)
                .leaveCooldownSeconds(1200)
                .earlyFinishCooldownSeconds(1200)
                .players(players)
                .build();
    }
}
