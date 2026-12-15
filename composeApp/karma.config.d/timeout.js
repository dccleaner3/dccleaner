// 앱 화면 전체(Wasm 수 MB)를 불러오느라 기본 30초 안에 첫 신호가 안 올 수 있다.
config.set({ browserNoActivityTimeout: 180000, captureTimeout: 180000, browserDisconnectTimeout: 60000 });
