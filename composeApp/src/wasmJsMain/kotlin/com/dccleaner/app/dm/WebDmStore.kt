package com.dccleaner.app.dm

import com.dccleaner.app.web.gmRead
import com.dccleaner.app.web.webSecureDelete
import com.dccleaner.app.web.webSecureGet
import com.dccleaner.app.web.webSecureSet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.js.Promise

/** 디엠을 한 탭에서만 돌리게 하는 자리. */
internal interface DmTab {
    /** 화면에 보이는 탭이다. */
    val visible: Boolean
    /** 이 탭이 자리를 쥐고 있다. 다른 탭이 가져가면 false가 된다. */
    val held: Boolean
    /** 자리를 얻으면 true. 다른 탭이 가져간 뒤 이 탭을 다시 누르지 않았으면 false. */
    suspend fun take(): Boolean
    fun release()
}

/**
 * 아이폰의 디엠 저장. 디시 페이지가 못 읽는 Userscripts 저장소에 계정마다 글자 하나로 둔다.
 *
 * 저장소가 기다려야 하는 것이라 [open]에서 미리 읽어 두고, [save]는 기억만 한 뒤 뒤에서 적는다. 디시에 쓰거나 지우기 전에는 [settle]로 다 적혔는지 본다:
 * 그래야 탭이 갑자기 닫혀도 올라간 키를 잃거나, 저장 안 된 받은 글을 방명록에서 지우는 일이 없다.
 * 두 탭이 같은 대화를 고치지 않게 [tab]을 쥔 탭만 읽고 쓴다.
 */
internal class WebDmStore(
    private val tab: DmTab = WebDmTab,
    private val read: suspend (String) -> String? = ::webSecureGet,
    private val write: suspend (String, String) -> Boolean = ::webSecureSet,
    private val remove: suspend (String) -> Boolean = ::webSecureDelete,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) : DmStorage {
    private val opening = Mutex()
    private var account: String? = null
    private var state: DmState? = null
    /** 저장소에 있는 글자. 다시 열 때 그사이 바뀌었는지 본다. */
    private var stored: String? = null
    /** 적어 보았지만 됐는지 모르는 글자들(시간 초과). 늦게 닿아 있어도 내가 적은 것이다. */
    private val unsure = LinkedHashSet<String?>()
    /** 모두 지울 때마다 하나 는다. 그 전에 적던 일은 지운 뒤의 상태를 건드리지 않는다. */
    private var round = 0
    /** 자리를 잃었다 얻었거나 저장을 못 해, [load]로 다시 읽기 전에는 [save]를 받지 않는다. */
    private var stale = true
    /** 아직 안 적은 마지막 상태. 여러 번 바뀌어도 마지막 것만 적는다. */
    private var waiting: DmState? = null
    private var writer: Job? = null
    private var failed = false

    override val usable get() = tab.visible

    override suspend fun open(account: String): Boolean = opening.withLock {
        if (tab.held && !stale && this.account == account) return false
        if (!tab.take()) throw DmElsewhere()
        stale = true
        writer?.join()
        waiting = null; unsure.clear(); failed = false; state = null; this.account = account
        val text = gmRead { read(key(account)) }.getOrThrow()
        state = text?.let(::decodeDmState) ?: DmState()
        stored = text
        true
    }

    override fun load(account: String): DmState {
        val found = state?.takeIf { this.account == account } ?: error("dm not opened")
        stale = false
        return found
    }

    override fun save(account: String, state: DmState) {
        if (stale || !tab.held || this.account != account) { stale = true; throw DmElsewhere() }
        this.state = state
        waiting = state
        if (writer?.isActive != true) writer = round.let { now -> scope.launch { drain(account, now) } }
    }

    private suspend fun drain(account: String, round: Int) {
        while (true) {
            if (round != this.round) return
            val next = waiting ?: return
            waiting = null
            // 그사이 다른 탭이 가져갔으면 그 탭이 적은 것을 덮지 않는다.
            if (!tab.held) { stale = true; return }
            val text = encodeDmState(next)
            if (text == stored && unsure.isEmpty()) continue
            val there = gmRead { read(key(account)) }
            if (round != this.round) return
            // 멈췄다 깨어난 탭은 자리를 빼앗긴 것을 늦게 알 수 있다: 저장소가 내가 적은 것과 다르면 덮지 않고 다시 읽게 한다.
            if (there.isSuccess && there.getOrNull().let { it != stored && it !in unsure }) { stale = true; waiting = null; return }
            // 늦게 닿은 내 글자일 수 있다: 지금 있는 것을 기억해 두어야 [unsure]에서 밀려나도 남의 것으로 보지 않는다.
            if (there.isSuccess) stored = there.getOrNull()
            var written = false
            if (there.isSuccess) {
                unsure += text
                // 쓰기만 계속 실패해도 대화 전체가 끝없이 쌓이지 않게 최근 것만 둔다.
                if (unsure.size > 3) unsure.remove(unsure.first())
                written = withTimeoutOrNull(WRITE_TIMEOUT) { runCatching { write(key(account), text) }.getOrDefault(false) } == true
                if (round != this.round) return
            }
            if (written) { stored = text; unsure -= text; failed = false }
            else { waiting = waiting ?: next; failed = true; return }
        }
    }

    override suspend fun settle() {
        var again = true
        while (true) {
            val running = writer?.takeIf { it.isActive }
            if (running != null) { running.join(); continue }
            // 지난번에 못 적은 것은 한 번 더 해 본다.
            val account = account
            if (waiting == null || stale || account == null || !again) break
            again = false
            writer = round.let { now -> scope.launch { drain(account, now) } }
        }
        if (stale || !tab.held) throw DmElsewhere()
        if (failed || waiting != null) error("dm save")
    }

    override fun delete(account: String) {
        if (!tab.held) throw DmElsewhere()
        // 못 읽는 기록을 지우고 새로 시작하는 길이라, 다시 읽지 않아도 이제부터 저장할 수 있다.
        this.account = account; state = DmState(); waiting = null; stored = null; unsure.clear(); stale = false; failed = false
        val now = ++round
        val before = writer
        writer = scope.launch {
            before?.join()
            if (withTimeoutOrNull(WRITE_TIMEOUT) { runCatching { remove(key(account)) }.getOrDefault(false) } != true && round == now) {
                failed = true
                // 못 지운 옛 기록이 남아 있어, 이어 적으면 다른 탭이 적은 것으로 잘못 안다.
                waiting = null
            }
            drain(account, now)
        }
    }

    /** 탭이 가려졌다: 다 적고 자리를 내준다. 못 적었으면 쥐고 있는다(다른 탭이 가져갈 수는 있다). */
    suspend fun rest() {
        if (!tab.held || tab.visible) return
        runCatching { settle() }.onSuccess { if (!tab.visible) tab.release() }
    }

    private fun key(account: String) = "dcc-dm:$account"

    private companion object { const val WRITE_TIMEOUT = 10_000L }
}

// 자리는 같은 사이트의 탭끼리 나누는 Web Locks로 잡는다. 앞 탭이 3초 안에 놓지 않으면(멈춘 탭) 가져온다.
// 멈춰 있다 깨어난 탭은 빼앗긴 소식을 보인 직후(1초 안)에 듣기도 해서, 그때는 사용자가 막 연 탭으로 본다. 그 밖에 빼앗긴 탭은 사용자가 그 탭을 다시 보거나 누를 때까지 되찾지 않는다(아이패드에서 둘을 나란히 두어도 서로 빼앗기를 되풀이하지 않게).
@JsFun("""() => {
  if (window.__dccDm) return window.__dccDm;
  const s = window.__dccDm = { held: false, wanted: true, free: null, seen: 0 };
  const visible = () => document.visibilityState === 'visible';
  const want = () => { if (visible()) { s.wanted = true; s.seen = Date.now(); } };
  document.addEventListener('visibilitychange', want);
  window.addEventListener('focus', want);
  window.addEventListener('pointerdown', want, true);
  window.addEventListener('keydown', want, true);
  const hold = opt => new Promise(res => {
    navigator.locks.request('dcc-dm', opt, () => new Promise(free => { s.held = true; s.free = () => { s.held = false; s.free = null; free(); }; res(true); }))
      .catch(() => { const lost = s.held; s.held = false; s.free = null; if (lost) s.wanted = Date.now() - s.seen < 1000; res(false); });
  });
  s.take = async () => {
    if (s.held) return true;
    if (!s.wanted || !visible()) return false;
    if (!navigator.locks) { s.held = true; s.free = () => { s.held = false; }; return true; }
    // 기다리는 사이 사용자가 다른 탭으로 갔으면 그 탭의 자리를 빼앗지 않는다.
    const keep = () => { if (visible()) return s.held; if (s.free) s.free(); return false; };
    if (await hold({ signal: AbortSignal.timeout(3000) })) return keep();
    if (!visible()) return false;
    const ok = await hold({ steal: true });
    // 빼앗긴 탭이 적던 것이 끝나기를 잠깐 기다린다.
    await new Promise(r => setTimeout(r, 300));
    return ok && keep();
  };
  return s;
}""")
private external fun jsDmTab(): JsAny
@JsFun("(s) => s.held") private external fun jsHeld(tab: JsAny): Boolean
@JsFun("(s) => s.take()") private external fun jsTake(tab: JsAny): Promise<JsBoolean>
@JsFun("(s) => { if (s.free) s.free(); }") private external fun jsRelease(tab: JsAny)
@JsFun("() => document.visibilityState === 'visible'") private external fun jsVisible(): Boolean

internal object WebDmTab : DmTab {
    private val tab by lazy { jsDmTab() }
    override val visible get() = jsVisible()
    override val held get() = jsHeld(tab)
    override suspend fun take(): Boolean = jsTake(tab).await<JsBoolean>().toBoolean()
    override fun release() = jsRelease(tab)
}
