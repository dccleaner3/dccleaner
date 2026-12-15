package com.dccleaner.app.storage

import com.dccleaner.app.model.DeleteConditions
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** [DeleteConditions]를 설정 저장소에 문자열 하나로 넣고 꺼낸다. 없거나 깨진 값은 기본값으로 돌린다. */
object DeleteConditionsCodec {
    fun encode(c: DeleteConditions): String = buildJsonObject {
        put("minRecommendToKeep", c.minRecommendToKeep)
        put("minCommentToKeep", c.minCommentToKeep)
        put("minViewToKeep", c.minViewToKeep)
        put("recommendFilterEnabled", c.recommendFilterEnabled)
        put("commentFilterEnabled", c.commentFilterEnabled)
        put("viewFilterEnabled", c.viewFilterEnabled)
        put("postContentFilterEnabled", c.postContentFilterEnabled)
        put("postContentRegex", c.postContentRegex)
        put("myPostFilterEnabled", c.myPostFilterEnabled)
        put("dcconOnlyFilterEnabled", c.dcconOnlyFilterEnabled)
        put("commentContentFilterEnabled", c.commentContentFilterEnabled)
        put("commentContentRegex", c.commentContentRegex)
        put("dateFilterEnabled", c.dateFilterEnabled)
        put("deleteNewestFirst", c.deleteNewestFirst)
        put("minPostAgeDaysToDelete", c.minPostAgeDaysToDelete)
        put("otherDateFilterEnabled", c.otherDateFilterEnabled)
        put("otherDeleteNewestFirst", c.otherDeleteNewestFirst)
        put("otherMinPostAgeDaysToDelete", c.otherMinPostAgeDaysToDelete)
        put("editedType", c.editedType)
        put("dateRecentOnly", c.dateRecentOnly)
        put("otherDateRecentOnly", c.otherDateRecentOnly)
        put("postContentRegexNegate", c.postContentRegexNegate)
        put("commentContentRegexNegate", c.commentContentRegexNegate)
    }.toString()

    fun decode(text: String?): DeleteConditions {
        val o = text?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() } ?: return DeleteConditions()
        fun str(key: String, default: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: default
        fun bool(key: String) = (o[key] as? JsonPrimitive)?.booleanOrNull ?: false
        val d = DeleteConditions()
        return DeleteConditions(
            minRecommendToKeep = str("minRecommendToKeep", d.minRecommendToKeep),
            minCommentToKeep = str("minCommentToKeep", d.minCommentToKeep),
            minViewToKeep = str("minViewToKeep", d.minViewToKeep),
            recommendFilterEnabled = bool("recommendFilterEnabled"),
            commentFilterEnabled = bool("commentFilterEnabled"),
            viewFilterEnabled = bool("viewFilterEnabled"),
            postContentFilterEnabled = bool("postContentFilterEnabled"),
            postContentRegex = str("postContentRegex", d.postContentRegex),
            myPostFilterEnabled = bool("myPostFilterEnabled"),
            dcconOnlyFilterEnabled = bool("dcconOnlyFilterEnabled"),
            commentContentFilterEnabled = bool("commentContentFilterEnabled"),
            commentContentRegex = str("commentContentRegex", d.commentContentRegex),
            dateFilterEnabled = bool("dateFilterEnabled"),
            deleteNewestFirst = bool("deleteNewestFirst"),
            minPostAgeDaysToDelete = str("minPostAgeDaysToDelete", d.minPostAgeDaysToDelete),
            otherDateFilterEnabled = bool("otherDateFilterEnabled"),
            otherDeleteNewestFirst = bool("otherDeleteNewestFirst"),
            otherMinPostAgeDaysToDelete = str("otherMinPostAgeDaysToDelete", d.otherMinPostAgeDaysToDelete),
            editedType = str("editedType", d.editedType).takeIf { it == "comment" } ?: "posting",
            // 없으면(예전 저장분) "N일 지난 것만"
            dateRecentOnly = bool("dateRecentOnly"),
            otherDateRecentOnly = bool("otherDateRecentOnly"),
            // 없으면(예전 저장분) "맞는 것만"
            postContentRegexNegate = bool("postContentRegexNegate"),
            commentContentRegexNegate = bool("commentContentRegexNegate")
        )
    }
}
