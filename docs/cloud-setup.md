# 사진·타임랩스 받기 QR 설정

출력을 시작하면 앱이 컬러 사진(8컷 모드는 네 컷을 이어 붙인 한 장 `strip.jpg`, 한 장 모드는 `photo.jpg`)과 타임랩스(`timelapse.mp4`)를 Supabase Storage에 올립니다. 다 올리면 완료 화면에 QR을 띄우고, 손님이 QR을 찍으면 다운로드 페이지(`docs/download/index.html`)에서 둘 다 저장할 수 있습니다.

```
앱 ──(anon 키로 올리기)──> Supabase Storage  booth/sessions/<id>/strip.jpg
                                              booth/sessions/<id>/timelapse.mp4
손님 폰 ──QR──> 다운로드 페이지(?id=<id>) ──(키 없이 읽기)──> 공개 URL
```

- `<id>`는 촬영 한 판마다 새로 만드는 무작위 32자리 16진수입니다. 주소를 짐작해서 다른 사람 사진을 열 수 없습니다.
- 설정이 비어 있으면 앱은 QR 없이 출력만 합니다.

## 1. Supabase 프로젝트와 버킷

9조 프로젝트는 `https://wcbhznmwzpmyhvnqozxc.supabase.co`입니다. 앱 설정과 다운로드 페이지에 기본값으로 들어 있습니다.

1. Supabase 대시보드 › **SQL Editor**에 [`docs/supabase-setup.sql`](supabase-setup.sql)을 붙여 넣고 **Run** 합니다.
   - 공개 버킷 `booth`를 만듭니다(파일당 20MB, JPEG·MP4만).
   - 앱(anon 키)이 `sessions/` 아래에 **올리기만** 할 수 있게 합니다. 목록 보기, 덮어쓰기, 지우기는 열지 않습니다.
2. **Project Settings › API Keys**에서 **anon public 키**(`eyJ…`로 시작, 또는 새 형식 `sb_publishable_…`)를 복사해 둡니다.

## 2. 다운로드 페이지 (GitHub Pages)

앱 저장소는 비공개라, 페이지만 **공개 저장소 [yongho2157/posebooth-download](https://github.com/yongho2157/posebooth-download)**에 올려 GitHub Pages로 엽니다.

- 주소: `https://yongho2157.github.io/posebooth-download/` (앱 기본값). id 없이 열면 "사진을 찾을 수 없어요"가 나오는 게 정상입니다.
- 원본은 이 저장소의 `docs/download/index.html`입니다. 페이지를 고치면 그 파일을 공개 저장소의 `index.html`로 복사해 올립니다(키나 코드는 들어 있지 않습니다).
- `SUPABASE_URL`은 9조 프로젝트로 맞춰 두었습니다. 버킷 이름을 바꿨다면 `BUCKET`도 바꿉니다.

## 3. 앱 설정

설정 화면(오른쪽 위 모서리 길게 누르기) › **사진 받기 QR (Supabase)**에 넣습니다.

| 칸 | 값 |
|---|---|
| Supabase 주소 | `https://wcbhznmwzpmyhvnqozxc.supabase.co` (기본값) |
| anon 키 | `sb_publishable_gaF8…` (기본값, 공개용 키) |
| 버킷 | `booth` |
| 다운로드 페이지 주소 | `https://yongho2157.github.io/posebooth-download/` (기본값) |

네 칸 모두 9조 값이 **기본으로 들어 있어서 따로 넣을 것이 없습니다**(`CloudSettings` 기본값). 다른 프로젝트를 쓰려면 이 화면에서 바꾸면 되고, 바꾼 값은 패드의 `settings.properties`에 저장됩니다. 칸을 비우면 다시 기본값을 씁니다.

기본으로 넣은 키는 **공개용(publishable) 키**라 앱에 들어가도 됩니다. `service_role`이나 `sb_secret_…` 키는 모든 권한을 가진 관리자 키라 절대 앱이나 저장소에 넣지 마세요.

## 4. 확인

1. 한 판 찍고 출력합니다. 인쇄하는 동안 올리고, 완료 화면에 QR이 뜹니다.
2. 설정 화면의 "마지막 업로드"가 `READY`인지, 로그의 `UPLOAD` 줄이 `ok=1`인지 봅니다(`ms`는 걸린 시간, `bytes`는 올린 크기).
3. 폰으로 QR을 찍어 사진과 영상이 보이는지 확인합니다.

`FAILED`면 대부분 버킷 정책(1-1의 SQL)이 없거나 키가 틀린 경우입니다. 부스에 인터넷이 안 되면 QR 없이 "지금은 QR을 만들지 못했어요"가 나옵니다.

## 용량과 정리

- 한 판에 사진 약 1MB + 타임랩스 2~4MB입니다. 무료 플랜 저장 공간(1GB)으로 200판 넘게 쓸 수 있습니다.
- 자동 삭제는 아직 없습니다. 행사가 끝나면 Storage에서 `sessions` 폴더를 지우면 됩니다.

## 알아둘 점

- 공개용 키는 앱 안에 있어서, 키를 가진 사람은 `sessions/`에 JPEG·MP4를 올릴 수 있습니다. 정책상 목록 보기, 덮어쓰기, 지우기는 막혀 있어서 남의 사진을 찾거나 바꿀 수는 없습니다(2026-11-30에 실제로 확인: 덮어쓰기·폴더 밖 올리기·지우기 403, 목록은 빈 결과, 다른 파일 형식 415). 수업 프로젝트로는 충분하지만, 실제 서비스라면 서버에서 서명된 업로드 URL을 발급하는 방식으로 바꿔야 합니다.
- 완료 화면은 손님이 "완료"를 누를 때까지 떠 있습니다. 펌웨어 쪽 동작은 `docs/firmware-print-progress.md`의 "완료 화면 시간"을 참고하세요.
