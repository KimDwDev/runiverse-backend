package com.runiverse.running_session.application.running.command.session;

import com.runiverse.running_session.application.running.port.in.RemoveRunningSessionUsecase;
import com.runiverse.running_session.application.running.port.out.RunningRoomMembershipPort;
import com.runiverse.running_session.application.running.port.out.RunningSessionPort;
import com.runiverse.running_session.domain.common.vo.UserId;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 끊긴 상태(DISCONNECTED) 알리기는 화면 상태와 함께 더한다(M3 3-3)
@Component
@RequiredArgsConstructor
public class RemoveRunningSessionHandler implements RemoveRunningSessionUsecase {

    private final RunningSessionPort runningSessionPort;
    private final RunningRoomMembershipPort runningRoomMembershipPort;

    @Override
    public void handle(RemoveRunningSessionCommand command) {
        if (command.connection() == null) {
            return;
        }
        UserId userId = new UserId(command.userId());
        // 실제로 내 연결이 빠졌을 때만 명부에서도 뺀다 — 새 연결이 가져간 자리 · 갈아타기가 먼저 뺀 자리는 건드리지 않는다
        if (runningSessionPort.remove(userId, command.connection())) {
            runningRoomMembershipPort.leave(userId);
        }
    }
}
