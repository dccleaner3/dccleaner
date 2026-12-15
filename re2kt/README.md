# re2kt

`re2j/`(google/re2j 1.8 + dccleaner 고침)를 코틀린 공용 코드로 옮긴 판. 아이폰 유저스크립트(Wasm)가 앱과 같은 정규식 판정을 하려고 쓴다.
앱(안드로이드·PC)은 그대로 `re2j/`(자바)를 쓴다.

- 파일은 자바 파일과 1:1(같은 이름·같은 알고리즘). `re2j/`를 고치면 같은 곳을 여기도 고친다.
- 뺀 것: UTF-8 바이트 입력, 바꾸기·나누기·찾기 목록 API(삭제 판정에 안 쓴다). 머신 재사용은 단일 스레드용.
- `UnicodeTables.kt`·`Characters.kt`는 만든 파일: `tools/GenTables.java`가 `re2j` 표와 JDK 21의 `Character.toLowerCase/toUpperCase`(앱 PC판과 같은 판)를 옮긴다.
  ```
  ./gradlew :re2j:jar
  J=<JDK 21>/bin; D=$(mktemp -d)
  $J/javac -cp re2j/build/libs/re2j.jar -d $D re2kt/tools/GenTables.java
  $J/java -cp $D:re2j/build/libs/re2j.jar com.dccleaner.re2j.GenTables re2kt/src/commonMain/kotlin/com/dccleaner/re2kt/Characters.kt > re2kt/src/commonMain/kotlin/com/dccleaner/re2kt/UnicodeTables.kt
  ```
- `DeletionRules.kt`는 앱 `Re2DeletionRegex.kt` "공유 규칙" 구역의 웹 판.
- 대조 시험: `jvmTest/EngineParityTest`(자바 re2j와 식 2만 개 줄마다·모든 코드 포인트 대소문자 접기), `commonTest`(앱 시험 사례·같은 결과 요약값을 Wasm에서도), 앱 `desktopTest/WebDeletionRegexParityTest`(규칙 층).
