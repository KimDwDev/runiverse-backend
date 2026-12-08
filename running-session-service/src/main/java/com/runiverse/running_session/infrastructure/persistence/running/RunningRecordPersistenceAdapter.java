package com.runiverse.running_session.infrastructure.persistence.running;

import com.runiverse.running_session.application.running.port.out.CreateRunningRecordPort;
import com.runiverse.running_session.application.running.port.out.CreatedRunningRecord;
import com.runiverse.running_session.application.running.port.out.ExistsRunningRecordPort;
import com.runiverse.running_session.domain.running.record.RunningRecord;
import com.runiverse.running_session.domain.running.record.RunningSegment;
import com.runiverse.running_session.domain.running.record.RunningSplit;
import com.runiverse.running_session.domain.running.room.vo.RunningRoomId;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

// 러닝 기록 · 경로 조각 · 10m 구간 — 러닝 DB가 정본이다(D-24). 메인 기록 어댑터의 쓰기를 그대로 옮겼다
@Component
@RequiredArgsConstructor
public class RunningRecordPersistenceAdapter implements CreateRunningRecordPort, ExistsRunningRecordPort {

    // 방당 수천 행이라 영속성 컨텍스트를 비워가며 넣는다.
    // hibernate.jdbc.batch_size와 맞춰야 실제로 묶여 나간다
    private static final int BATCH_SIZE = 100;
    private final EntityManager entityManager;

    @Override
    public CreatedRunningRecord create(RunningRecord record) {
        if (!record.isNew()) {
            throw new IllegalStateException("이미 저장된 기록이다 — 기록은 write-once다");
        }
        // 기록이 참조할 방 프록시. 실제 SELECT 없이 FK 값만 쓴다
        RunningRoomJpaEntity room = entityManager.getReference(
                RunningRoomJpaEntity.class, record.getRunningRoomId().value());
        RunningRecordJpaEntity recordEntity = RunningRecordJpaEntity.create(
                room,
                record.getUserId().value(),
                record.getAvgPace().secondsPerKm(),
                record.getTotalDistance().meters(),
                record.getTotalDuration().seconds(),
                record.getAvgCadence().map(cadence -> cadence.stepsPerMinute()).orElse(null),
                record.getTotalElevationGain().map(gain -> gain.meters()).orElse(null),
                record.getTotalCalories().kcal(),
                record.getGpsTrackKey().value(),
                record.getWeatherCode().value(),
                record.getTemperature().celsius(),
                record.getPeriod().startAt(),
                record.getPeriod().endAt());
        // IDENTITY 전략이라 여기서 INSERT가 나가고 ID가 채워진다 — 조각이 이 ID를 참조한다
        entityManager.persist(recordEntity);
        // 조각도 IDENTITY라 persist마다 ID가 채워진다 — 구간이 조각 번호로 이 ID를 찾는다
        Map<Integer, Long> segmentIds = new HashMap<>();
        for (RunningSegment segment : record.getSegments()) {
            RunningSegmentJpaEntity segmentEntity = RunningSegmentJpaEntity.create(
                    recordEntity,
                    segment.getSegmentNumber().value(),
                    segment.getRoutePolyline().value());
            entityManager.persist(segmentEntity);
            segmentIds.put(segment.getSegmentNumber().value(), segmentEntity.getRunningSegmentId());
        }
        int persisted = 0;
        for (RunningSplit split : record.getSplits()) {
            // clear 뒤에도 쓸 수 있게 ID로 프록시를 얻는다 — 같은 ID는 컨텍스트에서 같은 프록시가 돌아온다
            RunningSegmentJpaEntity segment = entityManager.getReference(
                    RunningSegmentJpaEntity.class, segmentIds.get(split.getSegmentNumber().value()));
            entityManager.persist(toEntity(segment, split));
            // 쌓아두면 방 하나에 수천 개가 컨텍스트에 남아 메모리와 flush 비용이 같이 커진다
            if (++persisted % BATCH_SIZE == 0) {
                entityManager.flush();
                entityManager.clear();
            }
        }
        return new CreatedRunningRecord(recordEntity.getRunningRecordId(), segmentIds);
    }

    @Override
    public boolean existsInRoom(RunningRoomId runningRoomId) {
        // uk_running_record_room_user(running_room_id, user_id)를 탄다. 같은 트랜잭션에서 방금 만든 기록도
        // 이 쿼리 앞의 자동 flush로 함께 보인다
        return entityManager.createQuery("""
                        SELECT COUNT(record)
                        FROM RunningRecordJpaEntity record
                        WHERE record.room.runningRoomId = :roomId
                        """, Long.class)
                .setParameter("roomId", runningRoomId.value())
                .getSingleResult() > 0;
    }

    private RunningSplitJpaEntity toEntity(RunningSegmentJpaEntity segment, RunningSplit split) {
        return RunningSplitJpaEntity.create(
                segment,
                split.getSplitNumber().value(),
                split.getAvgPace().secondsPerKm(),
                split.getDistance().meters(),
                split.getDuration().seconds(),
                split.getAvgCadence().map(cadence -> cadence.stepsPerMinute()).orElse(null),
                split.getElevationChange().map(change -> change.meters()).orElse(null),
                split.getCalories().kcal(),
                split.getRouteRange().startIndex(),
                split.getRouteRange().endIndex(),
                split.getPeriod().startAt(),
                split.getPeriod().endAt());
    }
}
