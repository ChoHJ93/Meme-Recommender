# Meme-Recommender

프로젝트 설명은 [미정]이다. 기획이 정해지면 여기에 적는다.

## 스킬 사용

이 프로젝트의 필수 규칙과 사용자 지시가 모든 스킬의 지침보다 우선한다.

- 코드를 쓰거나 고치거나 리뷰하기 전에 `andrej-karpathy-skills:karpathy-guidelines` 스킬을 불러온다.
- 완료·수정됨·통과를 말하기 전, 그리고 커밋이나 PR 전에 `verification-before-completion` 스킬을 따른다. 검증 명령은 아래와 같다. 실행한 확인과 실행하지 못한 확인을 구분해 보고한다.
  - 단위 테스트와 빌드(컴파일이 타입 검사를 겸한다): `./gradlew :matching:test :app:testDebugUnitTest :app:assembleDebug`
  - `JAVA_HOME`이 없으면 Android Studio의 JBR을 쓴다: `JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"`
  - 린트는 따로 두지 않았다.
  - 키보드 동작은 단위 테스트로 다 볼 수 없다. 화면에서 확인할 것은 `docs/keyboard-dev-plan.md` 5장의 수동 회귀 목록을 따른다.
- `/pstack:poteto-mode`는 사용자가 직접 부를 때만 쓴다.
- `/attention-kind`, `/rundown`, `/spartan`, `/tldr`는 사용자가 부르는 응답 스타일이다. 켜져 있어도 한국어로 답한다.
- `install-anti-slop`은 사용자가 요청할 때만 실행한다. Oxlint 의존성과 린트 규칙을 프로젝트에 추가하기 때문이다. TypeScript 프로젝트에서만 의미가 있다.

## 작업 방식

- 문서와 사용자 대화는 한국어로 한다.
- 커밋은 사용자가 요청할 때만 한다. 푸시와 작업분을 버리는 git 명령은 사용자가 직접 한다.
