package com.runiverse.running_session.unit_test.running.presentation;

import com.runiverse.running_session.application.running.command.changeprofile.ChangePlayerProfileCommand;
import com.runiverse.running_session.application.running.port.in.ChangePlayerProfileUsecase;
import com.runiverse.running_session.presentation.running.kafka.UserChangedListener;
import com.runiverse.running_session.presentation.running.kafka.UserChangedMessageMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@DisplayName("사용자 변경 이벤트 리스너 단위 테스트")
class UserChangedListenerTest {

    private static final String TOPIC = "test.user.changed";
    private static final String EVENT_ID = "01a1ee0f-4fee-7741-a7b1-7eeb86bb369f";
    private static final String USER_ID = "01a0f2d4-6180-7000-8000-446655440015";

    private static final String CHANGED = """
            {
              "schema_version": 1,
              "event_type": "USER_CHANGED",
              "user_id": "01a0f2d4-6180-7000-8000-446655440015",
              "deleted": false,
              "profile": { "nickname": "새닉네임", "profile_image_key": null },
              "changed_at": "2026-12-05T18:52:03+09:00"
            }
            """;

    private static final String DELETED = """
            {
              "schema_version": 1,
              "event_type": "USER_CHANGED",
              "user_id": "01a0f2d4-6180-7000-8000-446655440015",
              "deleted": true,
              "profile": null,
              "changed_at": "2026-12-05T18:52:03+09:00"
            }
            """;

    @Mock
    private ChangePlayerProfileUsecase usecase;

    private UserChangedListener listener;

    @BeforeEach
    void setUp() {
        listener = new UserChangedListener(new UserChangedMessageMapper(JsonMapper.builder().build()), usecase);
    }

    @Test
    @DisplayName("프로필 변경을 Command로 옮겨 usecase를 부른다")
    void handlesProfileChange() {
        // when
        listener.onMessage(record(USER_ID, CHANGED, EVENT_ID));

        // then
        verify(usecase).handle(new ChangePlayerProfileCommand(TOPIC, EVENT_ID, UUID.fromString(USER_ID), false,
                "새닉네임", null, CHANGED));
    }

    @Test
    @DisplayName("탈퇴 끝은 프로필 없이 넘긴다")
    void handlesDeletion() {
        // when
        listener.onMessage(record(USER_ID, DELETED, EVENT_ID));

        // then
        verify(usecase).handle(new ChangePlayerProfileCommand(TOPIC, EVENT_ID, UUID.fromString(USER_ID), true,
                null, null, DELETED));
    }

    @Test
    @DisplayName("헤더 id가 없으면 건너뛴다 — 예외로 올리지 않는다")
    void skipsMissingEventId() {
        // when
        listener.onMessage(record(USER_ID, CHANGED, null));

        // then
        verifyNoInteractions(usecase);
    }

    @Test
    @DisplayName("본문의 사용자와 Kafka key가 다르면 건너뛴다")
    void skipsKeyMismatch() {
        // when
        listener.onMessage(record("01a1ee0f-4fee-7d58-a7b2-925ef4d37f36", CHANGED, EVENT_ID));

        // then
        verifyNoInteractions(usecase);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "not-json",
            "null",
            "{\"schema_version\":2,\"event_type\":\"USER_CHANGED\","
                    + "\"user_id\":\"01a0f2d4-6180-7000-8000-446655440015\",\"deleted\":true}",
            "{\"schema_version\":1,\"event_type\":\"USER_CHANGED\","
                    + "\"user_id\":\"01a0f2d4-6180-7000-8000-446655440015\"}",
            "{\"schema_version\":1,\"event_type\":\"USER_CHANGED\","
                    + "\"user_id\":\"01a0f2d4-6180-7000-8000-446655440015\",\"deleted\":false,\"profile\":null}"
    })
    @DisplayName("본문 형식 · 모르는 버전 · deleted 없음 · 탈퇴가 아닌데 프로필 없음은 건너뛴다")
    void skipsContractViolations(String body) {
        // when
        listener.onMessage(record(USER_ID, body, EVENT_ID));

        // then
        verifyNoInteractions(usecase);
    }

    private static ConsumerRecord<String, String> record(String key, String body, String eventId) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 3L, key, body);
        if (eventId != null) {
            record.headers().add("id", eventId.getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }
}
