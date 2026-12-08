package com.runiverse.running_session.application.running.query.snapshot;

import com.runiverse.running_session.application.running.exception.RunningSessionUnavailableException;
import com.runiverse.running_session.application.running.port.in.GetRunningSnapshotUsecase;
import com.runiverse.running_session.application.running.port.out.GenerateViewUrlPort;
import com.runiverse.running_session.application.running.port.out.LiveRunningStatus;
import com.runiverse.running_session.application.running.port.out.LoadLiveRunningStatusPort;
import com.runiverse.running_session.application.running.port.out.LoadRunningDistancePort;
import com.runiverse.running_session.application.running.port.out.LoadRunningRoomPort;
import com.runiverse.running_session.application.running.port.out.RunningDistance;
import com.runiverse.running_session.domain.common.vo.UserId;
import com.runiverse.running_session.domain.running.metric.vo.Distance;
import com.runiverse.running_session.domain.running.player.vo.PlayerProfile;
import com.runiverse.running_session.domain.running.room.RoomPlayer;
import com.runiverse.running_session.domain.running.room.RunningRoom;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomId;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

// 화면 상태는 세션 Redis에서 읽고, 사진 주소는 참가 행의 key로 세션이 서명한다(D-97 · D-117).
// 순번 · 일시정지 구간 · 거리 · 페이스는 세션 Redis의 누적 거리에서 읽는다(메인과 같다).
// 콤보는 콤보 단계에서 채운다 — 그때까지 빈 목록이다. 이 브랜치는 측정 뒤 머지라(D-95) 빈 칸이 운영에 나가지 않는다
@Component
@RequiredArgsConstructor
public class GetRunningSnapshotHandler implements GetRunningSnapshotUsecase {

    private final LoadRunningRoomPort loadRunningRoomPort;
    private final LoadLiveRunningStatusPort loadLiveRunningStatusPort;
    private final GenerateViewUrlPort generateViewUrlPort;
    private final LoadRunningDistancePort loadRunningDistancePort;

    @Override
    @Transactional(readOnly = true)
    public GetRunningSnapshotResult handle(GetRunningSnapshotQuery query) {
        // 바로 앞의 시작이 방을 찾았으니 보통 있다 — 없으면 시작과 같은 코드로 다시 보내게 한다
        RunningRoom room = loadRunningRoomPort.loadById(new RunningRoomId(query.runningRoomId()))
                .orElseThrow(RunningSessionUnavailableException::new);
        UserId requester = new UserId(query.userId());
        // 이어 쓸 번호는 일시정지 구간 번호 검사와 같은 값이어야 한다 — 그래야 재설치한 앱이 이어 써도 거부되지 않는다
        RunningDistance mine = loadRunningDistancePort.loadDistance(query.runningRoomId(), requester);
        // 이탈 · 완주한 참가는 끝나(deleted_at) 러닝 화면에 자리가 없다
        List<GetRunningSnapshotResult.Player> players = room.getPlayers().stream()
                .filter(RoomPlayer::isActive)
                .map(player -> toPlayer(query.runningRoomId(), player,
                        // 본인은 위에서 읽은 값을 다시 쓴다 — 같은 키를 두 번 읽지 않는다
                        player.getUserId().equals(requester)
                                ? mine
                                : loadRunningDistancePort.loadDistance(query.runningRoomId(), player.getUserId())))
                .toList();
        return new GetRunningSnapshotResult(
                room.getRunningRoomId().value(),
                room.getStartAt(),
                room.getTargetDistance().map(Distance::meters).orElse(null),
                mine.lastSequence() + 1,      // 받은 좌표가 없으면 lastSequence가 -1이라 0이 된다
                mine.lastPauseSegment(),
                players,
                List.of());
    }

    // 본인은 바로 앞의 시작이 RUNNING으로 바꿨다 — 다른 참가자와 같이 읽는다(메인과 같다)
    private GetRunningSnapshotResult.Player toPlayer(Long runningRoomId, RoomPlayer player, RunningDistance distance) {
        PlayerProfile profile = player.getProfile().orElseThrow();
        return new GetRunningSnapshotResult.Player(
                player.getUserId().value(),
                profile.nickname(),
                // 사진이 없으면 주소도 없다
                profile.getProfileImageKey().map(generateViewUrlPort::generate).orElse(null),
                distance.metersRounded(),
                distance.lastPaceSecondsPerKm(),
                // 상태가 없으면 한 번도 붙지 않은 참가자다 — 시작 시각에 앱을 안 켠 매칭 참가자
                loadLiveRunningStatusPort.load(runningRoomId, player.getUserId())
                        .orElse(LiveRunningStatus.DISCONNECTED));
    }
}
