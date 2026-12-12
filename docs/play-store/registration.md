# PetWorld Play 등록 및 Actions

대상은 `hebi10/PetWorld`의 `com.haebi.petworld`입니다. 내부 테스트와 비공개 테스트에 올린 버전은 Play Console의 버전 코드로 구분합니다.

| 항목 | 기준 |
| --- | --- |
| 앱 이름 | PetWorld |
| 최초 버전 | 0.1.0 · versionCode 1 |
| Android | 8.0 이상 · targetSdk 36 |
| 개인정보처리방침 | https://hebi10.github.io/PetWorld/privacy-policy.html |
| 기본 트랙 | 내부 테스트 internal |
| 비공개 테스트 | 사용자 요청 시 이미 완료된 internal 코드만 alpha 승격 |
| 프로덕션 | 지원하지 않음 |

## 검증과 수동 배포

PR과 main의 Android CI는 단위 테스트, Lint, 디버그 빌드를 수행합니다. 병합이나 CI 통과로 Play에 업로드되지 않습니다. 배포 범위는 사용자 승인에 따릅니다.

| 단계 | GitHub Actions | 확인할 결과 |
| --- | --- | --- |
| 최종 Android QA | [final-device-qa.yml](../../.github/workflows/final-device-qa.yml) | 고정한 최신 main SHA의 API 29·35·36, 화면·접근성·키보드·백업·복원 및 최종 판정 |
| 서명 빌드 | [release-build.yml](../../.github/workflows/release-build.yml) | 같은 SHA의 Android CI와 최종 QA 통과 후 승인된 서명 AAB, SHA-256, 매니페스트 보관 |
| 내부 테스트 | [play-internal-release.yml](../../.github/workflows/play-internal-release.yml) | 승인된 기존 빌드의 앱 ID·버전·서명과 해시 대조, internal 제출 후 API 재조회 |
| 비공개 테스트 | [play-closed-release.yml](../../.github/workflows/play-closed-release.yml) | 따로 승인한 internal 완료 버전을 재빌드 없이 alpha로 승격 |
| 스토어 이미지 | [play-listing-images.yml](../../.github/workflows/play-listing-images.yml) | 검증 모드는 오프라인으로 동작합니다. 업로드에는 별도 승인이 필요합니다. |

내부 테스트까지 한 번에 승인한 경우에는 [internal-release-once.yml](../../.github/workflows/internal-release-once.yml)의 OPS-09 경로를 사용합니다. 동일한 배치의 QA·빌드·업로드를 별도 경로와 중복 실행하지 않습니다. 비공개 승격, 스토어 변경, 웹·Firebase 배포 및 정식 출시는 포함되지 않습니다.

### 확인 순서

1. [최신 main](https://github.com/hebi10/PetWorld/commits/main/)과 Actions가 같은 커밋인지 확인합니다. 대기·실패·검사 누락이 있으면 모바일 출시 준비를 완료로 표시하지 않습니다.
2. 버전 코드는 Play에서 사용 중인 코드 및 다른 트랙과 대조합니다. 서명 인증서, 패키지, 해시, 포함된 네이티브 라이브러리의 정렬 검사를 유지합니다.
3. 제출 응답을 잃은 경우 현재 트랙과 편집 상태를 먼저 조회합니다. API 접수, [Console 제공 상태](https://play.google.com/console/u/0/developers/5537932067090246638/app/4974064078220233316/releases/overview), 테스트 기기에서의 설치 확인을 따로 기록합니다.
4. [내부 테스트](https://play.google.com/apps/internaltest/4700395147615803578) 및 [비공개 테스트](https://play.google.com/apps/testing/com.haebi.petworld)에서는 설치한 버전 코드와 기존 데이터 보존 여부를 확인합니다.

## 앱별 환경

`google-play` 환경은 main 브랜치만 허용해야 합니다. 전용 WIF는 저장소 ID·소유자 ID·저장소 이름·main ref·google-play 환경을 모두 제한하며 서비스 계정은 이 앱의 테스트 출시 권한만 사용합니다. 다른 앱의 키나 계정을 사용하지 않습니다.

준비할 공개 구성값은 프로젝트 `hebi-app-release-80847404`(번호 `973619009476`), 전용 계정 `play-petworld@hebi-app-release-80847404.iam.gserviceaccount.com`, WIF 풀 `petworld-github`·공급자 `github-main`입니다. 신뢰 조건은 저장소 ID `1450869477`, 소유자 ID `80847404`, 저장소 이름 `hebi10/PetWorld`, `refs/heads/main`, `google-play` 환경을 모두 제한합니다. 이 값들은 구성 계획이며 실제 생성·권한 등록·인증 성공은 별도 검증합니다.

| 종류 | 이름 |
| --- | --- |
| Secrets | ANDROID_RELEASE_KEYSTORE_BASE64, ANDROID_RELEASE_STORE_PASSWORD, ANDROID_RELEASE_KEY_ALIAS, ANDROID_RELEASE_KEY_PASSWORD, ANDROID_RELEASE_CERT_SHA256 |
| Variables | PLAY_WORKLOAD_IDENTITY_PROVIDER, PLAY_SERVICE_ACCOUNT |
| 실행 중 검증 | PLAY_CONSOLE_INITIALIZED ← 실제 등록 바이너리와 편집 정리 확인 후 step 출력만 전달 |

키가 없거나 인증서가 다르면 중단합니다. workflow 실행 중 새 키를 만들지 않으며 비밀값을 코드·로그·일반 문서에 기록하지 않습니다. 업로드 키의 복구 백업은 소유자 전용 비공개 위치에서 관리합니다.

## 등록 및 정책 확인

현재 main은 인터넷 권한·광고·로그인·결제·분석 SDK 없이 프로필·선택한 사진·접종일·병원 연락처·기록·설정을 기기에 보관합니다. 암호화 백업은 사용자가 직접 파일 위치를 고르는 기능입니다. [계정 및 동기화 개발 후보](https://github.com/hebi10/PetWorld/pull/86)는 현재 등록 문구에서 제외합니다.

앱 생성, Play App Signing 등록, 공개 방침 URL, 연락처, 콘텐츠 등급, 대상 연령, Data Safety, 판매자 상태와 스토어 이미지·문구는 Console의 실제 질문과 현재 기능을 대조해 완료합니다. 내부 전용 Data Safety 예외를 비공개·프로덕션까지 확대 해석하지 않습니다. 무료라는 사실만으로 판매자 여부를 확정하지 않습니다.

## 한국어 스토어 문구 후보

**앱 이름**　PetWorld

**간단한 설명**　반려동물별 식사·음수·배변·활동·체중을 기록하고, 사진과 함께 암호화 백업으로 보관하세요.

### 상세 설명

여러 마리를 돌볼 때 마지막으로 물을 얼마나 마셨는지, 어떤 아이에게 밥을 줬는지 프로필별로 확인하세요. PetWorld는 로그인 없이 사용할 수 있습니다.

- **오늘의 돌봄**　식사, 음수, 배변, 활동, 체중을 빠르게 기록하고 최근 기록을 확인하세요.
- **사진으로 남기는 관찰 기록**　배변 상태와 사진, 메모를 함께 저장하고 날짜별로 찾아보세요.
- **체중 변화**　직전 측정값과 비교하고, 기간별 그래프에서 변화 추이를 살펴보세요.
- **접종과 검진 준비**　다음 접종일, 첫 검진 예약 여부와 동물병원 연락처를 한곳에 적어 두세요.
- **기기 변경**　직접 정한 암호로 백업 파일을 만드세요. 새 기기에서 파일을 선택해 내용을 확인하고 복원할 수 있습니다.

기록은 현재 기기에 저장됩니다. 앱을 삭제하거나 기기를 바꾸기 전에 백업 파일을 안전한 곳에 보관하세요. 백업 암호를 잊으면 복원할 수 없습니다. 복원하면 현재 기록이 백업 내용으로 교체됩니다.

## 검증 상태

이 문서는 구현 기준입니다. 계정·환경 설정, 실제 Google Play 업로드·게시·기기 설치가 완료됐다는 증거로 사용하지 않습니다. 실제 실행 결과는 PR과 Actions의 비밀값 없는 보고서에 기록합니다.
