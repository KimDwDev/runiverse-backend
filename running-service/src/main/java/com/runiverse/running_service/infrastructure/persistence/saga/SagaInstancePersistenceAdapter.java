package com.runiverse.running_service.infrastructure.persistence.saga;

import com.runiverse.running_service.application.saga.port.out.SaveSagaInstancePort;
import com.runiverse.running_service.application.user.port.out.CheckAccountDeletingPort;
import com.runiverse.running_service.domain.common.vo.UserId;
import com.runiverse.running_service.domain.saga.SagaInstance;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SagaInstancePersistenceAdapter implements SaveSagaInstancePort, CheckAccountDeletingPort {

    private final EntityManager entityManager;

    @Override
    public void save(SagaInstance sagaInstance) {
        entityManager.persist(SagaInstanceJpaEntity.from(sagaInstance));
    }

    // 끝나지 않은 탈퇴 saga가 있으면 탈퇴 처리 중이다. 종류 · 상태를 리터럴로 써야 부분 유니크 인덱스(WHERE state = 'PENDING')를
    // 탄다 — 파라미터로 넘기면 범용 실행 계획이 인덱스 조건을 증명하지 못한다(erd 「6. 인덱스」 running_players.(status, start_at))
    @Override
    public boolean isDeleting(UserId userId) {
        return !entityManager.createNativeQuery("""
                        SELECT 1 FROM saga_instances
                        WHERE saga_type = 'ACCOUNT_DELETION' AND target_id = :targetId AND state = 'PENDING'
                        LIMIT 1
                        """)
                .setParameter("targetId", userId.value().toString())
                .getResultList()
                .isEmpty();
    }
}
