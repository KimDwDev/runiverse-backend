package com.runiverse.running_session.infrastructure.persistence.scheduling;

import com.runiverse.running_session.application.scheduling.port.out.ScheduleJobPort;
import com.runiverse.running_session.domain.scheduling.vo.ScheduledJobType;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

// 예약 행 — 같은 (종류, 대상, 시각)이 이미 있으면 넣지 않는다(uk_scheduled_job).
// 충돌을 예외로 받으면 부르는 트랜잭션(방 확정)이 깨져 ON CONFLICT로 넘긴다
@Component
@RequiredArgsConstructor
public class ScheduledJobPersistenceAdapter implements ScheduleJobPort {

    private static final String INSERT_IF_ABSENT = """
            INSERT INTO scheduled_jobs (job_type, target_id, execute_at, is_sent, created_at)
            VALUES (:jobType, :targetId, :executeAt, false, :now)
            ON CONFLICT ON CONSTRAINT uk_scheduled_job DO NOTHING
            """;

    private final EntityManager entityManager;

    @Override
    public void schedule(ScheduledJobType type, Long targetId, LocalDateTime executeAt) {
        entityManager.createNativeQuery(INSERT_IF_ABSENT)
                .setParameter("jobType", type.name())
                .setParameter("targetId", targetId.toString())
                .setParameter("executeAt", executeAt)
                .setParameter("now", LocalDateTime.now())
                .executeUpdate();
    }
}
