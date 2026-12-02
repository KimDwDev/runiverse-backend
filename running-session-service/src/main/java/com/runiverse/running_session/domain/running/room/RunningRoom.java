package com.runiverse.running_session.domain.running.room;

import com.runiverse.running_session.domain.common.vo.UserId;
import com.runiverse.running_session.domain.running.metric.vo.Distance;
import com.runiverse.running_session.domain.running.player.vo.PlayerProfile;
import com.runiverse.running_session.domain.running.player.vo.RunningPlayerEndReason;
import com.runiverse.running_session.domain.running.player.vo.RunningPlayerId;
import com.runiverse.running_session.domain.running.player.vo.RunningPlayerStatus;
import com.runiverse.running_session.domain.running.player.vo.Weight;
import com.runiverse.running_session.domain.running.room.exception.DuplicateRoomPlayerException;
import com.runiverse.running_session.domain.running.room.exception.InvalidCloseAtException;
import com.runiverse.running_session.domain.running.room.exception.InvalidRoomScheduleException;
import com.runiverse.running_session.domain.running.room.exception.NotRoomPlayerException;
import com.runiverse.running_session.domain.running.room.exception.RoomPlayersRequiredException;
import com.runiverse.running_session.domain.running.room.exception.RunningRoomTypeRequiredException;
import com.runiverse.running_session.domain.running.room.exception.StartAtRequiredException;
import com.runiverse.running_session.domain.running.room.vo.Cooldowns;
import com.runiverse.running_session.domain.running.room.vo.PlayerCount;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomId;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomStatus;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomType;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

// 확정 뒤 방 — 방 확정(14-1)으로만 태어난다. 메인 RunningRoom의 모집 규칙(합류 · 초대 · 평균 페이스)은 없고,
// 참가자를 자식으로 갖는다. M2는 태어나기와 프로필 사본 바꾸기만 한다 — 시작 · 이탈 · 끝내기는 M3에서 더한다
@Getter
public class RunningRoom {

    // 방 확정이 싣는 참가자 한 명
    public record ConfirmedPlayer(Long runningPlayerId, UUID userId, String nickname, String profileImageKey,
                                  BigDecimal weightKg) {
    }

    // 저장된 참가 행 — 되살릴 때 쓴다
    public record PlayerDraft(Long runningPlayerId, UUID userId, RunningPlayerStatus status,
                              String nickname, String profileImageKey, BigDecimal weightKg,
                              RunningPlayerEndReason endReason, LocalDateTime cooldownUntil,
                              LocalDateTime deletedAt) {
    }

    private final RunningRoomId runningRoomId;        // 메인 번호 그대로 — 저장 전에도 있다
    private final RunningRoomType type;
    private RunningRoomStatus status;
    private final LocalDateTime startAt;
    private final LocalDateTime matchingClosedAt;     // 솔로는 null
    private final LocalDateTime forceFinishAt;        // 솔로는 null
    private LocalDateTime closeAt;                    // 닫힌 시각 — 열려 있는 동안 null
    private final Distance targetDistance;            // 목표 없는 솔로는 null
    private PlayerCount playerCount;
    private final Cooldowns cooldowns;
    private final List<RoomPlayer> players;

    @Builder
    private RunningRoom(Long runningRoomId, RunningRoomType type, RunningRoomStatus status,
                        LocalDateTime startAt, LocalDateTime matchingClosedAt, LocalDateTime forceFinishAt,
                        LocalDateTime closeAt, Integer targetDistance,
                        int currentPlayerCount, int maxPlayerCount,
                        int leaveCooldownSeconds, int earlyFinishCooldownSeconds,
                        List<PlayerDraft> players) {
        this.runningRoomId = new RunningRoomId(runningRoomId);
        if (type == null) {
            throw new RunningRoomTypeRequiredException();
        }
        this.type = type;
        this.status = status == null ? RunningRoomStatus.MATCHED : status;
        if (startAt == null) {
            throw new StartAtRequiredException();
        }
        this.startAt = startAt;
        validateSchedule(type, startAt, matchingClosedAt, forceFinishAt);
        this.matchingClosedAt = matchingClosedAt;
        this.forceFinishAt = forceFinishAt;
        validateCloseAt(this.status, closeAt);
        this.closeAt = closeAt;
        this.targetDistance = targetDistance == null ? null : new Distance(targetDistance);
        this.playerCount = new PlayerCount(currentPlayerCount, maxPlayerCount);
        this.cooldowns = new Cooldowns(leaveCooldownSeconds, earlyFinishCooldownSeconds);
        // 참가자는 방을 거쳐야만 만들어진다 — 밖에서는 PlayerDraft까지만 채울 수 있다
        this.players = new ArrayList<>();
        if (players != null) {
            players.forEach(draft -> this.players.add(RoomPlayer.restore(draft)));
        }
        validateUniquePlayers(this.players);
    }

    // 방 확정 — 확정 순간 방에 남은 사람만 JOINED로 들어오고, 인원은 그 수다(14-1)
    public static RunningRoom confirm(Long runningRoomId, RunningRoomType type, LocalDateTime startAt,
                                      LocalDateTime matchingClosedAt, LocalDateTime forceFinishAt,
                                      Integer targetDistance, int maxPlayerCount, Cooldowns cooldowns,
                                      List<ConfirmedPlayer> players) {
        if (players == null || players.isEmpty()) {
            throw new RoomPlayersRequiredException();
        }
        RunningRoom room = builder()
                .runningRoomId(runningRoomId)
                .type(type)
                .startAt(startAt)
                .matchingClosedAt(matchingClosedAt)
                .forceFinishAt(forceFinishAt)
                .targetDistance(targetDistance)
                .currentPlayerCount(players.size())   // 정원을 넘으면 PlayerCount가 막는다
                .maxPlayerCount(maxPlayerCount)
                .leaveCooldownSeconds(cooldowns.leaveSeconds())
                .earlyFinishCooldownSeconds(cooldowns.earlyFinishSeconds())
                .build();
        players.forEach(player -> room.players.add(RoomPlayer.joined(
                new RunningPlayerId(player.runningPlayerId()), new UserId(player.userId()),
                new PlayerProfile(player.nickname(), player.profileImageKey()), new Weight(player.weightKg()))));
        validateUniquePlayers(room.players);
        return room;
    }

    // 사용자 변경(14-2) — 진행 중인 참가자의 프로필 사본만 바꾼다. 끝난 참가는 사본이 비어 있어 바꿀 것이 없다
    public RoomPlayer changePlayerProfile(UserId userId, PlayerProfile profile) {
        RoomPlayer player = activePlayerOf(userId).orElseThrow(NotRoomPlayerException::new);
        player.changeProfile(profile);
        return player;
    }

    // 방에 남아 있는 참가 — 끝난 참가는 아니다
    public Optional<RoomPlayer> activePlayerOf(UserId userId) {
        return players.stream()
                .filter(player -> player.isActive() && player.isSameUser(userId))
                .findFirst();
    }

    public List<RoomPlayer> getPlayers() {
        return Collections.unmodifiableList(players);
    }

    public Optional<LocalDateTime> getMatchingClosedAt() {
        return Optional.ofNullable(matchingClosedAt);
    }

    public Optional<LocalDateTime> getForceFinishAt() {
        return Optional.ofNullable(forceFinishAt);
    }

    public Optional<LocalDateTime> getCloseAt() {
        return Optional.ofNullable(closeAt);
    }

    public Optional<Distance> getTargetDistance() {
        return Optional.ofNullable(targetDistance);
    }

    // 솔로는 모집 · 강제 종료가 없다. 매칭 · 초대는 마감 < 시작 < 강제 종료 순서다
    private static void validateSchedule(RunningRoomType type, LocalDateTime startAt,
                                         LocalDateTime matchingClosedAt, LocalDateTime forceFinishAt) {
        boolean valid = type == RunningRoomType.SOLO
                ? matchingClosedAt == null && forceFinishAt == null
                : matchingClosedAt != null && forceFinishAt != null
                && matchingClosedAt.isBefore(startAt) && forceFinishAt.isAfter(startAt);
        if (!valid) {
            throw new InvalidRoomScheduleException();
        }
    }

    // 닫힌 시각은 종료 상태와 짝이다 — DB에서 복원할 때 어긋난 행을 여기서 잡는다
    private static void validateCloseAt(RunningRoomStatus status, LocalDateTime closeAt) {
        if (status.isTerminal() != (closeAt != null)) {
            throw new InvalidCloseAtException();
        }
    }

    // 한 방에 같은 사용자 · 같은 참가 번호가 둘이면 메인 계약이 깨진 것이다
    private static void validateUniquePlayers(List<RoomPlayer> players) {
        Set<UserId> users = new HashSet<>();
        Set<RunningPlayerId> ids = new HashSet<>();
        for (RoomPlayer player : players) {
            if (!users.add(player.getUserId()) || !ids.add(player.getRunningPlayerId())) {
                throw new DuplicateRoomPlayerException();
            }
        }
    }
}
