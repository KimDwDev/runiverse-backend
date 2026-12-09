package com.runiverse.running_service.application.match.common;

import com.runiverse.running_service.application.common.port.out.ScheduleJobPort;
import com.runiverse.running_service.domain.running.room.RunningRoom;
import com.runiverse.running_service.domain.scheduling.vo.ScheduledJobType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

// 옛 엔진이 확정된 방을 돌리는 예약 셋 — 통지(RUNNING_READY) · 정각 시작 · 강제 종료(D-99).
// 마감할 때 엔진 스위치가 옛 엔진이면 건다. 세션이면 세션이 방 확정을 받아 같은 셋을 건다.
// 같은 종류 · 대상의 예약이 이미 있으면 저장이 그 행을 그대로 써 겹치지 않는다 — 배포 ① 동안 방을 만들 때도 건다
@Component
@RequiredArgsConstructor
public class RunningJobScheduler {

    private final ScheduleJobPort scheduleJobPort;
    private final MatchProperties matchProperties;

    public void scheduleRunning(RunningRoom room) {
        Long roomId = room.getRunningRoomId().orElseThrow().value();
        LocalDateTime startAt = room.getStartAt();
        scheduleJobPort.schedule(ScheduledJobType.RUNNING_READY, roomId, startAt.minus(matchProperties.readyOffset()));
        scheduleJobPort.schedule(ScheduledJobType.RUNNING_START, roomId, startAt);
        scheduleJobPort.schedule(
                ScheduledJobType.RUNNING_FORCE_FINISH, roomId, startAt.plus(matchProperties.forceFinishOffset()));
    }
}
