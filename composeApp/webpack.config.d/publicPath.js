// 유저스크립트 안에서는 스크립트 주소가 없어 webpack이 파일 위치를 못 찾는다. 파일 이름만 쓰고, 받는 쪽(로더)이 이름으로 넘겨준다.
// 배포 묶음(production)에만: 브라우저 시험(karma)은 자기 주소에서 파일을 받는다.
if (config.mode === "production") {
  config.output = config.output || {};
  config.output.publicPath = "";
}
