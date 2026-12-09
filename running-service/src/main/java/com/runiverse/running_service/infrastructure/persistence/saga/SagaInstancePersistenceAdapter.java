package com.runiverse.running_service.infrastructure.persistence.saga;

import com.runiverse.running_service.application.saga.port.out.SaveSagaInstancePort;
import com.runiverse.running_service.application.user.port.out.CheckAccountDeletingPort;
import com.runiverse.running_service.domain.common.vo.UserId;
import com.runiverse.running_service.domain.saga.SagaInstance;
import com.runiverse.running_service.domain.saga.vo.SagaState;
import com.runiverse.running_service.domain.saga.vo.SagaType;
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

    // 끝나지 않은 탈퇴 saga가 있으면 탈퇴 처리 중이다 — 부분 유니크 인덱스가 이 조건과 같아 그 인덱스로 찾는다
    @Override
    public boolean isDeleting(UserId userId) {
        return !entityManager.createQuery("""
                        SELECT 1 FROM SagaInstanceJpaEntity s
                        WHERE s.sagaType = :type AND s.targetId = :targetId AND s.state = :state
                        """, Integer.class)
                .setParameter("type", SagaType.ACCOUNT_DELETION)
                .setParameter("targetId", userId.value().toString())
                .setParameter("state", SagaState.PENDING)
                .setMaxResults(1)
                .getResultList()
                .isEmpty();
    }
}
