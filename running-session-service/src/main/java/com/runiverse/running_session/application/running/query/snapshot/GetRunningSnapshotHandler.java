package com.runiverse.running_session.application.running.query.snapshot;

import com.runiverse.running_session.application.running.exception.RunningSessionUnavailableException;
import com.runiverse.running_session.application.running.port.in.GetRunningSnapshotUsecase;
import com.runiverse.running_session.application.running.port.out.LiveRunningStatus;
import com.runiverse.running_session.application.running.port.out.LoadRunningRoomPort;
import com.runiverse.running_session.domain.common.vo.UserId;
import com.runiverse.running_session.domain.running.metric.vo.Distance;
import com.runiverse.running_session.domain.running.room.RoomPlayer;
import com.runiverse.running_session.domain.running.room.RunningRoom;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomId;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

// 지금은 러닝 DB에 있는 값만 채운다 — 순번 · 일시정지 구간 · 거리 · 페이스 · 화면 상태 · 콤보는 세션 Redis,
// 사진 주소는 S3 서명(D-117)이라 3단계에서 채운다. 그때까지 받은 좌표가 없는 첫 진입과 같은 값이다.
// 이 브랜치는 측정 뒤 머지라(D-95) 빈 칸이 운영에 나가지 않는다
@Component
@RequiredArgsConstructor
public class GetRunningSnapshotHandler implements GetRunningSnapshotUsecase {

    private final LoadRunningRoomPort loadRunningRoomPort;

    @Override
    @Transactional(readOnly = true)
    public GetRunningSnapshotResult handle(GetRunningSnapshotQuery query) {
        // 바로 앞의 시작이 방을 찾았으니 보통 있다 — 없으면 시작과 같은 코드로 다시 보내게 한다
        RunningRoom room = loadRunningRoomPort.loadById(new RunningRoomId(query.runningRoomId()))
                .orElseThrow(RunningSessionUnavailableException::new);
        UserId requester = new UserId(query.userId());
        // 이탈 · 완주한 참가는 끝나(deleted_at) 러닝 화면에 자리가 없다
        List<GetRunningSnapshotResult.Player> players = room.getPlayers().stream()
                .filter(RoomPlayer::isActive)
                .map(player -> toPlayer(player, requester))
                .toList();
        return new GetRunningSnapshotResult(
                room.getRunningRoomId().value(),
                room.getStartAt(),
                room.getTargetDistance().map(Distance::meters).orElse(null),
                0L,
                0,
                players,
                List.of());
    }

    // 본인은 방금 시작해 RUNNING이다. 다른 참가자는 화면 상태를 모르니 메인이 상태 없는 참가자에게 주는 값(DISCONNECTED)이다
    private static GetRunningSnapshotResult.Player toPlayer(RoomPlayer player, UserId requester) {
        return new GetRunningSnapshotResult.Player(
                player.getUserId().value(),
                player.getProfile().orElseThrow().nickname(),
                null,
                0,
                null,
                player.isSameUser(requester) ? LiveRunningStatus.RUNNING : LiveRunningStatus.DISCONNECTED);
    }
}
