# 검색 실험 서버 실행 설정

## MySQL

MySQL EC2의 실행 설정은 `mysql.compose.yaml`로 관리한다. 검색 백엔드를 배포할 때는 이미 준비된 MySQL에 연결한다.

| 항목 | 설정 |
|---|---|
| 이미지 | 공식 MySQL 8.4.13 · linux/amd64 · 다이제스트 고정 |
| 데이터 | EBS `/srv/mysql` 아래의 `data/` → 컨테이너 `/var/lib/mysql` |
| DB · 앱 계정 | 기본값은 모두 `community_search` · `DB_NAME`, `DB_USERNAME`으로 변경 가능 |
| 접속 | MySQL EC2의 사설 IP:3306 · 보안 그룹에서 백엔드만 허용 |
| 비밀번호 | Parameter Store에서 준비할 파일을 Compose secrets로 전달 |
| 초기 테이블 | 백엔드 시작 시 Flyway가 생성 |

### 실행 전에 필요한 것

Terraform의 초기 설정이 끝나 Docker·Compose가 설치되고 `/srv/mysql`이 EBS 마운트 지점이어야 한다. 서버 최초 부팅 시 Terraform의 초기 설정이 Parameter Store에서 값을 읽어 아래 파일을 준비한다. 서버 생성 전에 파라미터 등록을 마쳐야 한다.

| Parameter Store 이름 | 서버의 파일 경로 |
|---|---|
| `/community/search/db/password` | `/var/lib/community-search/mysql/db-password` |
| `/community/search/mysql/root-password` | `/var/lib/community-search/mysql/root-password` |

비밀번호 파일은 root 소유·권한 `600`으로 준비하고, 보관 디렉터리는 root만 접근하도록 권한 `700`을 사용한다. 파일은 재부팅 후에도 유지되는 서버 루트 볼륨의 `/var/lib/community-search/mysql/`에 보관하고 Git에 저장하지 않는다. 최초 조회·저장은 서버 초기 설정에 연결했다. 재부팅마다 조회하지 않는다.

### MySQL 실행 설정을 반영할 때

MySQL 실행 설정을 변경할 때는 아래 순서로 적용한다.

1. 버전 관리된 Compose 파일을 MySQL 서버에 전달한다.
2. EBS 마운트와 비밀번호 파일을 확인하고 `/srv/mysql/data` 디렉터리를 준비한다.
3. `MYSQL_BIND_IP`에 MySQL 사설 IP를, `MYSQL_PASSWORD_FILE`·`MYSQL_ROOT_PASSWORD_FILE`에 위 파일 경로를 전달한다.
4. Compose 설정 검증 후 `up --detach --wait`로 변경을 적용하고 DB 준비 완료를 확인한다.

사전 확인과 실행 단계가 성공하면 다음 단계로 진행한다. MySQL 설정이 바뀔 때 이 절차를 사용한다. 실제 앱 계정의 `SELECT 1` 성공 여부는 Compose 헬스체크에서 확인한다.

### #104 FULLTEXT 인덱스와 검색 전환

2026-12-04 결정으로 앱 검색에서 LIKE 분기와 모드 설정을 제거했다.
검색어가 있으면 항상 FULLTEXT + 1글자 ngram + 불리언 모드를 사용한다.
검색어가 없으면 기존 일반 게시글 목록을 조회한다. `SEARCH_NGRAM_TOKEN_SIZE=1`만 허용한다.

적용 순서는 다음과 같다. 여기의 절차는 코드 준비 내용이며 실행 완료 기록이 아니다.

1. 기존 데이터·인덱스·서버 설정과 백업·복구 경로를 확인한다.
2. 백엔드 배포 전에 MySQL 서버의 `mysql.compose.yaml`을 반영해 ngram 크기 1과
   `--innodb-ft-enable-stopword=OFF`를 적용한다. 실제 변수를 확인한다.
   백엔드 CD는 MySQL Compose를 자동 갱신하지 않으므로 별도 반영이 필요하다.
3. 백엔드 runtime env의 `SEARCH_NGRAM_TOKEN_SIZE=1`을 확인하고 새 코드를 배포한다.
   `SEARCH_MODE`는 더 이상 사용하지 않는다. search 프로필의 Flyway가 시작 과정에서
   V2를 실행해 `idx_posts_search(title, content)`를 생성한다.
   V1이나 이미 적용된 마이그레이션은 수정하지 않는다.
4. 인덱스 생성 시간·용량·Flyway 성공 여부·글 건수를 확인한다. 긴 DDL은 기존 CD의
   컨테이너 대기 시간(현재 150초)을 넘길 수 있으므로 배포 전에 소요 시간과 대기 정책을 확인한다.
   실패 시 반복 배포로 DDL을 강제 재실행하지 않는다.
5. 앱은 시작 시 MySQL ngram 변수·불용어 OFF·FULLTEXT 컬럼 구성을 검사하며,
   불일치하면 시작을 중단한다. 서버의 MySQL에서 읽기 전용 쿼리를 직접 실행해 기존 글 ID의 결과를 검증하고,
   로그인·제목/본문 교차 일치·한 글자 검색·최신순·커서 페이지를 확인한다.
   프론트는 한 글자 검색 허용·특수문자 금지 규칙으로 즉시 검사하고 백엔드도 같은 문자 검사를 수행한다.
   입력 규칙 조회 API는 사용하지 않는다.
6. 프론트 연동과 검색 품질 확인을 마친 뒤 부하 시험한다.

특수문자 정책은 **문자·숫자만 허용, 공백은 검색어 구분자로 사용**하는 것이다.
`+`, `-`, `"`, `*`, `%`, `_` 등은 안내 후 422로 거절하며, 검색 조건에서 몰래 제거하지 않는다.
각 검색어가 1글자 이상이면 허용한다. ‘골’ 및 ‘김민재 골’을 모두 지원하며 공백 입력은 일반 목록이다.
프론트 검사를 우회한 API 요청에도 같은 검증이 적용된다.

향후 ngram 크기를 바꾸어야 한다면 부하와 앱 요청을 멈추고 MySQL 시작 설정 변경·재시작 후
FULLTEXT 인덱스를 새 크기로 재생성해야 한다. 서버 변수만 바꾸고 기존 인덱스를 재사용하면 안 된다.
백엔드의 `SEARCH_NGRAM_TOKEN_SIZE`도 맞춘 뒤 재생성하고 같은 품질 확인을 반복한다.
시작 검사는 현재 변수·컬럼을 확인할 뿐, 인덱스가 어느 크기로 생성됐는지 증명하지는 못하므로
재생성 기록과 검증 결과를 남긴다. 재생성은 별도 실험 절차로 관리하며 V2를 고쳐 재실행하지 않는다.

LIKE 기준 재측정이나 앱 복구가 필요하면 기존 LIKE 구현이 있는 이전 코드·이미지를 사용한다.
현재 코드에는 모드 전환이 없다. 이전 앱 배포는 DB 마이그레이션 롤백이나 데이터 복구가 아니다.

### 초기화와 재시작

최초 배포와 실행 설정 변경은 Compose를 실행해 반영한다. 이후 컨테이너 종료·서버 재부팅에 따른 자동 재시작은 Compose의 `restart: unless-stopped`가 담당한다. 별도 MySQL 재시작 스크립트나 서비스는 만들지 않는다. 직접 중지한 컨테이너는 자동으로 다시 시작하지 않는다.

MySQL EC2의 초기 설정에서 Docker 서비스에 `/srv/mysql` 마운트 의존성과 마운트 확인을 추가한다. 재부팅 시 EBS가 마운트된 뒤 Docker가 시작돼야 기존 데이터로 컨테이너를 올릴 수 있다.

데이터 디렉터리가 비어 있는 최초 실행에서만 공식 이미지가 DB와 앱 계정을 생성한다. 앱 계정에는 해당 DB의 권한이 주어져 Flyway도 같은 계정으로 실행할 수 있다. root 계정은 컨테이너 내부 관리용으로 사용한다.

기존 데이터가 있으면 그대로 사용한다. 비밀번호 파일이나 DB 이름을 바꿔도 기존 계정·DB를 자동으로 변경하지 않으므로, 계정 변경은 별도 SQL로 적용한다. 데이터 재초기화를 위해 `/srv/mysql/data`를 삭제하지 않는다.

상태와 로그는 비밀번호를 출력하지 않고 확인한다.

```bash
sudo docker ps --all --filter label=com.docker.compose.project=community-search-mysql
sudo docker logs --tail 100 community-search-mysql
```

위 명령은 Compose 파일을 읽지 않고 컨테이너 상태와 로그를 조회한다.

### 참고

- [공식 MySQL 이미지의 초기화·비밀번호 파일 설정](https://hub.docker.com/_/mysql)
- [Docker Compose의 바인드 마운트·헬스체크 설정](https://docs.docker.com/reference/compose-file/services/)
- [Docker 컨테이너 자동 재시작 정책](https://docs.docker.com/engine/containers/start-containers-automatically/)

## 백엔드와 Nginx

백엔드 EC2에서는 `backend.compose.yaml`과 `nginx/default.conf`를 함께 사용한다. 외부에는 Nginx의 80·443번 포트를 열고, 백엔드의 8080번 포트는 Docker 내부 네트워크에서 사용한다.

`HTTPS 요청 → Nginx:443 → backend:8080 → MySQL EC2 사설 IP:3306`

기존 `/posts`, `/auth`, `/users`, `/health` 경로를 그대로 전달한다. Nginx에는 응답 캐시를 사용하지 않고 전체 처리 시간과 백엔드 응답 시간을 기록한다. 백엔드 컨테이너 IP가 바뀌면 Docker DNS를 통해 다시 조회한다.

### 같은 주소에서 프론트 제공하기

Nginx는 `/`에서 프론트 화면을 제공하고 `/api/` 요청은 앞부분을 제거해 백엔드로 전달한다. 예를 들어 브라우저가 `/api/posts?size=10`을 호출하면 백엔드는 `/posts?size=10`을 받는다. 프론트가 불러오는 `/config.js`는 Nginx에서 제공한다.

프론트 저장소의 검토한 커밋에서 아래 공개 파일만 추려, 백엔드 EC2의 `backend.compose.yaml` 옆 `frontend/`에 배치한다. 저장소 전체나 환경 파일을 웹 디렉터리에 복사하지 않는다.

```bash
git archive --format=tar -o /tmp/community-search-frontend.tar HEAD html css js component public requests utils favicon.ico
```

아카이브를 `frontend/`에 풀고 기존 실행 명령에서 `-f backend.compose.yaml -f frontend.compose.yaml`을 함께 지정한다. 기본 Compose 파일만 지정해도 백엔드 API와 헬스체크를 검증할 수 있다.

이미지 키는 `/api/images/public/` 아래에서 조회한다. 검색 DB에 등록된 이미지라면 백엔드가 5분 동안 유효한 S3 URL로 안내한다. 버킷은 비공개로 유지하며 기존 이미지 업로드 방식은 그대로 사용한다.



`backend.env.example`은 비밀값을 제외한 설정 예시다. 실제 파일은 서버에 `backend.runtime.env`로 준비하고, MySQL 사설 IP와 필요한 프론트 출처를 반영한다. 실제 실행 파일은 Git에서 제외한다.

| Compose에 전달할 변수 | 용도 |
|---|---|
| `BACKEND_IMAGE` | ECR 이미지의 고유 태그 또는 다이제스트를 포함한 주소 |
| `BACKEND_ENV_FILE` | 서버의 `backend.runtime.env` 절대 경로 |
| `BACKEND_DB_PASSWORD_FILE` | `/var/lib/community-search/backend/db-password` |
| `BACKEND_JWT_SECRET_FILE` | `/var/lib/community-search/backend/jwt-secret` |

서버 최초 부팅 시 DB 비밀번호는 `/community/search/db/password`, JWT 키는 `/community/search/backend/jwt-secret`에서 읽어 위 파일로 저장한다. 서버 생성 전에 두 값을 등록해야 한다.

백엔드는 UID·GID `10001`의 앱 계정으로 실행한다. 두 비밀값 파일은 서버에서 소유자 `root`, 그룹 `10001`, 권한 `640`으로 준비하고, 보관 디렉터리는 root 소유·권한 `700`을 사용한다. Compose가 파일을 `/run/secrets/DB_PASSWORD`, `/run/secrets/JWT_SECRET`에 마운트하고 Spring Boot가 `configtree:`로 읽는다. 비밀번호와 JWT 키를 일반 환경설정 파일에 적지 않는다.

### 고정 IP에서 HTTPS 제공하기

1. Terraform으로 Elastic IP와 443번 인바운드 규칙을 적용한다. Terraform의 `backend.public_ip`를 서버 실행 환경의 `SEARCH_PUBLIC_IP`로 설정한다.
2. 백엔드 EC2에서 `/var/www/letsencrypt`를 준비하고 기본 Compose와 프론트 오버레이로 HTTP Nginx를 시작한다. `/.well-known/acme-challenge/`가 외부에서 접근 가능해야 한다.
3. EC2에서 Certbot 5.4 이상을 설치하고 아래와 같이 IP 인증서를 발급한다. 실제 발급 전에 `--dry-run`을 붙여 HTTP 검증 경로를 확인한다.

```bash
sudo /snap/bin/certbot certonly --non-interactive --agree-tos --register-unsafely-without-email \
  --preferred-profile shortlived --webroot -w /var/www/letsencrypt \
  --cert-name community-search --ip-address "$SEARCH_PUBLIC_IP"
```

4. `nginx/https.conf.template`의 `__SEARCH_PUBLIC_IP__`를 실제 고정 IP로 치환해 `/var/lib/community-search/nginx/https.conf`에 저장한다. `backend.runtime.env`의 `APP_CORS_ALLOWED_ORIGIN`을 고정 IP의 HTTPS 주소로 바꾸고 `APP_COOKIE_SECURE=true`를 추가한다.
5. Compose 실행 시 기존 파일 뒤에 `-f https.compose.yaml`을 붙인다. Nginx는 발급된 인증서를 읽어 443에서 서비스하며 80에서는 HTTP 인증 경로를 제공하고 나머지 요청은 고정 IP의 HTTPS로 안내한다.
6. `nginx/reload-after-renewal.sh`를 `/etc/letsencrypt/renewal-hooks/deploy/community-search-nginx.sh`에 권한 `755`로 설치한다. `snap.certbot.renew.timer`가 활성화되었는지 확인하고 `sudo /snap/bin/certbot renew --cert-name community-search --dry-run --run-deploy-hooks`로 갱신과 Nginx 재로드를 검증한다.

인증서와 키는 EC2의 `/etc/letsencrypt`에 저장된다. Nginx 컨테이너는 갱신된 파일을 읽기 전용으로 마운트하고, 갱신 후 검증을 거쳐 설정을 다시 읽는다.

### 상태 확인과 배포 연결

백엔드 헬스체크는 `/health/ready`에서 DB 연결을 확인한다. Nginx는 최초 Compose 실행 시 백엔드가 준비된 뒤 시작하며, Nginx 헬스체크도 같은 요청을 프록시해 전체 경로를 확인한다. 두 컨테이너 모두 `unless-stopped`로 재시작한다.

### GitHub Actions에서 검색 버전 배포하기

Terraform으로 레포별 CD OIDC 역할과 SSM 문서를 적용한다. 기존 EC2의 HTTPS 배포가 준비되어 있어야 한다.

- 백엔드는 `search-enhancement` push의 CI에서 ECR 이미지 발행에 성공하면 해당 커밋을 배포한다.
- 프론트는 별도 프론트 저장소의 `main` push에서 JavaScript와 정적 파일을 검사한 뒤 해당 커밋을 배포한다.
- EC2가 중지되어 있으면 배포를 건너뛰고 실행 요약에 남긴다. 서버를 켠 뒤 해당 GitHub Actions 실행을 재실행하면 그 커밋을 배포한다.

SSM 문서는 실행 중인 Compose의 설정을 이어받아 새 배포 디렉터리를 만든다. 백엔드 배포는 ECR 다이제스트를 지정하고 현재 프론트를 재사용한다. 프론트 배포는 해당 SHA의 공개 정적 파일을 내려받아 Nginx를 재생성한다. 양쪽 모두 서버의 같은 파일 잠금을 기다린 뒤 현재 실행 버전을 확인하므로, 동시에 요청해도 직전 배포 결과를 이어받는다.

Compose 헬스체크와 서버 내부 HTTPS 검증에 실패하면 이전 컨테이너 구성을 다시 올린다. GitHub 러너도 마지막에 공개 HTTPS 화면과 API를 확인한다. DB 스키마를 바꾸는 버전의 복구 절차는 별도로 검토한다.

- [Spring Boot의 파일 기반 비밀값 설정](https://docs.spring.io/spring-boot/reference/features/external-config.html#features.external-config.files.configtree)
- [Nginx의 백엔드 주소 재조회](https://nginx.org/en/docs/http/ngx_http_upstream_module.html#server)

## Parameter Store 값 등록

실제 비밀값은 사용자가 AWS 콘솔에서 등록한다. 서울 리전 `ap-northeast-2`의 Systems Manager → Parameter Store → 파라미터 생성으로 들어가 아래 3개를 만든다.

| 이름 | 값 |
|---|---|
| `/community/search/db/password` | 백엔드와 MySQL이 함께 사용할 DB 앱 계정 비밀번호 |
| `/community/search/mysql/root-password` | MySQL 내부 관리용 root 비밀번호 |
| `/community/search/backend/jwt-secret` | 토큰 서명용 JWT 키 |

모두 계층 `Standard`, 타입 `SecureString`, KMS 키는 AWS 관리형 `alias/aws/ssm`을 선택한다. 세 값은 서로 다른 난수를 사용한다. 로컬 터미널에서 아래 명령을 세 번 실행해 각 출력값을 서로 다른 파라미터 값으로 넣을 수 있다. 이 명령은 64자의 16진수 문자열을 만든다.

```bash
openssl rand -hex 32
```

값은 채팅·이슈·코드에 붙이지 않는다. JWT 키는 애플리케이션 요구사항상 UTF-8 기준 32바이트 이상이어야 하며, 위 방식의 64자 문자열이면 충족한다. 비밀번호와 JWT 키는 줄바꿈 없이 등록한다.

등록 후 에이전트는 `describe-parameters`로 이름·타입 등 메타데이터만 확인할 수 있다. 실제 복호화 조회는 서버가 자신의 IAM 역할로 수행한다. AWS에 값을 등록하는 작업과 Terraform으로 서버를 생성하는 작업은 별개다.

최초 서버 구성은 모든 필수 값이 있는지 확인한 뒤 파일을 저장한다. 조회에 실패하거나 파라미터가 누락되면 초기 설정을 실패로 처리하고 컨테이너 배포를 진행하지 않는다. 서버 생성 후에는 `cloud-init status --wait`가 성공했는지 확인한다. 이후 비밀값을 변경하는 경우에는 MySQL 계정 변경·앱 재생성 등 실제 적용 절차도 함께 정한다.

- [AWS 콘솔에서 Parameter Store 생성](https://docs.aws.amazon.com/systems-manager/latest/userguide/sysman-paramstore-su-create.html)
- [AWS CLI 복호화 조회](https://docs.aws.amazon.com/cli/latest/reference/ssm/get-parameters.html)


### 2026-12-05 MySQL 설정 반영 기록

검색 MySQL 서버에서 ngram 1·불용어 OFF를 적용하고 healthy·데이터 건수 유지를 확인했다.
서버의 Compose 경로는 `/opt/community-search/mysql/mysql.compose.yaml`이며,
비밀값 없는 실행 환경은 같은 디렉터리의 `mysql.runtime.env`다. 이후 이 구성으로 재실행할 때는
`docker compose --env-file mysql.runtime.env -f mysql.compose.yaml up --detach --wait`를 사용한다.
적용 전 DB 덤프와 이전 Compose는 `/srv/mysql/backups/pre-ngram1-20261205/`에 보관했다.
FULLTEXT 인덱스와 새 앱 코드는 아직 적용하지 않았다.
