package com.runiverse.running_session.support;

import com.runiverse.running_session.application.running.port.out.RunningConnection;

import java.time.Instant;

// 연결표 · 갈아타기 테스트용 연결 — 닫힌 횟수만 센다
public final class FakeRunningConnection implements RunningConnection {

    private final String id;
    private final Instant registeredAt;
    private int supersededCloses;

    public FakeRunningConnection(String id, Instant registeredAt) {
        this.id = id;
        this.registeredAt = registeredAt;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public Instant registeredAt() {
        return registeredAt;
    }

    @Override
    public void closeSuperseded() {
        supersededCloses++;
    }

    public int supersededCloses() {
        return supersededCloses;
    }
}
