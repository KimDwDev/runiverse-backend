package com.runiverse.e2e.running;

import com.runiverse.e2e.E2eTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

// 메인 아웃박스 → Debezium → Kafka → 세션 구독 → 러닝 DB 한 바퀴(M2).
// run-e2e.sh가 엔진 스위치를 SESSION으로 켜고 커넥터가 RUNNING인 것까지 확인한 뒤 돈다
@DisplayName("배포 이미지 대상 방 확정 · 사용자 변경 CDC E2E 테스트")
class RoomConfirmedCdcE2eTest extends E2eTestSupport {

    // 커넥터 poll · Kafka 전달 · 세션 처리까지 — 평소 1~2초, CI 러너가 느릴 때를 넉넉히 덮는다
    private static final Duration ARRIVAL_TIMEOUT = Duration.ofSeconds(60);
    private static final Duration POLL_INTERVAL = Duration.ofMillis(500);

    @Test
    @DisplayName("혼자 달리기 방을 만들면 세션 DB에 같은 번호의 방과 참가자가 생긴다")
    void soloRoomReachesSession() {
        // given
        TestUser user = signUpAndOnboard();

        // when - 혼자 달리기는 만드는 순간이 곧 확정이다
        Response opened = post("/running-rooms/solo", Map.of(), user.accessToken());
        assertThat(opened.status()).isEqualTo(201);
        long runningRoomId = opened.number("runningRoomId");

        // then - 세션은 메인이 매긴 방 번호를 그대로 키로 쓴다
        List<String> room = awaitRunningDb("""
                SELECT type, status, max_player_count, current_player_count,
                       matching_closed_at IS NULL, force_finish_at IS NULL, target_distance IS NULL
                FROM running_rooms WHERE running_room_id = %d
                """.formatted(runningRoomId), rows -> !rows.isEmpty());
        assertThat(room).containsExactly("SOLO|MATCHED|1|1|t|t|t");

        List<String> players = queryRunningDbSql("""
                SELECT user_id, nickname, weight_kg, profile_image_key IS NULL
                FROM running_players WHERE running_room_id = %d
                """.formatted(runningRoomId));
        assertThat(players).containsExactly("%s|%s|68.5|t".formatted(user.userId(), user.nickname()));
    }

    @Test
    @DisplayName("확정된 방에 있는 동안 닉네임을 바꾸면 세션의 참가자 사본도 바뀐다")
    void nicknameChangeReachesSession() {
        // given - 방 확정이 세션에 닿은 뒤에 바꾼다. 두 토픽 사이에는 순서가 없다(D-97)
        TestUser user = signUpAndOnboard();
        long runningRoomId = post("/running-rooms/solo", Map.of(), user.accessToken()).number("runningRoomId");
        String playerNickname = "SELECT nickname FROM running_players WHERE running_room_id = %d"
                .formatted(runningRoomId);
        awaitRunningDb(playerNickname, rows -> !rows.isEmpty());

        // when
        String newNickname = uniqueNickname();
        assertThat(patch("/users/me/nickname", Map.of("nickname", newNickname), user.accessToken()).status())
                .isEqualTo(200);

        // then
        assertThat(awaitRunningDb(playerNickname, rows -> rows.equals(List.of(newNickname))))
                .containsExactly(newNickname);
    }

    // 조건을 만족할 때까지 다시 읽는다 — 끝까지 못 만나면 마지막 결과로 단언이 실패한다
    private List<String> awaitRunningDb(String sql, Predicate<List<String>> condition) {
        long deadline = System.nanoTime() + ARRIVAL_TIMEOUT.toNanos();
        List<String> rows = queryRunningDbSql(sql);
        while (!condition.test(rows) && System.nanoTime() < deadline) {
            try {
                Thread.sleep(POLL_INTERVAL.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("기다리는 중 중단되었습니다", e);
            }
            rows = queryRunningDbSql(sql);
        }
        return rows;
    }
}
