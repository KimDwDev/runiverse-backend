package com.runiverse.running_session.infrastructure.redis.running;

import com.runiverse.running_session.application.running.exception.RunningTrackUnavailableException;
import com.runiverse.running_session.application.running.port.out.AppendRunningTrackPort;
import com.runiverse.running_session.application.running.port.out.TrackPoint;
import com.runiverse.running_session.domain.common.vo.UserId;
import com.runiverse.running_session.infrastructure.metrics.running.RunningStateMeter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static com.runiverse.running_session.infrastructure.metrics.running.RunningStatePhase.RUNNING;
import static com.runiverse.running_session.infrastructure.metrics.running.RunningStateStore.REDIS;
import static com.runiverse.running_session.infrastructure.metrics.running.RunningStateTarget.TRACK;

// 메인과 같은 스크립트 · 저장 형식이다 — 끝내기가 원본을 S3에 올릴 때 같은 형식을 읽는다.
// 키만 세션 접두어 아래 둔다(D-118 1). 읽기 · 지우기는 끝내기 단계에서 더한다
@Slf4j
@Component
@RequiredArgsConstructor
public class RunningTrackRedisAdapter implements AppendRunningTrackPort {

    // 순번마다 비트 한 칸으로 중복을 판정한다 - 커서와 달리 뒤늦게 온 좌표도 자기 자리에 들어간다.
    // SETBIT은 이전 비트를 돌려주므로 0이면 처음 보는 순번이다
    private static final RedisScript<Long> APPEND = RedisScript.of("""
            local max = tonumber(ARGV[2])
            local fresh = {}
            for i = 3, #ARGV, 2 do
                local sequence = tonumber(ARGV[i])
                -- 비트맵은 offset만큼 메모리를 잡는다 - 상한 밖 순번 하나가 러닝당 수백 MB를 문다
                if sequence >= 0 and sequence <= max
                        and redis.call('SETBIT', KEYS[2], sequence, 1) == 0 then
                    fresh[#fresh + 1] = ARGV[i + 1]
                end
            end
            if #fresh == 0 then
                return 0
            end
            redis.call('XADD', KEYS[1], '*', 'points', '[' .. table.concat(fresh, ',') .. ']')
            redis.call('EXPIRE', KEYS[1], ARGV[1])
            redis.call('EXPIRE', KEYS[2], ARGV[1])
            return #fresh
            """, Long.class);
    private final StringRedisTemplate redisTemplate;
    private final RunningTrackProperties properties;
    private final RunningStateMeter stateMeter;

    @Override
    public int append(Long runningRoomId, UserId userId, List<TrackPoint> points) {
        List<String> args = new ArrayList<>(points.size() * 2 + 2);
        args.add(String.valueOf(properties.ttl().toSeconds()));
        args.add(String.valueOf(TrackPoint.MAX_SEQUENCE));
        // 정확성은 순번별 판정이 책임진다 - 정렬은 저장 순서를 순번 순서에 맞춰
        // 끝내기의 읽기 정렬을 거의 공짜로 만들기 위한 것이다
        points.stream()
                .sorted(Comparator.comparingLong(TrackPoint::sequence))
                .forEach(point -> {
                    args.add(String.valueOf(point.sequence()));
                    args.add(compact(point));
                });
        try {
            Long appended = stateMeter.write(REDIS, TRACK, RUNNING, runningRoomId, () -> redisTemplate.execute(
                    APPEND,
                    List.of(trackKey(runningRoomId, userId), seenKey(runningRoomId, userId)),
                    args.toArray()));
            return appended == null ? 0 : appended.intValue();
        } catch (RuntimeException e) {
            // 이 배치는 못 담았지만 원본은 클라 로컬 트랙에 남아 있다.
            // 재연결하면 처음 sequence부터 다시 오므로 러닝을 끊지 않고 통지만 한다
            log.error("[러닝] 트랙 저장 실패: Redis 오류 - roomId={}, userId={}", runningRoomId, userId.value(), e);
            throw new RunningTrackUnavailableException();
        }
    }

    // 필드명을 빼고 배열로 적는다 - 좌표 하나가 230B에서 60B가 된다.
    // 좌표는 소수점 5자리(약 1m)로 자른다: GPS 실측 오차가 수 m라 그 아래는 노이즈고,
    // route_polyline도 precision 5라 다운샘플 때 정밀도가 어긋나지 않는다
    private String compact(TrackPoint point) {
        return String.format(
                Locale.ROOT,
                "[%d,%.5f,%.5f,%s,%.1f,%s,%s,%s,%s,%d,%d]",
                point.sequence(),
                point.latitude(),
                point.longitude(),
                nullable(point.altitudeMeters(), "%.1f"),
                point.accuracyMeters(),
                nullable(point.speedMetersPerSecond(), "%.2f"),
                nullable(point.headingDegrees(), "%.1f"),
                nullable(point.cadenceSpm(), "%d"),
                nullable(point.currentPaceSecondsPerKm(), "%d"),
                point.recordedAt().atZone(ZoneId.systemDefault()).toEpochSecond(),
                point.pauseSegment());
    }

    // 못 잰 값은 JSON null로 적어 자리를 지킨다 — 배열이라 칸을 비우면 뒤가 밀린다.
    // %.2f에 null을 넘기면 "null"이 정밀도에 잘려 "nu"가 되므로 %s로 받는다
    private static String nullable(Number value, String format) {
        return value == null ? "null" : String.format(Locale.ROOT, format, value);
    }

    private static String trackKey(Long runningRoomId, UserId userId) {
        return RunningTrackKeys.of(runningRoomId, userId);
    }

    // 순번 비트맵 — 순번마다 비트 한 칸
    private static String seenKey(Long runningRoomId, UserId userId) {
        return RunningTrackKeys.of(runningRoomId, userId, "seen");
    }
}
