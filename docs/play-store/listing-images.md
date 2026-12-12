# PetWorld STORE-03 — Google Play 이미지 검증·업로드 안전화

## 대상 및 준비 상태

- 저장소: `hebi10/PetWorld`, 패키지: `com.haebi.petworld`, 등록정보 언어: `ko-KR`
- 실제 등록 자산: `assets/play-store/ko-KR/`의 `play-icon.png` 1장, `feature-graphic.png` 1장, `01-home.png` ~ `08-backup.png` 8장 (총 10개).
- `play-icon-dark-preview.png`는 비교용 이미지이며 Google Play 업로드 목록에서 제외합니다.
- STORE-01 `manifest.json`, STORE-02 `screenshots-manifest.json`의 SHA-256·파일 크기·출처·순서를 검증합니다. 원본 에뮬레이터 화면을 AI로 합성하지 않습니다.
- 아이콘·대표 이미지는 별도 변경 요청이 없는 한 그대로 둡니다. 실제 사용자 기록이나 사진을 예시로 쓰지 않습니다.

## 검증 방식

```bash
python3 -m unittest discover -s scripts/play/tests -p 'test_listing_images.py' -v
python3 scripts/play/listing_images.py --mode check --report output/petworld-listing-check.json
```

- 모든 PNG의 원본 바이트 SHA-256, 메타데이터와 파일 크기, PNG 서명/청크 CRC/zlib 데이터/필터, 지정된 해상도·색상 모드를 확인합니다.
- 앱 아이콘은 512×512 RGBA, 실제 알파 값은 모두 불투명(255), 1MiB 이하를 강제합니다.
- 대표 이미지는 1024×500 RGB, 설명 이미지 8장은 1350×2400 RGB, 알파 없는 PNG를 강제합니다.
- 8장 이미지의 순서, Android 캡처 원본 파일명, Source SHA 및 GitHub Actions 실행 정보를 기존 메타데이터와 비교합니다.
- 등록 대상이 아닌 추가 PNG, 중복 이미지, 패키지·언어 불일치가 발견되면 즉시 실패합니다.
- 외부 의존성(Pillow 등)은 추가하지 않습니다. 테스트는 가짜 Play API를 사용하며 네트워크·실제 Google 자격증명이 필요하지 않습니다.

## 화면별 점검

원본은 최종 QA에서 생성한 API 35 Pixel 6의 라이트 모드 화면입니다. `petworld-actual-ui-light-dark` 산출물의 실행 번호, SHA, artifact ID, SHA-256과 계측 로그를 대조합니다. 후보 이미지를 만들 때 원본 화면 안의 UI와 글자를 수정하지 않습니다.

| 순서 | 캡처 | 검토 항목 |
| --- | --- | --- |
| 01 | S03-home | 선택한 반려동물, 오늘의 돌봄, 미기록과 0 구분 |
| 02 | S05-quick-record-sheet | 다섯 기록 유형과 취소 동작 |
| 03 | S06-food-form | 제공량과 섭취량, 저장 대상 |
| 04 | S08-elimination-form | 소변·대변 선택, 관찰 사진 |
| 05 | S11-record-list | 날짜 구분, 기록별 시각과 유형, 첨부 표시 |
| 06 | S18-health | 최근 체중과 직전 측정 대비 변화 |
| 07 | S14-statistics | 선택 기간의 시작값·변화량, 세로축 눈금과 단위 |
| 08 | S31-backup-password-dialog | 백업 암호 안내, 민감한 실제 입력값이 없는지 확인 |

## 검증과 등록

[이미지 검증 작업](../../.github/workflows/play-listing-images.yml)은 PR 또는 수동 `check`에서 기존 10개 파일과 출처를 검사합니다. 검증 결과는 Play 게시 상태와 별도로 기록합니다.

업로드는 최종 QA 이후 별도 승인을 받은 main의 수동 `upload`에 한합니다. OPS-01·OPS-06 승인, 배치 ID, 최신 main SHA와 확인 문구가 모두 일치해야 합니다. PR, 커밋 마커 또는 자동 CI만으로 업로드할 수 없습니다.

Play 편집 시 한국어 아이콘, 대표 이미지와 휴대전화 설명 이미지에 한정합니다. 변경 후에는 API에서 개수·순서·해시를 재조회하고 Console에서 실제 노출을 확인합니다. 결과가 불명확할 때는 편집 상태를 먼저 확인합니다. 앱 바이너리와 테스트 트랙은 별도 승인 절차를 따릅니다.
