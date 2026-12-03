package com.runiverse.running_service.application.user.port.out;

import com.runiverse.running_service.domain.common.vo.UserId;

// 사용자 변경(api-spec 14-2)을 러닝 세션에 알린다 — 부르는 트랜잭션과 함께 커밋된다(아웃박스).
// 바뀐 칸이 아니라 지금 상태 전체(닉네임 · 사진 key)를 싣는다. 사진이 없으면 profileImageKey는 null.
// 탈퇴 끝(deleted)은 탈퇴 saga가 들어올 때(M3) 더한다
public interface PublishUserChangedPort {

    void publishChanged(UserId userId, String nickname, String profileImageKey);
}
