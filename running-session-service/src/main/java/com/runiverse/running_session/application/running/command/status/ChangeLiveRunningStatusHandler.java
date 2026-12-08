package com.runiverse.running_session.application.running.command.status;

import com.runiverse.running_session.application.running.common.LiveRunningStatusChanger;
import com.runiverse.running_session.application.running.port.in.ChangeLiveRunningStatusUsecase;
import com.runiverse.running_session.domain.common.vo.UserId;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// DB를 보지 않는다 — 끝난 참가자의 늦은 변경은 FINISHED가 막는다. Redis만 쓰므로 트랜잭션 경계도 두지 않는다.
// 일시정지의 콤보 끊기 표시는 콤보 단계에서 더한다(메인 ChangeLiveRunningStatusHandler)
@Component
@RequiredArgsConstructor
public class ChangeLiveRunningStatusHandler implements ChangeLiveRunningStatusUsecase {

    private final LiveRunningStatusChanger liveRunningStatusChanger;

    @Override
    public void handle(ChangeLiveRunningStatusCommand command) {
        liveRunningStatusChanger.change(command.runningRoomId(), new UserId(command.userId()),
                command.targetDistanceMeters(), command.status());
    }
}
