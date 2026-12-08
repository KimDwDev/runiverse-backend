package com.runiverse.running_session.infrastructure.storage;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

// 메인과 같은 값 이름이다 — 세션은 프로필 사진 보기 주소만 서명해 사용자 자산 버킷만 둔다.
// GPS 원본 트랙 버킷은 끝내기 단계에서 더한다
@ConfigurationProperties(prefix = "storage.s3")
@Validated
public record S3Properties(
        @NotBlank String region,
        @NotBlank String userAssetBucket,   // 프로필 사진 — 앱이 서명 주소로 직접 받는다
        @NotNull Duration viewUrlTtl,
        String accessKeyId,                 // 비우면 기본 자격 증명 체인(IAM 역할)을 쓴다
        String secretAccessKey
) {
}
