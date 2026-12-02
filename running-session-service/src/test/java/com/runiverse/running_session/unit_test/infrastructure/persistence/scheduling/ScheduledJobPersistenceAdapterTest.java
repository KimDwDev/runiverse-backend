package com.runiverse.running_session.unit_test.infrastructure.persistence.scheduling;

import com.runiverse.running_session.domain.scheduling.vo.ScheduledJobType;
import com.runiverse.running_session.infrastructure.persistence.scheduling.ScheduledJobPersistenceAdapter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("예약 저장 어댑터 단위 테스트")
class ScheduledJobPersistenceAdapterTest {

    @Mock
    private EntityManager entityManager;
    @Mock
    private Query query;

    @Test
    @DisplayName("uk_scheduled_job 충돌이면 넘기고, 미실행 예약으로 넣는다 — 대상은 방 번호 문자열이다")
    void insertsIfAbsent() {
        // given
        ScheduledJobPersistenceAdapter adapter = new ScheduledJobPersistenceAdapter(entityManager);
        given(entityManager.createNativeQuery(anyString())).willReturn(query);
        given(query.setParameter(anyString(), any())).willReturn(query);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        LocalDateTime executeAt = LocalDateTime.of(2026, 12, 2, 20, 0);

        // when
        adapter.schedule(ScheduledJobType.RUNNING_START, 125L, executeAt);

        // then
        verify(entityManager).createNativeQuery(sql.capture());
        assertThat(sql.getValue())
                .contains("ON CONFLICT ON CONSTRAINT uk_scheduled_job DO NOTHING")
                .contains("false");
        verify(query).setParameter("jobType", "RUNNING_START");
        verify(query).setParameter("targetId", "125");
        verify(query).setParameter("executeAt", executeAt);
        verify(query).executeUpdate();
    }
}
