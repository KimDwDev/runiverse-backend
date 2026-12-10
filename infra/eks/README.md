# EKS 배포 — 실행 순서

운영 VPC에 EKS를 만들고 지금 ALB에 붙여 트래픽을 조금씩 옮긴다. 설계는 [docs/msa/eks.md](../../docs/msa/eks.md), 이 폴더는 그중 12-12에 필요한 것만 담았다(Terraform · Argo CD · KEDA · 카나리 · 세션 두 워크로드는 뺐다).

> 계정 번호 · 주소 · 비밀값은 적지 않는다. `<…>`는 실행할 때 채운다.

## 0. 먼저 끝나 있어야 할 것

- 운영 DB에 [../db/main-msa-prepare.sql](../db/main-msa-prepare.sql)(`env=prod`), 운영 Kafka에 `prod.user.changed` 토픽과 Debezium 쓰기 권한 — **main 머지 전에**. 운영은 `JPA_DDL=validate`라 빠지면 새 인스턴스가 뜨지 않는다
- main 머지 → 지금 ASG에 새 코드 배포 성공. EKS는 같은 이미지를 쓴다
- 엔진 스위치는 `LEGACY`

## 1. 클러스터 (약 15분)

```bash
export ACCOUNT_ID=<…> VPC_ID=<…> SUBNET_B=<사설 2b> SUBNET_C=<사설 2c> ADMIN_CIDR=<작업 PC IP>/32
envsubst < cluster.yaml | eksctl create cluster -f -
CLUSTER_SG=$(aws eks describe-cluster --name runiverse --query cluster.resourcesVpcConfig.clusterSecurityGroupId --output text)
```

메인 RDS(5432) · Redis(6379) · Kafka(9092) 보안 그룹에 `CLUSTER_SG`에서 오는 길을 하나씩 더한다(규칙 추가만, 기존 규칙은 그대로).

```bash
aws ec2 authorize-security-group-ingress --group-id <보안 그룹> --protocol tcp --port <포트> --source-group "$CLUSTER_SG"
```

## 2. 메인

```bash
export MAIN_IMAGE=$(aws ssm get-parameter --name /runiverse/deploy/DEPLOY_IMAGE_URI --query Parameter.Value --output text)
kubectl create namespace runiverse
./secrets.sh main-api
envsubst '$MAIN_IMAGE' < main-api.yaml | kubectl apply -f -
kubectl -n runiverse rollout status deploy/main-api --timeout 10m
```

## 3. 세션

러닝 DB(`runiverse_running_session`)에 [../db/running-db-schema.sql](../db/running-db-schema.sql) → `running-db-extra.sql` → [../db/running-db-accounts.sql](../db/running-db-accounts.sql)을 돌리고 5432를 `CLUSTER_SG`에 연다. `/runiverse/deploy-session/`에 `DATABASE_URL` · `DATABASE_USERNAME` · `DATABASE_PASSWORD` · `REDIS_PASSWORD`(새로 만든 값) · `KAFKA_SASL_USERNAME` · `KAFKA_SASL_PASSWORD` · `JPA_DDL=validate` · `SQL_INIT_MODE=never`를 넣는다(비밀번호는 SecureString). `envsubst`에는 바꿀 이름을 꼭 적는다 — 안 적으면 세션 Redis 비밀번호 자리가 빈 값이 된다. 세션 이미지는 ECR `runiverse/running-session`에 올린다.

```bash
export SESSION_IMAGE=<ECR 주소>/runiverse/running-session:<태그>
./secrets.sh running-session
envsubst '$SESSION_IMAGE' < session.yaml | kubectl apply -f -
kubectl -n runiverse rollout status deploy/running-session --timeout 10m
```

## 4. ALB에 붙이기 — 아직 트래픽 0

```bash
export ALB_SG=<운영 ALB 보안 그룹>
export TARGET_GROUP_ARN=$(aws elbv2 create-target-group --name tg-runiverse-main-eks --protocol HTTP --port 8080 \
  --vpc-id "$VPC_ID" --target-type ip --health-check-path /api/v1/actuator/health/readiness \
  --health-check-interval-seconds 10 --healthy-threshold-count 2 --tags Key=eks:eks-cluster-name,Value=runiverse \
  --query 'TargetGroups[0].TargetGroupArn' --output text)
aws elbv2 modify-target-group-attributes --target-group-arn "$TARGET_GROUP_ARN" \
  --attributes Key=deregistration_delay.timeout_seconds,Value=45
envsubst < ingress.yaml | kubectl apply -f -
./weight.sh 0        # 규칙에 걸려야 ALB가 상태 검사를 시작한다
aws elbv2 describe-target-health --target-group-arn "$TARGET_GROUP_ARN" --query 'TargetHealthDescriptions[].TargetHealth.State'
```

파드 두 개가 `healthy`여야 다음으로 간다.

## 5. 옮기기 · 되돌리기

[weight.sh](weight.sh)가 HTTPS 기본 규칙의 비율만 바꾼다. 10 → 50 → 100 순서로, 단계마다 5xx와 앱 로그를 10분 본다.

```bash
./weight.sh 10
./weight.sh 0    # 되돌리기 — 바로 지금 ASG로 돌아간다
```

- 러닝 시간(18–22시)과 달리는 사람이 있을 때는 바꾸지 않는다. 이미 열린 WebSocket · SSE는 끊기지 않고 새 연결부터 옮겨 간다.
- 옮긴 뒤에도 ASG는 켜 둔다 — 되돌릴 자리다.

## 6. 동작 확인

로그인 → 닉네임 변경 → 매칭 신청 · 취소 → 혼자 달리기 시작 · 끝내기 → 기록 보기. 커넥터가 `RUNNING`인지도 본다.

로그는 `kubectl -n runiverse logs deploy/main-api`로 본다 — Kibana · Prometheus에는 아직 붙이지 않았다.
