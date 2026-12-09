package com.runiverse.running_service.unit_test.match.application;

import com.runiverse.running_service.application.common.port.out.ScheduleJobPort;
import com.runiverse.running_service.application.match.common.MatchProperties;
import com.runiverse.running_service.application.match.common.RunningJobScheduler;
import com.runiverse.running_service.domain.running.room.RunningRoom;
import com.runiverse.running_service.domain.running.room.vo.RunningRoomId;
import com.runiverse.running_service.domain.scheduling.vo.ScheduledJobType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@ExtendWith(MockitoExtension.class)
@DisplayName("옛 엔진 러닝 예약 단위 테스트")
class RunningJobSchedulerTest {

    private static final long ROOM_ID = 125L;
    private static final LocalDateTime START_AT = LocalDateTime.of(2026, 12, 10, 19, 0);
    private static final MatchProperties MATCH_PROPERTIES = new MatchProperties(
            Duration.ofMinutes(10), Duration.ofMinutes(5), Duration.ofSeconds(10), Duration.ofHours(6),
            10, Duration.ofMinutes(20),
            LocalTime.of(18, 0), LocalTime.of(22, 0), Duration.ofMinutes(30), List.of(3_000, 5_000, 10_000));

    @Mock
    private ScheduleJobPort scheduleJobPort;

    @Test
    @DisplayName("통지 · 정각 시작 · 강제 종료 셋만 건다 — 마감 · 리마인더는 방을 만들 때 건다")
    void schedulesThreeRunningJobs() {
        // given
        RunningRoom room = mock(RunningRoom.class);
        given(room.getRunningRoomId()).willReturn(Optional.of(new RunningRoomId(ROOM_ID)));
        given(room.getStartAt()).willReturn(START_AT);

        // when
        new RunningJobScheduler(scheduleJobPort, MATCH_PROPERTIES).scheduleRunning(room);

        // then
        verify(scheduleJobPort).schedule(ScheduledJobType.RUNNING_READY, ROOM_ID, START_AT.minusSeconds(10));
        verify(scheduleJobPort).schedule(ScheduledJobType.RUNNING_START, ROOM_ID, START_AT);
        verify(scheduleJobPort).schedule(ScheduledJobType.RUNNING_FORCE_FINISH, ROOM_ID, START_AT.plusHours(6));
        verifyNoMoreInteractions(scheduleJobPort);
    }
}
