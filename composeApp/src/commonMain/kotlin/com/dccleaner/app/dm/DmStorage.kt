package com.dccleaner.app.dm

import kotlinx.serialization.json.*

/**
 * 계정마다 디엠 상태 하나를 기기에 둔다. 엔진은 [load]·[save]를 기다리지 않고 부른다.
 * 저장을 기다려야 하는 아이폰은 [open]에서 미리 읽어 두고, [settle]에서 밀린 저장이 끝나기를 기다린다.
 */
interface DmStorage {
    /** 처음이면 처음 상태. 있는데 못 읽으면 던진다(빈 대화로 덮어쓰지 않게). */
    fun load(account: String): DmState
    /** 저장하지 못하면 던진다. */
    fun save(account: String, state: DmState)
    fun delete(account: String)
    /** 지금 확인을 돌려도 되는지. 아이폰은 탭이 가려지면 false. */
    val usable: Boolean get() = true
    /** 상태를 고치기 전에 부른다. 다른 탭이 쓰고 있으면 [DmElsewhere]를 던진다. 이 화면 밖(다른 탭)에서 상태가 바뀌었으면 true: 다시 [load]해야 한다. */
    suspend fun open(account: String): Boolean = false
    /** [save]한 것이 기기에 다 적힐 때까지 기다린다. 못 적었으면 던진다. 디시에 쓰거나 지우기 전에 부른다. */
    suspend fun settle() {}
}

/** 다른 탭이 디엠을 쓰고 있다(아이폰). */
class DmElsewhere : Exception()

internal fun encodeDmState(s: DmState): String = buildJsonObject {
    put("v", 1); put("enabled", s.enabled); put("lastNo", s.lastNo); put("replyDay", s.replyDay); put("replies", s.repliesToday); put("checked", s.lastCheckedAt); put("writeAfter", s.writeAfter); put("onlyMine", s.onlyMine); put("showNick", s.showNick)
    putJsonArray("trash") { s.trash.forEach { addJsonObject { put("post", it.post); put("tries", it.tries) } } }
    putJsonArray("chats") { s.chats.forEach { add(chatJson(it)) } }
}.toString()

private fun keysJson(k: DmKeys) = buildJsonObject { put("a", k.myPrivate); put("b", k.myPublic); k.peerPublic?.let { put("c", it) } }
private fun chatJson(c: DmChat) = buildJsonObject {
    put("peer", c.peer); put("nick", c.nick); c.keys?.let { put("keys", keysJson(it)) }
    putJsonArray("old") { c.oldKeys.forEach { add(keysJson(it)) } }
    putJsonArray("deleted") { c.deleted.forEach { add(it) } }
    put("postedAt", c.keyPostedAt); put("keyTries", c.keyTries); put("keyNext", c.keyNextAt); put("knows", c.peerKnows); put("settled", c.settled); put("wrote", c.peerWrote); put("replyDay", c.replyDay); put("replies", c.repliesToday)
    put("posted", c.keyPosted); put("reply", c.needsReply); put("accepted", c.accepted); put("blocked", c.blocked); put("other", c.otherDevice)
    put("verified", c.verified); put("hold", c.holdForNewKey); put("unread", c.unread)
    c.safetyNumber?.let { put("safety", it) }; c.problem?.let { put("problem", it) }
    putJsonObject("partial") { c.partial.forEach { (id, parts) -> putJsonObject(id) { parts.forEach { (i, p) -> put(i.toString(), p) } } } }
    putJsonObject("inbox") { c.inbox.forEach { (id, posts) -> putJsonArray(id) { posts.forEach { add(it) } } } }
    putJsonArray("keyPosts") { c.keyPosts.forEach { add(it) } }
    putJsonArray("recalls") { c.recalls.forEach { r -> addJsonObject { put("id", r.id); put("cleaned", r.cleaned); put("after", r.after); r.memo?.let { put("memo", it) }; put("tries", r.tries); put("next", r.nextAt) } } }
    if (c.ops.isNotEmpty()) putJsonArray("ops") { c.ops.forEach { o -> addJsonObject {
        put("id", o.id); put("kind", o.kind.name); put("target", o.target); put("text", o.text); o.before?.let { put("before", it) }
        putJsonArray("parts") { o.parts.forEach { add(it) } }; put("sent", o.sentParts); put("tries", o.tries); put("next", o.nextAt)
    } } }
    put("pinned", c.pinned); put("muted", c.muted); c.showsPhotos?.let { put("showsPhotos", it) }; put("timer", c.timer); put("timerOrder", c.timerOrder); if (c.draft.isNotEmpty()) put("draft", c.draft); c.draftReply?.let { put("draftReply", it) }; c.reactedId?.let { put("newReact", it) }
    put("peerTop", c.peerTopNo); put("dropped", c.dropped); putJsonArray("writes") { c.writes.forEach { add(it) } }
    putJsonArray("messages") { c.messages.forEach { m -> addJsonObject {
        put("id", m.id); put("mine", m.mine); put("text", m.text); put("at", m.at); put("state", m.state.name)
        if (m.notice) put("notice", true)
        if (m.parts.isNotEmpty()) { putJsonArray("parts") { m.parts.forEach { add(it) } }; put("sent", m.sentParts) }
        if (m.tries > 0) put("tries", m.tries)
        m.failReason?.let { put("why", it) }
        m.dccon?.let { put("dccon", it) }
        m.after?.let { put("after", it) }
        m.replyTo?.let { put("reply", it) }
        if (m.edited) put("edited", true)
        m.myReaction?.let { put("react", it) }
        m.peerReaction?.let { put("peerReact", it) }
        if (m.ttl > 0) put("ttl", m.ttl)
        m.goneAt?.let { put("goneAt", it) }
        m.linkTitle?.let { put("link", it) }
        m.photo?.let { p -> putJsonObject("photo") { put("key", p.key); put("no", p.no); put("w", p.width); put("h", p.height) } }
    } } }
}

internal fun decodeDmState(text: String): DmState {
    val o = Json.parseToJsonElement(text).jsonObject
    return DmState(o.flag("enabled"), o["chats"]!!.jsonArray.map { chatOf(it.jsonObject) }, o.long("lastNo"), o.long("replyDay"), o.long("replies").toInt(), o.long("checked"),
        o["trash"]?.jsonArray.orEmpty().map { it.jsonObject }.map { DmTrash(it.str("post")!!, it.long("tries").toInt()) }, o.long("writeAfter"), o.flag("onlyMine"), o["showNick"]?.jsonPrimitive?.booleanOrNull ?: true)
}

private fun JsonObject.str(name: String) = this[name]?.jsonPrimitive?.contentOrNull
private fun JsonObject.flag(name: String) = this[name]?.jsonPrimitive?.booleanOrNull == true
private fun JsonObject.long(name: String) = this[name]?.jsonPrimitive?.longOrNull ?: 0L
private fun keysOf(o: JsonObject) = DmKeys(o.str("a")!!, o.str("b")!!, o.str("c"))
private fun chatOf(o: JsonObject) = DmChat(
    peer = o.str("peer")!!, nick = o.str("nick").orEmpty(), keys = o["keys"]?.let { keysOf(it.jsonObject) },
    oldKeys = o["old"]?.jsonArray.orEmpty().map { keysOf(it.jsonObject) },
    deleted = o["deleted"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content },
    keyPostedAt = o.long("postedAt"), keyTries = o.long("keyTries").toInt(), keyNextAt = o.long("keyNext"), peerKnows = o.flag("knows"), settled = o.flag("settled"),
    // 이 표시가 없던 판에서 이어 온 대화: 받은 글이 있으면 상대가 쓴 것이다.
    peerWrote = o["wrote"]?.jsonPrimitive?.booleanOrNull ?: (o.flag("settled") && o["messages"]?.jsonArray.orEmpty().takeLastWhile { it.jsonObject.str("id")?.startsWith("key:") != true }.any { !it.jsonObject.flag("mine") && !it.jsonObject.flag("notice") }), replyDay = o.long("replyDay"), repliesToday = o.long("replies").toInt(),
    keyPosted = o.flag("posted"), needsReply = o.flag("reply"), accepted = o.flag("accepted"), blocked = o.flag("blocked"), otherDevice = o.flag("other"),
    verified = o.flag("verified"), holdForNewKey = o.flag("hold"), safetyNumber = o.str("safety"), unread = o.long("unread").toInt(), problem = o.str("problem"),
    partial = o["partial"]?.jsonObject.orEmpty().mapValues { (_, p) -> p.jsonObject.entries.associate { it.key.toInt() to it.value.jsonPrimitive.content } },
    inbox = o["inbox"]?.jsonObject.orEmpty().mapValues { (_, posts) -> posts.jsonArray.map { it.jsonPrimitive.content } },
    keyPosts = o["keyPosts"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content },
    recalls = o["recalls"]?.jsonArray.orEmpty().map { it.jsonObject }.map { DmRecall(it.str("id")!!, it.flag("cleaned"), it.long("after"), it.str("memo"), it.long("tries").toInt(), it.long("next")) },
    ops = o["ops"]?.jsonArray.orEmpty().map { it.jsonObject }.map { p -> DmOp(p.str("id")!!, DmOpKind.valueOf(p.str("kind")!!), p.str("target")!!, p.str("text").orEmpty(), p.str("before"),
        p["parts"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }, p.long("sent").toInt(), p.long("tries").toInt(), p.long("next")) },
    dropped = o.flag("dropped"), writes = o["writes"]?.jsonArray.orEmpty().mapNotNull { it.jsonPrimitive.longOrNull },
    pinned = o.flag("pinned"), muted = o.flag("muted"), showsPhotos = o["showsPhotos"]?.jsonPrimitive?.booleanOrNull, draft = o.str("draft").orEmpty(), draftReply = o.str("draftReply"), timer = o.long("timer"), timerOrder = o.long("timerOrder"), reactedId = o.str("newReact"),
    peerTopNo = o["peerTop"]?.jsonPrimitive?.longOrNull ?: -1L,
    messages = o["messages"]?.jsonArray.orEmpty().map { it.jsonObject }.map { m ->
        DmMessage(m.str("id")!!, m.flag("mine"), m.str("text").orEmpty(), m.long("at"), DmSendState.valueOf(m.str("state")!!), m.flag("notice"),
            m["parts"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }, m.long("sent").toInt(), m.long("tries").toInt(), m.str("why"), m.str("dccon"), m["after"]?.jsonPrimitive?.longOrNull,
            m.str("reply"), m.flag("edited"), m.str("react"), m.str("peerReact"), m.long("ttl"), m["goneAt"]?.jsonPrimitive?.longOrNull, m.str("link"),
            m["photo"]?.jsonObject?.let { DmPhoto(it.str("key")!!, it.str("no")!!, it.long("w").toInt(), it.long("h").toInt()) })
    }
)
