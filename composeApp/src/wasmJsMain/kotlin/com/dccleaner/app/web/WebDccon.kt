package com.dccleaner.app.web

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.dccleaner.app.network.dcconPath

// 사파리는 디시콘 파일을 읽을 수 없다(디시 그림 서버가 다른 사이트 읽기를 허락하지 않고, Userscripts 요청은 출처를 빼서 403).
// 페이지가 <img>로 띄우는 건 갤로그 자기 그림처럼 되므로(2026-12-17 확인), 화면 캔버스 뒤에 그림 층을 깔고
// 캔버스의 그 자리를 투명하게 뚫어 보인다. 카드를 넘기거나 위에 창이 뜨면 캔버스가 그대로 가리고 잘라 준다. 움직이는 디시콘도 사파리가 돌린다.

/** 디시콘 그림 층(덮개 바로 뒤)에 [id] 그림을 [src]로 띄우고 CSS 픽셀 자리에 둔다. 첫 그림이면 층을 만들고 덮개 바탕을 투명하게. */
@JsFun("""(id, src, x, y, w, h) => {
  const host = document.getElementById('dcc-app');
  if (!host) return;
  let layer = document.getElementById('dcc-under');
  if (!layer) {
    layer = document.createElement('div');
    layer.id = 'dcc-under';
    // 덮개 바탕은 테마가 style.background에 색으로 칠한다. 투명으로 둔 뒤의 값은 사파리가 "none"으로 돌려줘서 색인지로만 가린다.
    const bg = getComputedStyle(host).backgroundColor;
    layer.dataset.bg = bg;
    layer.style.cssText = 'position:fixed;inset:0;z-index:2147483645;pointer-events:none;overflow:hidden;background:' + bg;
    // 그림 설명은 캔버스 쪽(Compose)이 읽어 주므로 이 층은 VoiceOver에서 뺀다.
    layer.setAttribute('aria-hidden', 'true');
    document.body.appendChild(layer);
    host.style.background = 'transparent';
    // 덮개를 X로 닫으면(display:none) 그림 층도 같이 숨긴다. 테마를 바꾸면(덮개 바탕을 다시 칠함) 층 색을 맞추고 덮개는 투명하게 둔다.
    const sync = () => {
      layer.style.display = host.style.display === 'none' ? 'none' : '';
      layer.style.visibility = host.style.visibility;
      const c = host.style.backgroundColor;
      if (c && c !== 'transparent' && c !== 'rgba(0, 0, 0, 0)') { layer.dataset.bg = c; layer.style.background = c; host.style.background = 'transparent'; }
    };
    layer._sync = sync;
    layer._obs = new MutationObserver(sync);
    layer._obs.observe(host, { attributes: true, attributeFilter: ['style'] });
    sync();
  }
  let img = document.getElementById('dcc-under-' + id);
  if (!img) {
    img = document.createElement('img');
    img.id = 'dcc-under-' + id;
    img.decoding = 'async';
    img.alt = '';
    // 그림은 캔버스 뒤라 투명한 곳에 카드 색이 아니라 층 바탕이 비친다. 디시 댓글처럼 흰 바탕에 얹는다.
    // 갤로그 페이지의 img 규칙(테두리·여백·크기 제한·전환)이 먹지 않게 다 정해 둔다.
    img.style.cssText = 'position:absolute;object-fit:contain;background:#fff;margin:0;padding:0;border:0;max-width:none;max-height:none;transition:none;box-sizing:content-box';
    layer.appendChild(img);
  }
  if (img.getAttribute('src') !== src) img.src = src;
  // 층과 덮개는 둘 다 화면 전체(fixed, inset 0)라 캔버스 좌표가 곧 층 좌표다.
  img.style.left = x + 'px'; img.style.top = y + 'px';
  img.style.width = w + 'px'; img.style.height = h + 'px';
}""")
private external fun jsUnderShow(id: Int, src: String, x: Double, y: Double, w: Double, h: Double)

/** [id] 그림을 걷는다. 남은 그림이 없으면 층을 걷고 덮개 바탕을 되돌린다. */
@JsFun("""(id) => {
  const img = document.getElementById('dcc-under-' + id);
  if (img) img.remove();
  const layer = document.getElementById('dcc-under');
  if (!layer || layer.querySelector('img')) return;
  // 아직 처리 안 된 테마 변경(같은 작업 안에서 바뀐 덮개 바탕)을 먼저 층에 옮긴 뒤 감시를 끊는다.
  if (layer._obs) { if (layer._obs.takeRecords().length) layer._sync(); layer._obs.disconnect(); }
  const host = document.getElementById('dcc-app');
  if (host) host.style.background = layer.dataset.bg || '';
  layer.remove();
}""")
private external fun jsUnderHide(id: Int)

private var nextUnderId = 0

/** [url] 디시콘을 페이지 그림으로 [modifier] 자리에 보인다(그 자리 캔버스는 투명하게 뚫는다). */
@Composable
internal fun PageDcconImage(url: String, description: String, modifier: Modifier) {
    val id = remember { nextUnderId++ }
    val src = remember(url) { dcconPath(url)?.let { "https://dcimg5.dcinside.com/dccon.php?no=$it" } }
    val density = LocalDensity.current.density
    DisposableEffect(id) { onDispose { jsUnderHide(id) } }
    Box(modifier
        .semantics { contentDescription = description; role = Role.Image }
        .onGloballyPositioned { c ->
            if (src == null) return@onGloballyPositioned
            val p = c.positionInWindow()
            jsUnderShow(id, src, (p.x / density).toDouble(), (p.y / density).toDouble(), (c.size.width / density).toDouble(), (c.size.height / density).toDouble())
        }
        .drawBehind { if (src != null) drawRect(Color.Black, blendMode = BlendMode.Clear) })
}
