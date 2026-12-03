-- 메인 DB의 러닝 세션 분리(M2) 준비 — 앱이 기동하며 표를 만든 뒤(create-drop) run-e2e.sh가 돌린다.
-- test · 운영은 같은 일을 손 SQL로 한다(docs/operations/maintenance-checklist.md).
-- 부하 테스트 smoke가 스택을 남겨(KEEP_STACK=1) 다시 돌 때도 넣으므로 다시 돌려도 같다

-- CDC 하트비트 — 엔티티가 없어 JPA가 만들지 않는다(erd 「cdc_heartbeats」). 없으면 메인 커넥터의 heartbeat 쿼리가 실패한다
CREATE TABLE IF NOT EXISTS cdc_heartbeats (
    created_at timestamp NOT NULL
);

-- 엔진 스위치(D-102) — 운영 기본값은 LEGACY(또는 행 없음)다. E2E는 SESSION으로 켜 방 확정이 세션까지 가는지 본다.
-- 메인이 옛 흐름을 건너뛰는 것(D-99)은 M3라, 켜도 다른 E2E는 지금과 같이 돈다
INSERT INTO running_engine_switch (running_engine_switch_id, engine, created_at, updated_at)
VALUES (1, 'SESSION', now() AT TIME ZONE 'Asia/Seoul', now() AT TIME ZONE 'Asia/Seoul')
ON CONFLICT (running_engine_switch_id) DO UPDATE
    SET engine = EXCLUDED.engine, updated_at = EXCLUDED.updated_at;
