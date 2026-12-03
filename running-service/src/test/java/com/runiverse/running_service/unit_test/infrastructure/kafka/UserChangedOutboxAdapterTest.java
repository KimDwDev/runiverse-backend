package com.runiverse.running_service.unit_test.infrastructure.kafka;

import com.runiverse.running_service.domain.common.vo.UserId;
import com.runiverse.running_service.infrastructure.kafka.KafkaNamingProperties;
import com.runiverse.running_service.infrastructure.kafka.KafkaNamingProperties.Env;
import com.runiverse.running_service.infrastructure.kafka.outbox.OutboxEventJpaEntity;
import com.runiverse.running_service.infrastructure.kafka.outbox.OutboxEventJpaEntity.AggregateType;
import com.runiverse.running_service.infrastructure.kafka.outbox.OutboxEventWriter;
import com.runiverse.running_service.infrastructure.kafka.outbox.UserChangedOutboxAdapter;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("사용자 변경 아웃박스 어댑터 단위 테스트")
class UserChangedOutboxAdapterTest {

    private static final UUID USER_ID = UUID.fromString("01a0f2d4-6180-7000-8000-446655440015");

    @Mock
    private EntityManager entityManager;

    private UserChangedOutboxAdapter adapter;

    @BeforeEach
    void setUp() {
        adapter = new UserChangedOutboxAdapter(
                new OutboxEventWriter(entityManager, new KafkaNamingProperties(Env.TEST)));
    }

    @Test
    @DisplayName("사용자 ID를 key로 user.changed 토픽에 쓴다")
    void writesToUserTopic() {
        // when
        adapter.publishChanged(new UserId(USER_ID), "새닉네임", "profiles/a.jpg");

        // then
        OutboxEventJpaEntity event = persisted();
        assertThat(event.getTopic()).isEqualTo("test.user.changed");
        assertThat(event.getAggregateType()).isEqualTo(AggregateType.USER);
        assertThat(event.getAggregateId()).isEqualTo(USER_ID.toString());
    }

    @Test
    @DisplayName("본문은 api-spec 14-2 모양이다 — 세션 리스너가 읽는 키 이름 그대로")
    void payloadShape() {
        // when
        adapter.publishChanged(new UserId(USER_ID), "새닉네임", "profiles/a.jpg");

        // then
        Map<String, Object> payload = persisted().getPayload();
        assertThat(payload).containsKeys("schema_version", "event_type", "user_id", "deleted", "profile",
                "changed_at");
        assertThat(payload.get("schema_version")).isEqualTo(1);
        assertThat(payload.get("event_type")).isEqualTo("USER_CHANGED");
        assertThat(payload.get("user_id")).isEqualTo(USER_ID.toString());
        assertThat(payload.get("deleted")).isEqualTo(false);
        assertThat(payload.get("profile"))
                .isEqualTo(Map.of("nickname", "새닉네임", "profile_image_key", "profiles/a.jpg"));
        assertThat((String) payload.get("changed_at")).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}[+-]\\d{2}:\\d{2}");
    }

    @Test
    @DisplayName("사진이 없으면 profile_image_key 키를 빼지 않고 null로 싣는다")
    void keepsNullImageKey() {
        // when
        adapter.publishChanged(new UserId(USER_ID), "새닉네임", null);

        // then
        @SuppressWarnings("unchecked")
        Map<String, Object> profile = (Map<String, Object>) persisted().getPayload().get("profile");
        assertThat(profile).containsEntry("profile_image_key", null);
    }

    private OutboxEventJpaEntity persisted() {
        ArgumentCaptor<OutboxEventJpaEntity> captor = ArgumentCaptor.forClass(OutboxEventJpaEntity.class);
        verify(entityManager).persist(captor.capture());
        return captor.getValue();
    }
}
