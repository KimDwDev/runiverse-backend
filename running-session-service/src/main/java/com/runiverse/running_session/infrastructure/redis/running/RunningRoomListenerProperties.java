package com.runiverse.running_session.infrastructure.redis.running;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

// 메인과 같은 값 이름이다. 큰 줄(진행 · 콤보)의 값은 그 메시지와 함께 더한다(M3 3-3)
@ConfigurationProperties(prefix = "running-room-listener")
@Validated
public record RunningRoomListenerProperties(
        // 다시 오지 않는 메시지(SUPERSEDE · FINISHED) 줄의 스레드 수 — 러너당 몇 번이라 작게 둔다(D-87)
        @NotNull @Positive Integer controlThreads,
        // 그 줄의 대기 수 — 넘치면 옛 소켓이 남으니 넉넉히 비어 있게 둔다
        @NotNull @Positive Integer controlQueueCapacity
) {
}
