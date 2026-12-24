---
layout: default
title: "기능 총정리 – 반고닉 글 검색·갤창랭킹·방명록·댓글 자동삭제"
description: "디시클리너 기능을 한눈에 정리했어요. 내 글·댓글 일괄 삭제 말고도 디시 반고닉 글 검색, 갤창랭킹 만들기, 방명록 한 번에 보내기, 내 글 광고 댓글 자동삭제까지 Android·iOS·PC에서 무료로 쓸 수 있어요(댓글 자동삭제는 iOS 빼고)."
permalink: /features.html
redirect_from:
  - /daewangcon.html
faq:
  - q: "디시클리너 기능은 어디에 있나요?"
    a: "로그인한 뒤 아래 탭 **더보기**의 **기능** 묶음에 있어요. 댓글 자동 정리, 갤창랭킹, 방명록, 반고닉 글 찾기 순서로 보여요. 갤창랭킹과 반고닉 글 찾기는 로그인 없이 첫 화면에서도 열 수 있어요."
  - q: "이 기능들도 무료인가요?"
    a: "네. 댓글 자동 정리, 갤창랭킹, 방명록, 반고닉 글 찾기 모두 무료예요. 디시클리너에 돈을 내는 기능은 선택형 초고속 삭제뿐이에요. (2Captcha 자동 해결을 쓰면 그 요금은 2Captcha에 따로 내요.)"
  - q: "iPhone에서도 쓸 수 있나요?"
    a: "네. iPhone은 사파리에서 무료로 써요. 무료 앱 Userscripts에 디시클리너를 넣으면 돼요([설치 방법](./iphone.html)). 댓글 자동 정리 말고는 모두 돼요."
---

# 디시클리너 기능 총정리

디시클리너는 **내 디시 글·댓글 삭제**로 시작했지만, 지금은 이런 것도 할 수 있어요.
전부 **무료**고, 앱 아래 탭 **더보기** → **기능**에 모여 있어요.

[디시클리너 무료 다운로드](https://github.com/dccleaner3/dccleaner/releases){: .cta} <span class="platforms">Android · Windows · macOS · [iOS](./iphone.html)</span>

{: .jump}
[🧹 댓글 자동 정리](#comment-auto-delete) [💌 방명록](#guestbook) [📊 갤창랭킹](#ranking) [🔎 반고닉 글 찾기](#user-posts) [한눈에 비교](#compare)

---

## 🧹 댓글 자동 정리 {#comment-auto-delete}

**새로 쓴 내 글의 광고 댓글, 달리는 대로 지워요.**

차단할 단어·사람·디시콘을 넣어 두면, 그 뒤에 쓴 글에 그런 댓글이 달릴 때 자동으로 지워요. 디시 앱이나 웹에서 쓴 글도 돼요.

- 일반 단어 + 정규식(고급)
- Android는 백그라운드에서 계속 동작
- Android · PC (iOS는 안 돼요)

<p align="center">
  <img src="./assets/comment-auto-delete.png" alt="디시 댓글 자동삭제: 차단할 단어를 넣은 디시클리너 댓글 자동 정리 화면" width="280">
</p>

👉 [디시 댓글 자동삭제 설정법 보기](./comment-auto-delete.html)

---

## 💌 방명록 한 번에 보내기 {#guestbook}

**여러 사람의 갤로그 방명록에 같은 글을 한 번에.**

식별코드 목록(또는 목록 링크)과 메시지만 넣으면 한 명씩 차례대로 보내요.

- 갤창랭킹으로 갤러리에서 활동한 사람들의 식별코드를 바로 뽑아요
- 수만 명도 넣을 수 있어요
- 겹치는 식별코드는 한 번만
- 이미 보낸 사람은 자동으로 빼요
- Android · PC · iOS

<p align="center">
  <img src="./assets/guestbook.png" alt="디시 방명록 한 번에 보내기: 식별코드 목록과 메시지를 넣은 디시클리너 방명록 화면" width="280">
</p>

👉 [디시 방명록 한 번에 보내는 법 보기](./guestbook.html)

---

## 📊 갤창랭킹 {#ranking}

**우리 갤 갤창, 누군지 순위로 보여 드려요.**

갤러리 주소만 넣으면 일간·주간·월간·연간 단위로 **활동시간·글·댓글** 순위를 만들어요. 이미지로 저장하거나 텍스트로 복사해서 바로 올릴 수 있어요.

- 정식·마이너·미니 갤러리 모두 돼요
- 순위 카드 이미지, 하루 타임라인
- 집계된 사람들을 방명록 받는 사람으로 바로 넣기
- Android · PC · iOS

<p align="center">
  <img src="./assets/gallery-ranking-result.png" alt="디시 갤창랭킹 결과 이미지: 활동시간 순위 1~3위와 갤 요약" width="280">
</p>

👉 [디시 갤창랭킹 만드는 법 보기](./gallery-ranking.html)

---

## 🔎 반고닉 글 찾기 {#user-posts}

**이 사람이 우리 갤에 쓴 글, 한 번에 모아 봐요.**

갤러리와 **식별코드**(또는 **유동 IP** 앞 두 자리와 닉네임)를 넣으면 그 사람이 쓴 글만 골라 최신순으로 보여 줘요.

- 고닉·반고닉·유동 모두
- 갤로그 주소를 붙여 넣어도 돼요
- Android · PC · iOS

<p align="center">
  <img src="./assets/user-posts-result.png" alt="디시 반고닉 글 검색 결과: 식별코드로 찾은 작성글 목록" width="280">
</p>

👉 [디시 반고닉 글 검색하는 법 보기](./user-posts.html)

---

## 🗑️ 기본 기능: 내 글·댓글 삭제

디시클리너의 기본 기능이에요. **클리너** 탭에서 내가 쓴 게시글과 댓글을 갤러리·기간·추천 수 조건으로 골라 한 번에 지워요.

<p align="center">
  <img src="./assets/screenshot.png" alt="디시 글·댓글 일괄삭제: 지울 게시글·댓글과 갤러리를 고르는 디시클리너 클리너 화면" width="280">
</p>

👉 [소개 페이지](./) · [삭제·캡챠 도움말](./help.html#delete)

---

## 한눈에 비교 {#compare}

| 기능 | 하는 일 | Android | PC | iOS |
| --- | --- | --- | --- | --- |
| [댓글 자동 정리](./comment-auto-delete.html) | 내 새 글의 차단 단어 댓글 지우기 | ✅ 백그라운드 | ✅ 앱 실행 중 | ❌ |
| [방명록](./guestbook.html) | 여러 명에게 방명록 보내기 | ✅ | ✅ | ✅ |
| [갤창랭킹](./gallery-ranking.html) | 갤러리 활동 순위 만들기 | ✅ | ✅ | ✅ |
| [반고닉 글 찾기](./user-posts.html) | 한 사람이 갤러리에 쓴 글 모아 보기 | ✅ | ✅ | ✅ |

> 본인 계정으로만 사용하세요. 디시클리너는 디시인사이드의 공식 프로그램이 아니에요.

---

## 자주 묻는 질문 {#faq}

{% include faq.md %}

더 궁금한 점은 [도움말](./help.html)에서 찾아보거나 [GitHub Issues](https://github.com/dccleaner3/dccleaner/issues)에 남겨 주세요.

[디시클리너 최신 버전 다운로드](https://github.com/dccleaner3/dccleaner/releases){: .cta}
