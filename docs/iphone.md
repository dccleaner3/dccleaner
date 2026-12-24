---
layout: default
title: "아이폰에서 디시클리너 쓰기 – 사파리 설치 방법"
description: "디시클리너를 아이폰 사파리에서 무료로 써요. 무료 앱 Userscripts에 디시클리너를 설치하면 내 갤로그에서 디시 글·댓글 일괄삭제, 갤창랭킹, 방명록, 반고닉 글 찾기를 PC·Android 앱처럼 쓸 수 있어요."
permalink: /iphone.html
faq:
  - q: "아이폰에서도 무료인가요?"
    a: "네. 디시클리너와 Userscripts 앱 모두 무료예요. 돈을 내는 기능은 PC·Android 앱처럼 선택형 초고속 삭제뿐이에요."
  - q: "아이디·비밀번호를 넣어야 하나요?"
    a: "아니요. 디시 로그인은 사파리의 디시 페이지에서 직접 해요. 디시클리너는 아이디·비밀번호를 받지 않아요. 초고속 삭제를 시작할 때만 따로 받아, 앱과 똑같이 암호화해 서버로 보내고 작업이 끝나면 바로 폐기해요."
  - q: "설치가 어려워요. 다른 방법은 없나요?"
    a: "[카카오톡 오픈채팅](https://open.kakao.com/o/syhr2J2i)으로 어디서 막혔는지 알려 주세요."
---

# 아이폰에서 디시클리너 쓰기

**아이폰은 사파리에서 무료로 써요.** 무료 앱 Userscripts에 디시클리너를 넣으면 내 갤로그 위에 떠요. 기능은 앱과 같고(댓글 자동 정리 빼고) iOS 18.2 이상이 필요해요.

<div class="guide">
<div class="demo-frame"><video src="./assets/ios/install-guide.mp4" poster="./assets/ios/install-guide-poster.png" width="300" controls muted playsinline preload="metadata" aria-label="아이폰 설치 방법 영상"></video><button type="button" class="demo-play" aria-label="영상 재생"></button></div>
<a class="cta guide-next" href="https://apps.apple.com/kr/app/userscripts/id1463298887">Userscripts 앱 받기</a>
</div>

<p align="center"><small>1분이면 끝나요 · 자세한 단계는 아래 사진으로</small></p>

{: .jump}
[1. 앱 받기](#app) [2. 확장 켜기](#enable) [3. 설치](#install) [4. 갤로그에서 열기](#open) [업데이트](#update) [안 될 때](#trouble)

---

## 1. Userscripts 앱 받고 한 번 열기 {#app}

앱 스토어에서 **[Userscripts](https://apps.apple.com/kr/app/userscripts/id1463298887)**(개발자 Justin Wasack, 무료)를 받고, **열기**를 눌러 앱을 한 번 열어요. 처음 한 번 열어야 설치 준비가 끝나요. 오른쪽 화면이 뜨면 아무것도 누르지 않고 닫아도 돼요.

<p align="center">
  <img src="./assets/ios/store-get.png" alt="앱 스토어 검색 결과의 Userscripts와 받기 버튼" width="260">
  <img src="./assets/ios/userscripts-first-open.png" alt="처음 연 Userscripts 앱 화면" width="260">
</p>

## 2. 사파리 확장 켜기 {#enable}

**설정 → 앱 → Safari → 확장 프로그램**으로 가요.

<p align="center">
  <img src="./assets/ios/settings-1-safari.png" alt="설정의 앱 목록에서 Safari" width="260">
  <img src="./assets/ios/settings-2-extensions.png" alt="Safari 설정의 확장 프로그램" width="260">
</p>

**Userscripts**를 눌러 **확장 프로그램 허용**을 켜고, 맨 아래 **기타 웹사이트 → 허용**을 골라요.

<p align="center">
  <img src="./assets/ios/settings-3-userscripts.png" alt="Userscripts의 확장 프로그램 허용 스위치와 기타 웹사이트 항목" width="260">
  <img src="./assets/ios/settings-4-allow.png" alt="기타 웹사이트에서 허용 선택" width="260">
</p>

- **모든 웹사이트**로 보이면 그걸 눌러요. 위에 **greasyfork.org**가 따로 있으면 그대로 두면 돼요.
- 개인정보 보호 브라우징으로 디시를 보면 **개인정보 보호 브라우징에서 허용**도 켜 주세요.
- 디시클리너는 갤로그에서만 켜져요. 이 허용은 갤러리·방명록 페이지를 읽는 데 필요해요.

## 3. 디시클리너 설치 {#install}

사파리에서 아래 링크를 열어요. 글자가 가득한 페이지가 몇 초 걸려 떠요.

[디시클리너 설치하기](https://raw.githubusercontent.com/dccleaner3/dccleaner/userscript/dccleaner.user.js){: .cta}

**주소창 왼쪽 메뉴 버튼 → Userscripts**를 누르고, 노란 줄(**Tap to install**)을 누른 뒤 **Install**을 눌러요. Install이 안 보이면 창을 위로 올려요.

<p align="center">
  <img src="./assets/ios/install-1-menu.png" alt="설치 페이지에서 주소창 왼쪽 메뉴 버튼을 누르면 나오는 메뉴의 Userscripts" width="260">
  <img src="./assets/ios/install-2-popup.png" alt="Userscripts 설치 화면의 Install 버튼" width="260">
</p>

접근을 허용할지 물으면 **항상 허용**을 눌러요.

## 4. 갤로그에서 열기 {#open}

[사파리에서 디시 로그인하기](https://msign.dcinside.com/login?r_url=https://m.dcinside.com){: .cta}

디시 앱이 아니라 사파리에서 로그인해요. 위 메뉴 **갤로그**를 누르고, 갤로그 오른쪽 아래 **디시클리너**를 누르면 열려요. 처음 열 때만 앱 본체 약 6MB를 받느라 몇 초 걸려요.

<p align="center">
  <img src="./assets/ios/m-home-gallog.png" alt="디시 모바일 첫 화면 위 메뉴의 갤로그" width="260">
</p>

<p align="center">
  <img src="./assets/ios/gallog-button.png" alt="아이폰 사파리로 연 디시 모바일 갤로그 오른쪽 아래의 디시클리너 버튼" width="260">
  <img src="./assets/ios/app-open.png" alt="로그인한 채로 열린 디시클리너 화면" width="260">
</p>

사용법은 앱과 같아요: [도움말](./help.html)

## 업데이트 {#update}

새 버전 안내의 **업데이트 → 설치 파일 열기**를 눌러요. **주소창 왼쪽 메뉴 버튼 → Userscripts → 초록 줄(Tap to re-install) → Install**을 눌러요. Install이 안 보이면 창을 위로 올려요.

<p align="center">
  <img src="./assets/ios/install-1-menu.png" alt="설치 파일 페이지에서 주소창 왼쪽 메뉴 버튼을 누르면 나오는 메뉴의 Userscripts" width="260">
  <img src="./assets/ios/install-2-popup.png" alt="Userscripts 설치 화면의 Install 버튼" width="260">
</p>

갤로그로 돌아와 **새로고침**해요. 설정은 그대로 남아요.

## 안 될 때 {#trouble}

### 디시클리너 버튼이 안 보여요 {#no-button}

- [2단계](#enable)와 **메뉴 버튼 → Userscripts**에서 디시클리너가 켜져 있는지 봐 주세요.
- 내 갤로그에서만 떠요. [4단계](#open)처럼 로그인한 뒤 위 메뉴 **갤로그**로 열어 주세요.
- **열지 못했어요**면 눌러서 새로고침, 또 안 되면 사파리를 껐다 켜요.
- **iOS 18.2 이상이 필요해요**면 iOS를 업데이트해 주세요.

### 일반 삭제가 멈췄어요 {#stopped}

- 사파리를 켜 두세요. 다른 앱으로 가거나 화면을 끄면 멈추고, 돌아오면 이어서 지워요. 사파리를 완전히 끄면 처음부터예요.
- 같은 사파리의 다른 탭을 보는 동안은 계속돼요(조금 느려짐).
- 다시 열어 **지난 삭제가 멈췄어요**를 누르면 같은 조건으로 남은 것부터 지워요. 이 줄이 없어도 지울 것·갤러리·조건은 그대로 남아 있어요.
- 끝나거나 캡챠가 떠도 알림이 오지 않아요. 가끔 사파리를 확인해 주세요. 초고속 삭제는 사파리를 꺼도 계속돼요.

### 캡챠가 떴어요 {#captcha}

1. 캡챠 창에서 **새 탭에서 갤로그 열기**를 눌러요.
2. 새 탭에서 지워도 되는 글·댓글 하나를 직접 지워요.
3. **사파리 오른쪽 아래 탭 버튼 → 원래 탭**으로 돌아오면 이어서 지워요.

> 디시클리너가 열린 탭이나 모바일 갤로그에서 지우면 안 돼요.

### 그래도 안 되면 {#contact}

[오픈채팅](https://open.kakao.com/o/syhr2J2i)으로 iOS 버전과 화면 캡처를 보내 주세요. 다른 문의 방법은 [문의하기](./help.html#contact)에 있어요.

## 자주 묻는 질문 {#faq}

{% include faq.md %}

---

[디시클리너 소개로 돌아가기](./)
