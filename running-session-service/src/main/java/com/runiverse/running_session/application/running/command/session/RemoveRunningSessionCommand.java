package com.runiverse.running_session.application.running.command.session;

import com.runiverse.running_session.application.running.port.out.RunningConnection;

import java.util.UUID;

// connection은 RUNNING_START 전에 끊긴 연결이면 null이다 — 등록된 적이 없어 뺄 것이 없다
public record RemoveRunningSessionCommand(UUID userId, RunningConnection connection) {
}
