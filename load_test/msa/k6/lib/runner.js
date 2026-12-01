// 러너 하나 = 소켓 하나 (v2, D-95). VU 하나가 러너 하나다.
// 옛 하네스(load_test/k6/running.js)의 token · ids · track을 고치지 않고 불러 쓴다.
// 다른 점:
//   - 앱 IP 여럿에 VU 번호로 나눠 붙는다 — 같은 방 러너가 두 인스턴스에 갈라진다(ALB 없음)
//   - 자리 역할(서 있기 · 일시정지 · 의도한 재연결)이 없다 — 모두 그냥 달린다
//   - 배치 RTT를 보낸 순서대로 짝짓고, 짝이 오지 않은 배치를 '빠짐'으로 센다
//   - 끝내기를 앱처럼 다시 보내고, 성공을 세 정의로 센다(PREREG 「실행 규칙」 8, `K-SC9-4`)
//   - 정해진 시각에 끊고 다시 붙는 탐침을 지원한다(`K-SC10-2`)
//
// 시나리오가 runRunner(cfg)를 부른다. cfg:
//   userIndex     시드 사용자 번호(ids.js 규칙)
//   runId         시드 run_id
//   lane          steady | finisher | probe — 지표 태그
//   phaseAt(ms)   그 시각의 창 이름을 돌려준다 — 지표 태그(판정 창으로 자르는 데 쓴다)
//   startAtMs     연결을 여는 시각
//   finishAtMs    RUNNING_FINISH를 보낼 시각, null이면 끝내지 않고 endAtMs에 닫는다
//   endAtMs       끝내지 않는 러너가 연결을 닫는 시각
//   reconnectAtMs 끊고 다시 붙을 시각 목록(탐침), 없으면 []
//   jwtSecret     토큰 서명 비밀값

import ws from 'k6/ws';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';
import { mintAccessToken } from '../../../k6/lib/token.js';
import { roomIdOf, userIdOf } from '../../../k6/lib/ids.js';
import { createTrack, nextPoint } from '../../../k6/lib/track.js';

// 앱 주소 — 쉼표로 여럿. B2는 세션 주소만 준다
const APP_HOSTS = (__ENV.APP_HOSTS || 'localhost:8080').split(',').map((h) => h.trim()).filter(Boolean);
const WS_PATH = __ENV.WS_PATH || '/api/v1/ws/running';
// 시드한 app_versions 행의 최소 버전 이상이어야 한다 — 낮으면 403, 행이 없으면 500
const APP_VERSION_HEADERS = {
  'X-App-Platform': __ENV.APP_PLATFORM || 'ANDROID',
  'X-App-Version': __ENV.APP_VERSION || '1.2.0',
};

const BATCH_SECONDS = 10;
// 짝이 이 시간 안에 오지 않으면 그 배치는 '빠짐'이다 — 10초를 넘는 느린 응답도 RTT로 잰다
const MISS_AFTER_MS = Number(__ENV.MISS_AFTER_MS || 30000);
// 끝내기 다시 보내기: 첫 전송 뒤 15초 기다리고, 그 뒤 2 · 4 · 8 · 16초 간격. 60초까지 성공으로 센다
const FINISH_FIRST_WAIT_MS = 15000;
const FINISH_BACKOFF_MS = [2000, 4000, 8000, 16000];
const FINISH_GIVE_UP_MS = 60000;
// 끝내기 중 ERROR를 받으면 15초를 기다리지 않고 다음 간격에 다시 보낸다
const FINISH_RETRY_CODES = ['INTERNAL_SERVER_ERROR', 'RUNNING_TRACK_UNAVAILABLE'];
// 서버가 끊었을 때 앱처럼 다시 붙는 간격과 최대 횟수(탐침의 의도한 끊김은 세지 않는다)
const RECONNECT_GAP_SECONDS = 3;
const MAX_UNEXPECTED_RECONNECTS = 5;

const handshakeStatus = new Counter('v2_handshake_status');
const startRtt = new Trend('v2_start_rtt', true);
const startFailed = new Counter('v2_start_failed');
const batchRtt = new Trend('v2_batch_rtt', true);
const batchSent = new Counter('v2_batch_sent');
const batchMissed = new Counter('v2_batch_missed');
const wsErrors = new Counter('v2_ws_errors');
const unexpectedClose = new Counter('v2_unexpected_close');
const earlyFinish = new Counter('v2_early_finish');
const finishAckMs = new Trend('v2_finish_ack_ms', true);
const finishWithin10s = new Rate('v2_finish_within_10s');
const finishRun14 = new Rate('v2_finish_run14');
const finishWithin60s = new Rate('v2_finish_within_60s');
const finishAttempts = new Counter('v2_finish_attempts');
const finishFailCause = new Counter('v2_finish_fail');
// ack를 받은 끝내기 러너 — user 태그는 여기에만 단다(끝내기 러너 수만큼). 무결성 출력과 맞춰 I1(ack_without_record)을 낸다
const finishAcked = new Counter('v2_finish_acked');

export function hostFor(userIndex) {
  return APP_HOSTS[userIndex % APP_HOSTS.length];
}

function send(socket, event, data) {
  socket.send(JSON.stringify({ event, data }));
}

function tags(runner, now) {
  return { lane: runner.lane, phase: runner.phaseAt(now), host: runner.host };
}

// 보낸 배치를 줄에 넣는다 — 진행 알림에는 sequence가 없어 순서로만 짝짓는다
function flush(socket, runner) {
  if (runner.buffer.length === 0) {
    return;
  }
  const now = Date.now();
  send(socket, 'RUNNING_LOCATION_UPDATE', { locations: runner.buffer });
  runner.lastBatch = runner.buffer;
  runner.buffer = [];
  runner.pending.push(now);
  batchSent.add(1, tags(runner, now));
}

// 오래 짝이 없는 배치를 '빠짐'으로 거둔다 — 버려진 알림이 다음 짝을 밀어 RTT를 부풀리지 않게
function expireMissing(runner, now) {
  while (runner.pending.length > 0 && now - runner.pending[0] > MISS_AFTER_MS) {
    const sentAt = runner.pending.shift();
    batchMissed.add(1, tags(runner, sentAt));
  }
}

function sendFinish(socket, runner, now) {
  flush(socket, runner);
  const f = runner.finish;
  if (f.firstSentAt === null) {
    f.firstSentAt = now;
  } else {
    f.retried = true;
  }
  f.attempts += 1;
  finishAttempts.add(1, tags(runner, f.firstSentAt));
  send(socket, 'RUNNING_FINISH', { forced: true });
  // 다음 다시 보내기 시각
  const step = f.attempts === 1
    ? FINISH_FIRST_WAIT_MS
    : FINISH_BACKOFF_MS[Math.min(f.attempts - 2, FINISH_BACKOFF_MS.length - 1)];
  f.nextAt = now + step;
}

// 끝내기 결과를 한 번만 기록한다 — 세 정의를 같은 표본에서 낸다
function recordFinish(runner, ok, cause) {
  const f = runner.finish;
  if (f.recorded) {
    return;
  }
  f.recorded = true;
  const t = tags(runner, f.firstSentAt);
  const elapsed = f.ackAt === null ? null : f.ackAt - f.firstSentAt;
  finishWithin60s.add(ok, t);
  finishWithin10s.add(ok && elapsed <= 10000, t);
  // run 14 정의: 다시 보내지 않고, ERROR 없이, 30초 안에 ack
  finishRun14.add(ok && !f.retried && f.lastError === null && elapsed <= 30000, t);
  if (ok) {
    finishAckMs.add(elapsed, t);
    finishAcked.add(1, { ...t, user: runner.userId });
  } else {
    finishFailCause.add(1, { ...t, cause });
  }
}

function tick(socket, runner, connection) {
  const now = Date.now();
  expireMissing(runner, now);
  if (!connection.started) {
    return;
  }
  const f = runner.finish;
  if (f.firstSentAt !== null) {
    if (f.ackAt !== null) {
      return;
    }
    if (now - f.firstSentAt > FINISH_GIVE_UP_MS) {
      recordFinish(runner, false, f.lastError || 'TIMEOUT');
      runner.done = true;
      socket.close();
      return;
    }
    if (now >= f.nextAt) {
      sendFinish(socket, runner, now);
    }
    return;
  }
  if (runner.finishAtMs !== null && now >= runner.finishAtMs) {
    sendFinish(socket, runner, now);
    return;
  }
  if (runner.finishAtMs === null && now >= runner.endAtMs) {
    flush(socket, runner);
    runner.done = true;
    socket.close();
    return;
  }
  if (runner.reconnectAtMs.length > 0 && now >= runner.reconnectAtMs[0]) {
    runner.reconnectAtMs.shift();
    flush(socket, runner);
    runner.intentionalClose = true;
    socket.close();
    return;
  }
  runner.buffer.push(nextPoint(runner.track, now, false));
}

function onMessage(socket, runner, connection, raw) {
  const message = JSON.parse(raw);
  const now = Date.now();
  switch (message.event) {
    case 'RUNNING_STARTED':
      if (!connection.started) {
        startRtt.add(now - connection.startSentAt, tags(runner, connection.startSentAt));
        connection.started = true;
        // 다시 붙은 직후 마지막 배치를 다시 보낸다 — 서버가 sequence로 거른다
        if (connection.resend && runner.lastBatch.length > 0) {
          send(socket, 'RUNNING_LOCATION_UPDATE', { locations: runner.lastBatch });
        }
      }
      break;
    case 'RUNNING_PROGRESS_UPDATED':
      if (message.data.userId === runner.userId && message.data.status === 'RUNNING'
          && runner.pending.length > 0) {
        const sentAt = runner.pending.shift();
        batchRtt.add(now - sentAt, tags(runner, sentAt));
      }
      break;
    case 'RUNNING_FINISHED':
      if (runner.finish.firstSentAt === null) {
        // 목표 42,195 m라 끝내기 전에 오면 시드가 틀렸다 — 스모크에서 0이어야 한다
        earlyFinish.add(1, tags(runner, now));
        runner.done = true;
      } else if (runner.finish.ackAt === null) {
        runner.finish.ackAt = now;
        recordFinish(runner, true, null);
        runner.done = true;
      }
      // 바로 끊으면 방 브로드캐스트가 닫힌 소켓에 부딪혀 서버에 전송 WARN이 쌓인다
      socket.setTimeout(() => socket.close(), 1000);
      break;
    case 'ERROR': {
      const code = message.data.code;
      wsErrors.add(1, { ...tags(runner, now), code, source: message.data.sourceType || '' });
      if (!connection.started) {
        startFailed.add(1, { ...tags(runner, connection.startSentAt), code });
        // 시작이 거절되면 보낼 것이 없다 — 닫고 바깥 루프가 다시 붙는다
        socket.close();
        break;
      }
      const f = runner.finish;
      if (f.firstSentAt !== null && f.ackAt === null && FINISH_RETRY_CODES.includes(code)) {
        f.lastError = code;
        f.nextAt = Math.min(f.nextAt, now + FINISH_BACKOFF_MS[0]);
      }
      break;
    }
    default:
      break;
  }
}

function connect(runner, resend) {
  const connection = { started: false, startSentAt: null, resend };
  // 끊긴 사이의 짝은 오지 않는다 — 서버 쪽 끊김이면 남은 줄을 '빠짐'으로 거둔다.
  // 탐침이 일부러 끊었으면 세지 않고 버린다 — 끊기 직전에 보낸 배치는 짝이 올 틈이 없어 매번 하나씩 빠짐이 된다
  if (!runner.intentionalClose) {
    runner.pending.forEach((sentAt) => batchMissed.add(1, tags(runner, sentAt)));
  }
  runner.pending = [];
  runner.intentionalClose = false;
  const url = `ws://${runner.host}${WS_PATH}`;
  const params = { headers: { Authorization: `Bearer ${runner.token}`, ...APP_VERSION_HEADERS } };

  const connectAt = Date.now();
  const response = ws.connect(url, params, (socket) => {
    socket.on('open', () => {
      connection.startSentAt = Date.now();
      // 성공한 핸드셰이크는 연 순간의 창에 센다 — ws.connect는 소켓이 닫힐 때 돌아온다
      handshakeStatus.add(1, { ...tags(runner, connection.startSentAt), code: '101' });
      send(socket, 'RUNNING_START', { runningRoomId: runner.roomId });
      socket.setInterval(() => tick(socket, runner, connection), 1000);
      socket.setInterval(() => {
        if (connection.started && runner.finish.firstSentAt === null) {
          flush(socket, runner);
        }
      }, BATCH_SECONDS * 1000);
    });
    socket.on('message', (raw) => onMessage(socket, runner, connection, raw));
    socket.on('error', (e) => {
      wsErrors.add(1, { ...tags(runner, Date.now()), code: 'SOCKET_ERROR', source: '' });
      console.error(`[${runner.userId}] 소켓 오류 - ${e.error()}`);
    });
  });

  // 실패한 핸드셰이크는 바로 돌아온다 — 연결을 시도한 시각의 창에 센다
  const status = response ? response.status : 0;
  if (status !== 101) {
    handshakeStatus.add(1, { ...tags(runner, connectAt), code: String(status) });
  }
  check(response, { 'WS 핸드셰이크 101': (r) => r && r.status === 101 });
}

export function runRunner(cfg) {
  const userId = userIdOf(cfg.userIndex);
  const runner = {
    userId,
    host: hostFor(cfg.userIndex),
    roomId: roomIdOf(cfg.runId, cfg.userIndex),
    lane: cfg.lane,
    phaseAt: cfg.phaseAt,
    token: mintAccessToken(cfg.jwtSecret, userId),
    track: createTrack(Math.floor(cfg.userIndex / 4), cfg.userIndex % 4),
    finishAtMs: cfg.finishAtMs,
    endAtMs: cfg.endAtMs,
    reconnectAtMs: [...(cfg.reconnectAtMs || [])],
    buffer: [],
    lastBatch: [],
    pending: [],
    intentionalClose: false,
    done: false,
    finish: {
      firstSentAt: null, nextAt: null, ackAt: null, attempts: 0,
      retried: false, lastError: null, recorded: false,
    },
  };

  const waitMs = cfg.startAtMs - Date.now();
  if (waitMs > 0) {
    sleep(waitMs / 1000);
  }

  let unexpected = 0;
  connect(runner, false);
  while (!runner.done) {
    if (runner.intentionalClose) {
      // 탐침의 의도한 끊김 — 앱처럼 바로 다시 붙는다
      connect(runner, true);
      continue;
    }
    unexpectedClose.add(1, tags(runner, Date.now()));
    unexpected += 1;
    if (unexpected > MAX_UNEXPECTED_RECONNECTS) {
      console.error(`[${userId}] 재연결 ${MAX_UNEXPECTED_RECONNECTS}회 초과 — 포기합니다`);
      if (runner.finish.firstSentAt !== null && !runner.finish.recorded) {
        recordFinish(runner, false, 'DISCONNECTED');
      }
      break;
    }
    sleep(RECONNECT_GAP_SECONDS);
    connect(runner, true);
  }
}
