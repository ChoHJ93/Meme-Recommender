# 짤추천 (Meme Recommender)

내가 모은 짤을, 방금 쓴 말에 맞춰 추천해 주는 Android 키보드.

한글·영문·숫자·기호를 입력하는 쿼티 키보드이고, 입력한 글에서 태그를 찾아 맞는 짤을 키 위쪽 줄에 보여 준다.
짤을 누르면 채팅창에 넣는다. 삼성 키보드와의 비교는 [docs/samsung-keyboard-analysis.md](docs/samsung-keyboard-analysis.md)에 있다.

## 구성

| 모듈 | 내용 |
| --- | --- |
| `matching` | Android 의존성 없는 순수 Kotlin. 글 정규화, 태그 매칭 규칙, 감정·상황 사전, 키워드 추출, 한글 조합(`hangul`) |
| `app` | 라이브러리 앱(Compose)과 키보드(`ime/`), 이미지 등록(`data/`), 기기 내 자동 태깅(`tagging/`) |

- 최소 Android 9(API 28), 대상 API 36.
- 인터넷 권한이 없다. 입력한 글과 이미지는 기기 밖으로 나갈 수 없다. 키 진동을 위해 `VIBRATE` 권한을 쓴다.
- 키보드는 별도 프로세스(`:ime`)에서 짤 자료를 읽기만 하고 키보드 설정과 최근 이모지·고정 클립보드·단축어만 DB에 쓴다. 짤 사용 기록은 `usage.log`에 적어 앱이 병합한다.

## 빌드와 설치

Android Studio로 폴더를 열거나 명령줄에서 빌드한다.

```
gradlew :matching:test :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`gradle.properties`의 `org.gradle.java.home`은 Android Studio에 포함된 JDK 경로를 가리킨다.

## 추천 규칙

- 커서 앞 50자만 본다.
- 3음절 이상 태그는 어디서든, 2음절 태그는 어절 시작에서만, 1음절 태그는 어절 전체일 때만 맞는다.
- 끝 위치가 가장 늦은 태그의 짤부터 보여 준다.
- 같은 태그 안에서는 직접 단 태그, 상황 태그, 글자 태그 순이고 그다음 많이 쓴 순이다.
- 파일명에서 나온 태그는 검색에만 쓴다.
